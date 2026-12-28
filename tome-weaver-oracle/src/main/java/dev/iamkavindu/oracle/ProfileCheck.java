package dev.iamkavindu.oracle;

import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import org.opensearch.client.opensearch.OpenSearchClient;
import org.opensearch.client.opensearch._types.OpenSearchException;
import org.springframework.boot.health.contributor.AbstractHealthIndicator;
import org.springframework.boot.health.contributor.Health;
import org.springframework.stereotype.Component;

/**
 * Compares profiles with the real indexes. OpenSearch does not complain about a mismatch: filtering a text field as a
 * keyword just finds nothing.
 */
@Component
class ProfileCheck extends AbstractHealthIndicator {

    private static final Map<FieldType, Set<String>> INDEX_TYPES = Map.of(
            FieldType.KEYWORD, Set.of("keyword", "constant_keyword"),
            FieldType.TEXT, Set.of("text", "match_only_text"),
            FieldType.DATE, Set.of("date"),
            FieldType.INTEGER, Set.of("long", "integer", "short", "byte"),
            FieldType.DECIMAL, Set.of("double", "float", "half_float", "scaled_float"),
            FieldType.BOOLEAN, Set.of("boolean"));

    private final OpenSearchClient client;
    private final Map<String, SearchProfile> profiles;

    ProfileCheck(OpenSearchClient client, OracleProperties properties) {
        super("Profile check failed");
        this.client = client;
        this.profiles = properties.profiles();
    }

    @Override
    protected void doHealthCheck(Health.Builder builder) throws IOException {
        var problems = new TreeMap<String, Object>();
        for (var profile : profiles.entrySet()) {
            var found = problems(profile.getValue());
            if (!found.isEmpty()) {
                problems.put(profile.getKey(), found);
            }
        }
        builder.status(problems.isEmpty() ? "UP" : "DOWN").withDetails(problems);
    }

    List<String> problems(SearchProfile profile) throws IOException {
        // An alias can cover several indexes, so a field can have several types.
        var actual = new TreeMap<String, Set<String>>();
        try {
            client.indices()
                    .getFieldMapping(f -> f.index(profile.index())
                            .fields(List.copyOf(profile.fields().keySet())))
                    .result()
                    .values()
                    .forEach(index -> index.mappings()
                            .forEach((name, field) -> field.mapping()
                                    .values()
                                    .forEach(property -> actual.computeIfAbsent(name, n -> new TreeSet<>())
                                            .add(property._kind().jsonValue()))));
        } catch (OpenSearchException e) {
            return switch (e.status()) {
                case 404 -> List.of("index '" + profile.index() + "' does not exist");
                case 400 -> List.of("could not be checked: " + e.getMessage());
                default -> throw e;
            };
        }
        return profile.fields().entrySet().stream()
                .map(field -> {
                    var type = field.getValue().type();
                    var found = actual.get(field.getKey());
                    if (found == null) {
                        return "field '" + field.getKey() + "' is not in the index";
                    }
                    return INDEX_TYPES.get(type).containsAll(found)
                            ? null
                            : "field '" + field.getKey() + "' is " + type + " here but " + found + " in the index";
                })
                .filter(Objects::nonNull)
                .sorted()
                .toList();
    }
}
