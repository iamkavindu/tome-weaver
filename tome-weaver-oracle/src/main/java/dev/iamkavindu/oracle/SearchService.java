package dev.iamkavindu.oracle;

import static org.opensearch.client.opensearch._types.query_dsl.Operator.And;

import dev.iamkavindu.oracle.SearchRequest.Direction;
import dev.iamkavindu.oracle.SearchRequest.Filter;
import java.io.IOException;
import java.net.SocketTimeoutException;
import java.time.DateTimeException;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeoutException;
import org.opensearch.client.json.JsonData;
import org.opensearch.client.opensearch.OpenSearchClient;
import org.opensearch.client.opensearch._types.ErrorCause;
import org.opensearch.client.opensearch._types.FieldValue;
import org.opensearch.client.opensearch._types.OpenSearchException;
import org.opensearch.client.opensearch._types.SortOptions;
import org.opensearch.client.opensearch._types.SortOrder;
import org.opensearch.client.opensearch._types.query_dsl.Query;
import org.opensearch.client.opensearch._types.query_dsl.TextQueryType;
import org.opensearch.client.opensearch.core.SearchRequest.Builder;
import org.opensearch.client.opensearch.core.search.HitsMetadata;
import org.opensearch.client.transport.httpclient5.ResponseException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

@Service
class SearchService {

    private static final Logger log = LoggerFactory.getLogger(SearchService.class);

    /** OpenSearch's default index.max_result_window. */
    private static final int MAX_ROWS = 10_000;

    private static final int MAX_IN_VALUES = 1_000;

    /** Always with milliseconds: OpenSearch rounds a date without them to the end of its second for gt, lte and eq. */
    private static final DateTimeFormatter MILLISECONDS = DateTimeFormatter.ofPattern("uuuu-MM-dd'T'HH:mm:ss.SSS'Z'");

    private final OpenSearchClient client;
    private final Map<String, SearchProfile> profiles;
    private final ProfileCheck profileCheck;
    /** Profiles that matched their index on first use. Later changes show up in the health check. */
    private final Set<String> checked = ConcurrentHashMap.newKeySet();

    SearchService(OpenSearchClient client, OracleProperties properties, ProfileCheck profileCheck) {
        this.client = client;
        this.profileCheck = profileCheck;
        this.profiles = properties.profiles();
    }

    SearchResponse search(SearchRequest request) {
        var profile = profiles.get(request.profile());
        if (profile == null) {
            throw new InvalidSearchException("profile", "unknown profile");
        }
        if (request.cursor() != null && request.page() != null) {
            throw new InvalidSearchException("page", "cannot be combined with cursor");
        }
        int page = request.page() == null ? 1 : request.page();
        if ((long) page * request.size() > MAX_ROWS) {
            throw new InvalidSearchException(
                    "page", "page * size must be at most " + MAX_ROWS + "; use a cursor to read further");
        }
        var query = query(profile, request);
        var sort = sort(profile, request);
        var returned = profile.fields().entrySet().stream()
                .filter(field -> field.getValue().returned())
                .map(Map.Entry::getKey)
                .toList();

        var fingerprint = Cursor.fingerprint(profile.index(), query, sort);
        var search = new Builder()
                .index(profile.index())
                .query(query)
                .sort(sort)
                .size(request.size())
                // Cursors need it too: without it, OpenSearch 3.10.1 silently skips rows with an empty sort field.
                .trackTotalHits(t -> t.enabled(true))
                // Fail instead of returning only the rows from the shards that answered.
                .allowPartialSearchResults(false)
                .source(source -> source.filter(f -> f.includes(returned)));
        if (request.cursor() == null) {
            search.from((page - 1) * request.size());
        } else {
            search.searchAfter(Cursor.decode(request.cursor(), fingerprint));
        }

        var hits = execute(search.build(), profile, request);
        var rows = hits.hits();
        return new SearchResponse(
                rows.stream().map(hit -> hit.source()).toList(),
                hits.total().value(),
                rows.size() < request.size()
                        ? null
                        : Cursor.encode(fingerprint, rows.getLast().sort()));
    }

