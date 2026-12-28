package dev.iamkavindu.oracle;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.opensearch.client.opensearch.OpenSearchClient;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;

@Import(TestcontainersConfiguration.class)
@SpringBootTest
class SampleDataTests {

    // More than one batch, and not a multiple of the batch size.
    private static final int ORDERS = 5_001;

    @Autowired
    OpenSearchClient client;

    @Autowired
    OracleProperties properties;

    @Test
    void everyRunLoadsTheSameData() throws IOException {
        var sampleData = new SampleData(client, properties, ORDERS);

        sampleData.run(null);
        var first = List.of(read("orders", "orderId"), read("customers", "customerId"), read("items", "itemId"));
        sampleData.run(null);
        var second = List.of(read("orders", "orderId"), read("customers", "customerId"), read("items", "itemId"));

        assertThat(first).extracting(List::size).containsExactly(ORDERS, 10_000, 1_000);
        assertThat(second).isEqualTo(first);
    }

    @Test
    void refusesToMixWithOtherData() throws IOException {
        var other = new OracleProperties(
                properties.opensearch(),
                Map.of(
                        "customers",
                        new SearchProfile(
                                "real",
                                "customerId",
                                properties.profiles().get("customers").fields())));
        client.indices().create(c -> c.index("real-v1").aliases("real", a -> a));

        assertThatThrownBy(() -> new SampleData(client, other, ORDERS).run(null))
                .hasMessageContaining("refusing");

        assertThat(client.indices().exists(e -> e.index("real-v1")).value()).isTrue();
        assertThat(client.indices().exists(e -> e.index("real-sample")).value()).isFalse();
    }

    @SuppressWarnings("rawtypes")
    private List<Map> read(String index, String idField) throws IOException {
        return client
                .search(s -> s.index(index).size(10_000).sort(o -> o.field(f -> f.field(idField))), Map.class)
                .hits()
                .hits()
                .stream()
                .map(hit -> hit.source())
                .toList();
    }
}
