package dev.iamkavindu.oracle;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.opensearch.client.opensearch.OpenSearchClient;
import org.opensearch.client.opensearch._types.Refresh;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.health.contributor.Status;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;

/** Searches a profile that exists only in configuration, so this also shows that a new type needs no Java code. */
@Import(TestcontainersConfiguration.class)
@AutoConfigureMockMvc
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@SpringBootTest(
        properties = {
            "oracle.profiles.things.index=things",
            "oracle.profiles.things.id-field=id",
            "oracle.profiles.things.fields.id.type=keyword",
            "oracle.profiles.things.fields.id.operators=eq,in,prefix",
            "oracle.profiles.things.fields.id.sortable=true",
            "oracle.profiles.things.fields.title.type=text",
            "oracle.profiles.things.fields.note.type=text",
            "oracle.profiles.things.fields.made.type=date",
            "oracle.profiles.things.fields.made.operators=eq,in,gt,gte,lt,lte",
            "oracle.profiles.things.fields.count.type=integer",
            "oracle.profiles.things.fields.count.operators=eq,in,gt,gte,lt,lte",
            "oracle.profiles.things.fields.count.sortable=true",
            "oracle.profiles.things.fields.price.type=decimal",
            "oracle.profiles.things.fields.price.operators=eq,gte",
            "oracle.profiles.things.fields.active.type=boolean",
            "oracle.profiles.things.fields.active.operators=eq",
            "oracle.profiles.things.fields.hidden.type=keyword",
            "oracle.profiles.things.fields.hidden.operators=eq",
            "oracle.profiles.things.fields.hidden.returned=false",
            "oracle.profiles.things.fields.extra.type=text",
            "oracle.profiles.moments.index=moments",
            "oracle.profiles.moments.id-field=id",
            "oracle.profiles.moments.fields.id.type=keyword",
            "oracle.profiles.moments.fields.id.sortable=true",
            "oracle.profiles.moments.fields.at.type=date",
            "oracle.profiles.moments.fields.at.operators=eq,in,gt,gte,lt,lte",
            "oracle.profiles.wrong.index=moments",
            "oracle.profiles.wrong.id-field=id",
            "oracle.profiles.wrong.fields.id.type=keyword",
            "oracle.profiles.wrong.fields.id.sortable=true",
            "oracle.profiles.wrong.fields.at.type=keyword",
            "oracle.profiles.wrong.fields.nope.type=keyword",
            "oracle.profiles.gone.index=gone",
            "oracle.profiles.gone.id-field=id",
            "oracle.profiles.gone.fields.id.type=keyword",
            "oracle.profiles.gone.fields.id.sortable=true",
            "oracle.profiles.plain.index=things",
            "oracle.profiles.plain.id-field=id",
            "oracle.profiles.plain.fields.id.type=keyword",
            "oracle.profiles.plain.fields.id.sortable=true"
        })
class SearchApiTests {

    @Autowired
    MockMvcTester mvc;

