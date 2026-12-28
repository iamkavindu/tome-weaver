package dev.iamkavindu.oracle;

import static org.assertj.core.api.Assertions.assertThat;

import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.util.Collections;
import java.util.HashSet;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;
import java.util.stream.Collectors;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.micrometer.tracing.test.autoconfigure.AutoConfigureTracing;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;

/** Uses a fake OpenSearch, because a real one cannot be told to fail in a particular way. */
@SpringBootTest(properties = {"oracle.opensearch.timeout=300ms", "oracle.opensearch.max-connections=2"})
@AutoConfigureMockMvc
@AutoConfigureTracing
@ExtendWith(OutputCaptureExtension.class)
class SearchFailureTests {

    private static final String ORDERS_FIELDS = "{\"orders\": {\"mappings\": {"
            + Map.of(
                            "orderId", "keyword",
                            "customerId", "keyword",
                            "status", "keyword",
                            "createdAt", "date",
                            "total", "double",
                            "notes", "text")
                    .entrySet()
                    .stream()
                    .map(field -> "\"%1$s\": {\"full_name\": \"%1$s\", \"mapping\": {\"%1$s\": {\"type\": \"%2$s\"}}}"
                            .formatted(field.getKey(), field.getValue()))
                    .collect(Collectors.joining(", "))
            + "}}}";

    private static final HttpServer openSearch = start();
    private static volatile int status;
    private static volatile String body;
    private static volatile int delay;
    private static volatile String query;

    @Autowired
    MockMvcTester mvc;

    private static HttpServer start() {
        try {
            var server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
            server.setExecutor(Executors.newVirtualThreadPerTaskExecutor());
            server.createContext("/", exchange -> {
                if (exchange.getRequestURI().getPath().contains("/_mapping/field/")) {
                    exchange.getResponseHeaders().add("Content-Type", "application/json");
                    exchange.sendResponseHeaders(200, 0);
                    try (var response = exchange.getResponseBody()) {
                        response.write(ORDERS_FIELDS.getBytes());
                    }
                    return;
                }
                query = exchange.getRequestURI().getQuery();
                try {
                    Thread.sleep(delay);
                } catch (InterruptedException e) {
                    throw new IOException(e);
                }
                exchange.getResponseHeaders().add("Content-Type", "application/json");
                exchange.sendResponseHeaders(status, 0);
                try (var response = exchange.getResponseBody()) {
                    response.write(body.getBytes());
                }
            });
            server.start();
            return server;
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    @DynamicPropertySource
    static void url(DynamicPropertyRegistry registry) {
        registry.add(
                "oracle.opensearch.url",
                () -> "http://localhost:" + openSearch.getAddress().getPort());
    }

    @AfterAll
    static void stop() {
        openSearch.stop(0);
    }

    @ParameterizedTest
    @CsvSource({"429, 0, 503", "502, 0, 503", "503, 0, 503", "504, 0, 503", "200, 2000, 504"})
    void reportsTemporaryFailures(int openSearchStatus, int openSearchDelay, int expected) {
        for (var answer : new String[] {
            "{\"error\": {\"type\": \"x\", \"reason\": \"x\"}, \"status\": " + openSearchStatus + "}", "not JSON"
        }) {
            status = openSearchStatus;
            body = answer;
            delay = openSearchDelay;

            assertThat(search())
                    .hasStatus(expected)
                    .hasContentType(MediaType.APPLICATION_PROBLEM_JSON)
                    .bodyJson()
                    .extractingPath("$.type")
                    .isEqualTo(
                            "urn:tome-weaver:problem:" + (expected == 504 ? "search-timeout" : "search-unavailable"));
        }
    }

    @Test
    void reportsBusyConnectionsAsTemporary() throws Exception {
        status = 200;
        body = "{}";
        delay = 2000;

        try (var callers = Executors.newVirtualThreadPerTaskExecutor()) {
            var searches = Collections.nCopies(
                    20, (Callable<Integer>) () -> search().getResponse().getStatus());
            var statuses = new HashSet<Integer>();
            for (var search : callers.invokeAll(searches)) {
                statuses.add(search.get());
            }
            assertThat(statuses).containsExactlyInAnyOrder(503, 504);
        }
    }

    @Test
    void refusesPartialResultsAndLogsTheTraceButNoValues(CapturedOutput output) {
        status = 200;
        delay = 0;
        body = """
                {"took": 1, "timed_out": false, "_shards": {"total": 1, "successful": 1, "failed": 0},
                 "hits": {"total": {"value": 0, "relation": "eq"}, "hits": []}}
                """;

        assertThat(search()).hasStatusOk();

        assertThat(query).contains("allow_partial_search_results=false");
        assertThat(output)
                .contains("Searched profile=orders", "0af7651916cd43dd8448eb211c80319c")
                .doesNotContain("private-value");
    }

    private MvcTestResult search() {
        return mvc.post()
                .uri("/api/v1/search")
                .header("traceparent", "00-0af7651916cd43dd8448eb211c80319c-b7ad6b7169203331-01")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"profile": "orders", "text": "private-value",
                         "filters": [{"field": "customerId", "operator": "eq", "value": "private-value"}]}
                        """)
                .exchange();
    }
}
