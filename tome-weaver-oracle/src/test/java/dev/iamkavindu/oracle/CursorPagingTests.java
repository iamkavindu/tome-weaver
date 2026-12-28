package dev.iamkavindu.oracle;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.IntStream;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.opensearch.client.opensearch.OpenSearchClient;
import org.opensearch.client.opensearch.core.BulkRequest;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

@Import(TestcontainersConfiguration.class)
@AutoConfigureMockMvc
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@SpringBootTest(
        properties = {
            "oracle.profiles.rows.index=rows",
            "oracle.profiles.rows.id-field=id",
            "oracle.profiles.rows.fields.id.type=keyword",
            "oracle.profiles.rows.fields.id.sortable=true",
            "oracle.profiles.rows.fields.word.type=keyword",
            "oracle.profiles.rows.fields.word.sortable=true",
            "oracle.profiles.rows.fields.word.operators=eq",
            "oracle.profiles.rows.fields.whole.type=integer",
            "oracle.profiles.rows.fields.whole.sortable=true",
            "oracle.profiles.rows.fields.decimal.type=decimal",
            "oracle.profiles.rows.fields.decimal.sortable=true",
            "oracle.profiles.rows.fields.time.type=date",
            "oracle.profiles.rows.fields.time.sortable=true",
            "oracle.profiles.rows.fields.flag.type=boolean",
            "oracle.profiles.rows.fields.flag.sortable=true",
            "oracle.profiles.rows.fields.note.type=text"
        })
class CursorPagingTests {

    /** Past the 10,000-row limit, and not a multiple of the batch size. */
    private static final int ROWS = 10_500;

    @Autowired
    MockMvcTester mvc;

    /** Every sort field has only two values and is missing from half of the rows, so batches end inside both. */
    @BeforeAll
    void index(@Autowired OpenSearchClient client) throws IOException {
        client.indices()
                .create(c -> c.index("rows")
                        .mappings(m -> m.properties("id", p -> p.keyword(k -> k))
                                .properties("word", p -> p.keyword(k -> k))
                                .properties("whole", p -> p.long_(l -> l))
                                .properties("decimal", p -> p.double_(d -> d))
                                .properties("time", p -> p.date(d -> d))
                                .properties("flag", p -> p.boolean_(b -> b))));
        var bulk = new BulkRequest.Builder().index("rows");
        for (int n = 0; n < ROWS; n++) {
            var row = new HashMap<String, Object>(Map.of("id", id(n), "note", n % 3 == 0 ? "blue" : "blue blue lamp"));
            if (n % 2 == 0) {
                boolean first = n % 4 == 0;
                row.put("word", first ? "a" : "b");
                row.put("whole", first ? 1 : Long.MAX_VALUE - 1);
                row.put("decimal", first ? 0.1 : 2.5);
                row.put("time", first ? "2026-01-01T00:00:00.123Z" : "2026-01-02T00:00:00Z");
                row.put("flag", first);
            }
            bulk.operations(o -> o.index(i -> i.document(row)));
        }
        assertThat(client.bulk(bulk.build()).errors()).isFalse();
        client.indices().refresh(r -> r.index("rows"));
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "",
                ", \"text\": \"blue\"",
                ", \"sort\": {\"field\": \"id\", \"direction\": \"desc\"}",
                ", \"sort\": {\"field\": \"word\"}",
                ", \"sort\": {\"field\": \"word\", \"direction\": \"desc\"}",
                ", \"sort\": {\"field\": \"whole\"}",
                ", \"sort\": {\"field\": \"whole\", \"direction\": \"desc\"}",
                ", \"sort\": {\"field\": \"decimal\"}",
                ", \"sort\": {\"field\": \"decimal\", \"direction\": \"desc\"}",
                ", \"sort\": {\"field\": \"time\"}",
                ", \"sort\": {\"field\": \"time\", \"direction\": \"desc\"}",
                ", \"sort\": {\"field\": \"flag\"}",
                ", \"sort\": {\"field\": \"flag\", \"direction\": \"desc\"}"
            })
    void readsEveryRowOnce(String search) {
        var ids = new ArrayList<String>();
        var batch = search("rows", search, 200);
        assertThat(batch.get("total").asInt()).isEqualTo(ROWS);
        batch.get("items").forEach(row -> ids.add(row.get("id").asString()));
        while (!batch.get("nextCursor").isNull()) {
            batch = search("rows", search + cursor(batch.get("nextCursor").asString()), 200);
            assertThat(batch.get("total").asInt()).isEqualTo(ROWS);
            batch.get("items").forEach(row -> ids.add(row.get("id").asString()));
        }

        assertThat(ids).hasSize(ROWS);
        assertThat(ids)
                .containsExactlyInAnyOrderElementsOf(
                        IntStream.range(0, ROWS).mapToObj(CursorPagingTests::id).toList());
    }

    @Test
    void rejectsCursorsThatDoNotFitTheSearch() {
        var byId = search("rows", "", 200).get("nextCursor").asString();

        assertError("cursor", search("rows", cursor("nonsense!"), 400));
        assertError("cursor", search("rows", cursor(""), 400));
        assertError("cursor", search("rows", cursor(encode("null")), 400));
        var decoded = new String(Base64.getUrlDecoder().decode(byId));
        var start = decoded.substring(0, decoded.indexOf("\"after\""));
        for (var altered : List.of("\"other\": 1}", "\"after\": []}", "\"after\": [{}]}")) {
            assertError("cursor", search("rows", cursor(encode(start + altered)), 400));
        }
        assertError("cursor", search("rows", ", \"text\": \"blue\"" + cursor(byId), 400));
        assertError(
                "cursor",
                search(
                        "rows",
                        ", \"filters\": [{\"field\": \"word\", \"operator\": \"eq\", \"value\": \"a\"}]" + cursor(byId),
                        400));
        assertError("cursor", search("rows", ", \"sort\": {\"field\": \"word\"}" + cursor(byId), 400));
        assertError("cursor", search("orders", cursor(byId), 400));
        assertError("page", search("rows", ", \"page\": 1" + cursor(byId), 400));
    }

    private static void assertError(String field, JsonNode problem) {
        assertThat(problem.at("/errors/0/field").asString()).isEqualTo(field);
    }

    private static String id(int n) {
        return "R%05d".formatted(n);
    }

    private static String cursor(String cursor) {
        return ", \"cursor\": \"" + cursor + "\"";
    }

    private static String encode(String json) {
        return Base64.getUrlEncoder().encodeToString(json.getBytes());
    }

    private JsonNode search(String profile, String rest, int status) {
        var result = mvc.post()
                .uri("/api/v1/search")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"profile\": \"" + profile + "\", \"size\": 1000" + rest + "}")
                .exchange();
        assertThat(result).as(rest).hasStatus(status);
        return JsonMapper.shared().readTree(result.getResponse().getContentAsByteArray());
    }
}