    @BeforeAll
    void index(@Autowired OpenSearchClient client) throws IOException {
        client.indices()
                .create(c -> c.index("things")
                        .mappings(m -> m.properties("id", p -> p.keyword(k -> k))
                                .properties("hidden", p -> p.keyword(k -> k))
                                .properties("extra", p -> p.text(t -> t))));
        client.indices()
                .create(c -> c.index("moments")
                        .mappings(
                                m -> m.properties("id", p -> p.keyword(k -> k)).properties("at", p -> p.date(d -> d))));
        for (var at : List.of("2026-01-01T00:00:00Z", "2026-01-01T00:00:00.500Z", "2026-01-01T00:00:01Z")) {
            client.index(
                    i -> i.index("moments").document(Map.of("id", at, "at", at)).refresh(Refresh.True));
        }
        var documents = List.of(
                Map.of(
                        "id",
                        "a1",
                        "title",
                        "blue lamp",
                        "note",
                        "for the desk",
                        "made",
                        "2026-01-01T00:00:00Z",
                        "count",
                        1,
                        "price",
                        9.99,
                        "active",
                        true,
                        "hidden",
                        "x",
                        "unlisted",
                        "secret"),
                Map.of(
                        "id",
                        "a2",
                        "title",
                        "blue chair",
                        "note",
                        "oak",
                        "made",
                        "2026-01-02T00:00:00Z",
                        "count",
                        2,
                        "price",
                        20,
                        "active",
                        false),
                Map.of(
                        "id",
                        "a3",
                        "title",
                        "red lamp",
                        "note",
                        "blue shade, blue base, blue cord",
                        "made",
                        "2026-01-03T00:00:00Z",
                        "count",
                        2,
                        "price",
                        30.5,
                        "active",
                        true),
                // No count: sorts last in either direction.
                Map.of(
                        "id",
                        "b1",
                        "title",
                        "shelf",
                        "note",
                        "oak",
                        "made",
                        "2026-01-04T00:00:00Z",
                        "price",
                        40,
                        "active",
                        true));
        for (var document : documents) {
            client.index(i -> i.index("things")
                    .id((String) document.get("id"))
                    .document(document)
                    .refresh(Refresh.True));
        }
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', quoteCharacter = '`', textBlock = """
                    {}                                                                     | a1,a2,a3,b1
                    {"filters": null, "text": " "}                                         | a1,a2,a3,b1
                    {"filters": [{"field": "id", "operator": "eq", "value": "a2"}]}        | a2
                    {"filters": [{"field": "id", "operator": "in", "value": ["b1","a1"]}]} | a1,b1
                    {"filters": [{"field": "id", "operator": "prefix", "value": "a"}]}     | a1,a2,a3
                    {"filters": [{"field": "count", "operator": "eq", "value": 2}]}        | a2,a3
                    {"filters": [{"field": "count", "operator": "gt", "value": 1}]}        | a2,a3
                    {"filters": [{"field": "count", "operator": "gte", "value": 1}]}       | a1,a2,a3
                    {"filters": [{"field": "count", "operator": "lt", "value": 2}]}        | a1
                    {"filters": [{"field": "count", "operator": "lte", "value": 2}]}       | a1,a2,a3
                    {"filters": [{"field": "price", "operator": "eq", "value": 9.99}]}     | a1
                    {"filters": [{"field": "price", "operator": "gte", "value": 30}]}      | a3,b1
                    {"filters": [{"field": "active", "operator": "eq", "value": false}]}   | a2
                    {"filters": [{"field": "hidden", "operator": "eq", "value": "x"}]}     | a1
                    {"filters": [{"field": "made", "operator": "eq", "value": "2026-01-02T05:30:00+05:30"}]}   | a2
                    {"filters": [{"field": "made", "operator": "in", "value": ["2026-01-02T00:00:00Z"]}]}      | a2
                    {"filters": [{"field": "made", "operator": "gte", "value": "2026-01-02T00:00:00Z"}, {"field": "made", "operator": "lt", "value": "2026-01-04T00:00:00Z"}]} | a2,a3
                    {"filters": [{"field": "id", "operator": "eq", "value": "nope"}]}      | ``
                    {"text": "lamp"}                                                       | a1,a3
                    {"text": "blue oak"}                                                   | a2
                    {"text": "lamp", "filters": [{"field": "count", "operator": "eq", "value": 2}]} | a3
                    {"sort": {"field": "id", "direction": "desc"}}                         | b1,a3,a2,a1
                    {"sort": {"field": "count"}}                                           | a1,a2,a3,b1
                    {"sort": {"field": "count", "direction": "desc"}}                      | a2,a3,a1,b1
                    {"page": 2, "size": 3}                                                 | b1
                    {"page": 3, "size": 3}                                                 | ``
                    """)
    void findsRows(String search, String ids) {
        var result = search(search);

        assertThat(result).hasStatusOk();
        assertThat(result).bodyJson().extractingPath("$.items[*].id").asArray().containsExactly((Object[])
                (ids.isEmpty() ? new String[0] : ids.split(",")));
    }

    @Test
    void returnsOnlyListedFields() {
        assertThat(search("{\"filters\": [{\"field\": \"id\", \"operator\": \"eq\", \"value\": \"a1\"}]}"))
                .bodyJson()
                .isStrictlyEqualTo("""
                        {"items": [{"id": "a1", "title": "blue lamp", "note": "for the desk",
                          "made": "2026-01-01T00:00:00Z", "count": 1, "price": 9.99, "active": true}], "total": 1, "nextCursor": null}
                        """);
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', quoteCharacter = '`', textBlock = """
                    {"profile": ""}                                                       | profile
                    {"profile": "nope"}                                                   | profile
                    {"filter": []}                                                        | filter
                    {"filters": [null]}                                                   | filters[0]
                    {"filters": [{"operator": "eq", "value": 1}]}                         | filters[0].field
                    {"filters": [{"field": "id", "value": "a1"}]}                         | filters[0].operator
                    {"filters": [{"field": "id", "operator": "eq"}]}                      | filters[0].value
                    {"filters": [{"field": "nope", "operator": "eq", "value": 1}]}        | filters[0].field
                    {"filters": [{"field": "unlisted", "operator": "eq", "value": "secret"}]} | filters[0].field
                    {"filters": [{"field": "id", "operator": "like", "value": "a"}]}      | filters[0].operator
                    {"filters": [{"field": "id", "operator": "gt", "value": "a"}]}        | filters[0].operator
                    {"filters": [{"field": "title", "operator": "eq", "value": "lamp"}]}  | filters[0].operator
                    {"filters": [{"field": "id", "operator": "eq", "value": 1}]}          | filters[0].value
                    {"filters": [{"field": "id", "operator": "eq", "value": ["a1"]}]}     | filters[0].value
                    {"filters": [{"field": "id", "operator": "in", "value": "a1"}]}       | filters[0].value
                    {"filters": [{"field": "id", "operator": "in", "value": []}]}         | filters[0].value
                    {"filters": [{"field": "id", "operator": "in", "value": ["a1", null]}]} | filters[0].value[1]
                    {"filters": [{"field": "count", "operator": "eq", "value": 1.5}]}     | filters[0].value
                    {"filters": [{"field": "count", "operator": "eq", "value": 99999999999999999999}]} | filters[0].value
                    {"filters": [{"field": "price", "operator": "eq", "value": "9.99"}]}  | filters[0].value
                    {"filters": [{"field": "price", "operator": "eq", "value": 1e999}]}   | filters[0].value
                    {"filters": [{"field": "active", "operator": "eq", "value": "true"}]} | filters[0].value
                    {"filters": [{"field": "made", "operator": "eq", "value": "2026-01-01"}]} | filters[0].value
                    {"filters": [{"field": "made", "operator": "eq", "value": "now-1d"}]} | filters[0].value
                    {"filters": [{"field": "made", "operator": "eq", "value": 5}]}        | filters[0].value
                    {"filters": [{"field": "made", "operator": "eq", "value": "+12026-01-01T00:00:00Z"}]} | filters[0].value
                    {"profile": "plain", "text": "lamp"}                                  | text
                    {"sort": {"field": "made"}}                                           | sort.field
                    {"sort": {"field": "nope"}}                                           | sort.field
                    {"sort": {"field": "id", "direction": "up"}}                          | sort.direction
                    {"page": 0}                                                           | page
                    {"page": 501, "size": 20}                                             | page
                    {"page": 2147483647, "size": 1000}                                    | page
                    {"size": 0}                                                           | size
                    {"size": 1001}                                                        | size
                    {"size":                                                              | ``
                    """)
    void rejectsInvalidSearches(String search, String field) {
        var result = search(search);

        assertThat(result).hasStatus(400).hasContentType(MediaType.APPLICATION_PROBLEM_JSON);
        assertThat(result)
                .bodyJson()
                .hasPathSatisfying(
                        "$.type", type -> assertThat(type).isEqualTo("urn:tome-weaver:problem:invalid-search"))
                .extractingPath("$.errors[*].field")
                .asArray()
                .containsExactly(field);
    }

    @Test
    void allowsTheLastPageWithinTheLimit() {
        assertThat(search("{\"page\": 500, \"size\": 20}")).hasStatusOk();
    }

    @ParameterizedTest
    @CsvSource({"eq, 1", "gt, 2", "gte, 3", "lt, 0", "lte, 1"})
    void comparesDatesToTheMillisecond(String operator, int rows) {
        for (var date : List.of("2026-01-01T00:00:00Z", "2026-01-01T00:00:00.000Z")) {
            assertThat(search("""
                                    {"profile": "moments", "filters": [{"field": "at", "operator": "%s", "value": "%s"}]}
                                    """.formatted(operator, date)))
                    .bodyJson()
                    .extractingPath("$.total")
                    .isEqualTo(rows);
        }
    }

    @Test
    void rejectsSearchesTooLargeForOpenSearch() {
        var words = IntStream.range(0, 500)
                .mapToObj(n -> Character.toString(0x4e00 + n))
                .collect(Collectors.joining());

        assertThat(search("{\"text\": \"" + words + "\"}"))
                .hasStatus(400)
                .hasContentType(MediaType.APPLICATION_PROBLEM_JSON);
    }

    @Test
    void refusesProfilesThatDoNotMatchTheirIndex(@Autowired ProfileCheck check) {
        for (var profile : List.of("wrong", "gone")) {
            assertThat(search("{\"profile\": \"" + profile + "\"}"))
                    .hasStatus(500)
                    .bodyJson()
                    .extractingPath("$.type")
                    .isEqualTo("urn:tome-weaver:problem:search-failed");
        }

        var health = check.health();
        assertThat(health.getStatus()).isEqualTo(Status.DOWN);
        assertThat(health.getDetails())
                .containsEntry("gone", List.of("index 'gone' does not exist"))
                .containsEntry(
                        "wrong",
                        List.of(
                                "field 'at' is KEYWORD here but [date] in the index",
                                "field 'nope' is not in the index"))
                .doesNotContainKeys("things", "moments");
    }

    /** Uses the "things" profile unless the search names another. */
    private MvcTestResult search(String search) {
        var body = search.contains("\"profile\"")
                ? search
                : search.replaceFirst("\\{", "{\"profile\": \"things\"" + (search.equals("{}") ? "" : ","));
        return mvc.post()
                .uri("/api/v1/search")
                .contentType(MediaType.APPLICATION_JSON)
                .content(body)
                .exchange();
    }
}