    private HitsMetadata<Map<String, Object>> execute(
            org.opensearch.client.opensearch.core.SearchRequest search, SearchProfile profile, SearchRequest request) {
        @SuppressWarnings({"unchecked", "rawtypes"})
        var documents = (Class<Map<String, Object>>) (Class) Map.class;
        long start = System.nanoTime();
        try {
            if (!checked.contains(request.profile())) {
                var problems = profileCheck.problems(profile);
                if (!problems.isEmpty()) {
                    log.error("Profile {} does not match its index: {}", request.profile(), problems);
                    throw SearchFailedException.failed(null);
                }
                checked.add(request.profile());
            }
            var hits = client.search(search, documents).hits();
            // Never log filter values or text: they can hold personal data.
            log.info(
                    "Searched profile={} filters={} text={} cursor={} rows={} total={} ms={}",
                    request.profile(),
                    request.filters().size(),
                    StringUtils.hasText(request.text()),
                    request.cursor() != null,
                    hits.hits().size(),
                    hits.total().value(),
                    (System.nanoTime() - start) / 1_000_000);
            return hits;
        } catch (OpenSearchException e) {
            throw failure(request, e.status(), e);
        } catch (ResponseException e) {
            throw failure(request, e.status(), e);
        } catch (SocketTimeoutException e) {
            log.warn("Search timed out profile={}: {}", request.profile(), e.toString());
            throw SearchFailedException.timeout(e);
        } catch (IOException e) {
            throw unavailable(request, e);
        } catch (RuntimeException e) {
            // How the client reports that every connection stayed busy.
            throw e.getCause() instanceof TimeoutException busy ? unavailable(request, busy) : e;
        }
    }

    private static RuntimeException failure(SearchRequest request, int status, Exception e) {
        return switch (status) {
            case 429, 502, 503, 504 -> unavailable(request, e);
            case 400 -> {
                // The reason itself can quote search values, so only its type is logged.
                log.warn("OpenSearch rejected a search profile={}: {}", request.profile(), errorTypes(e));
                // A cursor only fits a search that already worked, so its own values must have been altered.
                yield request.cursor() != null
                        ? Cursor.invalid()
                        : new InvalidSearchException(
                                "", "the search is too large, or a value is out of range for its field");
            }
            default -> {
                log.error("Search failed profile={}", request.profile(), e);
                yield SearchFailedException.failed(e);
            }
        };
    }

    private static List<String> errorTypes(Exception e) {
        return e instanceof OpenSearchException rejected
                ? rejected.error().rootCause().stream().map(ErrorCause::type).toList()
                : List.of();
    }

    private static SearchFailedException unavailable(SearchRequest request, Exception e) {
        log.warn(
                "OpenSearch unavailable profile={}: {}",
                request.profile(),
                e.getClass().getSimpleName());
        return SearchFailedException.unavailable(e);
    }

    private static Query query(SearchProfile profile, SearchRequest request) {
        var filters = new ArrayList<Query>();
        for (int i = 0; i < request.filters().size(); i++) {
            filters.add(filter(profile, request.filters().get(i), "filters[" + i + "]"));
        }
        return Query.of(q -> q.bool(b -> {
            if (StringUtils.hasText(request.text())) {
                b.must(text(profile, request.text()));
            }
            return b.filter(filters);
        }));
    }

    private static Query text(SearchProfile profile, String text) {
        var fields = profile.fields().entrySet().stream()
                .filter(field -> field.getValue().type() == FieldType.TEXT)
                .map(Map.Entry::getKey)
                .toList();
        if (fields.isEmpty()) {
            throw new InvalidSearchException("text", "this profile has no text fields");
        }
        // Cross fields + AND: every word must appear, but the words may be spread over several fields.
        return Query.of(q -> q.multiMatch(m ->
                m.query(text).fields(fields).type(TextQueryType.CrossFields).operator(And)));
    }

