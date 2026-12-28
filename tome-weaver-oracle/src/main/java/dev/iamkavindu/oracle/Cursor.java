package dev.iamkavindu.oracle;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.List;
import org.opensearch.client.opensearch._types.FieldValue;
import org.opensearch.client.opensearch._types.SortOptions;
import org.opensearch.client.opensearch._types.query_dsl.Query;
import org.opensearch.client.opensearch.core.SearchRequest.Builder;
import org.springframework.util.DigestUtils;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

/**
 * A bookmark after the last row of a batch. It carries everything needed to continue, so oracle stores nothing.
 *
 * @param search the fingerprint of the search it belongs to; continuing another search would skip rows
 * @param after the last row's sort values
 */
record Cursor(String search, List<Object> after) {

    static String fingerprint(String index, Query query, List<SortOptions> sort) {
        var search = new Builder().query(query).sort(sort).build().toJsonString();
        return DigestUtils.md5DigestAsHex((index + search).getBytes(StandardCharsets.UTF_8));
    }

    static String encode(String search, List<FieldValue> after) {
        var cursor = new Cursor(search, after.stream().map(FieldValue::_get).toList());
        return Base64.getUrlEncoder()
                .withoutPadding()
                .encodeToString(JsonMapper.shared().writeValueAsBytes(cursor));
    }

    static List<FieldValue> decode(String cursor, String search) {
        try {
            var json = new String(Base64.getUrlDecoder().decode(cursor), StandardCharsets.UTF_8);
            var decoded = JsonMapper.shared().readValue(json, Cursor.class);
            if (search.equals(decoded.search) && decoded.after != null) {
                return decoded.after.stream().map(Cursor::fieldValue).toList();
            }
        } catch (IllegalArgumentException | JacksonException | NullPointerException e) {
            throw invalid();
        }
        throw new InvalidSearchException(
                "cursor", "belongs to a different search; send the same profile, filters, text and sort");
    }

    static InvalidSearchException invalid() {
        return new InvalidSearchException("cursor", "is not a cursor returned by this API");
    }

    private static FieldValue fieldValue(Object value) {
        return switch (value) {
            case null -> FieldValue.NULL; // The last row had no value for the sort field.
            case String string -> FieldValue.of(string);
            case Integer number -> FieldValue.of(number.longValue());
            case Long number -> FieldValue.of(number);
            case Double number -> FieldValue.of(number);
            case Boolean bool -> FieldValue.of(bool);
            default -> throw invalid();
        };
    }
}