    private static Query filter(SearchProfile profile, Filter filter, String path) {
        var name = filter.field();
        var field = profile.fields().get(name);
        if (field == null) {
            throw new InvalidSearchException(path + ".field", "unknown field");
        }
        if (!field.operators().contains(filter.operator())) {
            throw new InvalidSearchException(
                    path + ".operator", "not allowed for this field; allowed: " + field.operators());
        }
        if (filter.operator() == Operator.IN) {
            if (!(filter.value() instanceof List<?> list) || list.isEmpty() || list.size() > MAX_IN_VALUES) {
                throw new InvalidSearchException(
                        path + ".value", "must be a list of 1 to " + MAX_IN_VALUES + " values");
            }
            var values = new ArrayList<FieldValue>();
            for (int i = 0; i < list.size(); i++) {
                values.add(value(field.type(), list.get(i), path + ".value[" + i + "]"));
            }
            return Query.of(q -> q.terms(t -> t.field(name).terms(v -> v.value(values))));
        }
        var value = value(field.type(), filter.value(), path + ".value");
        var limit = JsonData.of(value._get());
        return Query.of(q -> switch (filter.operator()) {
            case EQ -> q.term(t -> t.field(name).value(value));
            case PREFIX -> q.prefix(p -> p.field(name).value(value.stringValue()));
            case GT -> q.range(r -> r.field(name).gt(limit));
            case GTE -> q.range(r -> r.field(name).gte(limit));
            case LT -> q.range(r -> r.field(name).lt(limit));
            case LTE -> q.range(r -> r.field(name).lte(limit));
            case IN -> throw new IllegalStateException("handled above");
        });
    }

    private static FieldValue value(FieldType type, Object value, String path) {
        return switch (type) {
            case KEYWORD, TEXT -> {
                if (value instanceof String string) {
                    yield FieldValue.of(string);
                }
                throw new InvalidSearchException(path, "must be a string");
            }
            case DATE -> FieldValue.of(date(value, path));
            case INTEGER -> {
                if (value instanceof Integer || value instanceof Long) {
                    yield FieldValue.of(((Number) value).longValue());
                }
                throw new InvalidSearchException(path, "must be a whole number");
            }
            case DECIMAL -> {
                if (value instanceof Number number && Double.isFinite(number.doubleValue())) {
                    yield FieldValue.of(number.doubleValue());
                }
                throw new InvalidSearchException(path, "must be a number");
            }
            case BOOLEAN -> {
                if (value instanceof Boolean bool) {
                    yield FieldValue.of(bool);
                }
                throw new InvalidSearchException(path, "must be true or false");
            }
        };
    }

    private static String date(Object value, String path) {
        try {
            var date = OffsetDateTime.parse((String) value).withOffsetSameInstant(ZoneOffset.UTC);
            if (date.getYear() >= 0 && date.getYear() <= 9999) {
                return MILLISECONDS.format(date);
            }
        } catch (DateTimeException | ClassCastException | NullPointerException e) {
            // Reported below.
        }
        throw new InvalidSearchException(path, "must be a date and time with an offset, such as 2026-01-01T00:00:00Z");
    }

    /** Ends with the ID so that rows with equal values keep a fixed order from page to page. */
    private static List<SortOptions> sort(SearchProfile profile, SearchRequest request) {
        var id = SortOptions.of(s -> s.field(f -> f.field(profile.idField()).order(SortOrder.Asc)));
        var sort = request.sort();
        if (sort == null) {
            return StringUtils.hasText(request.text())
                    ? List.of(SortOptions.of(s -> s.score(score -> score.order(SortOrder.Desc))), id)
                    : List.of(id);
        }
        var field = profile.fields().get(sort.field());
        if (field == null || !field.sortable()) {
            throw new InvalidSearchException("sort.field", "is not a sortable field");
        }
        var order = sort.direction() == Direction.DESC ? SortOrder.Desc : SortOrder.Asc;
        var requested = SortOptions.of(s -> s.field(f -> f.field(sort.field()).order(order)));
        return sort.field().equals(profile.idField()) ? List.of(requested) : List.of(requested, id);
    }
}
