package dev.iamkavindu.oracle;

import java.io.IOException;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.function.IntFunction;
import org.opensearch.client.opensearch.OpenSearchClient;
import org.opensearch.client.opensearch._types.mapping.DynamicMapping;
import org.opensearch.client.opensearch._types.mapping.Property;
import org.opensearch.client.opensearch.core.BulkRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;
import org.springframework.util.Assert;

/** Rebuilds the sample indexes. The data is the same on every run: fixed seeds and no current time. */
@Component
@Profile("seed")
class SampleData implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(SampleData.class);

    private static final int BATCH_SIZE = 5_000;
    private static final int CUSTOMERS = 10_000;
    private static final int ITEMS = 1_000;
    private static final Instant START = Instant.parse("2025-01-01T00:00:00Z");
    private static final int TWO_YEARS_IN_SECONDS = 2 * 365 * 24 * 60 * 60;

    private static final List<String> STATUSES = List.of("PENDING", "PAID", "SHIPPED", "DELIVERED", "CANCELLED");
    private static final List<String> COUNTRIES = List.of("LK", "IN", "SG", "GB", "DE", "US", "BR", "JP");
    private static final List<String> CATEGORIES = List.of("LIGHTING", "FURNITURE", "KITCHEN", "GARDEN", "BOOKS");
    private static final List<String> FIRST_NAMES = List.of("Amara", "Noah", "Mei", "Lucas", "Ishara", "Zoë", "Omar");
    private static final List<String> LAST_NAMES = List.of("Silva", "O'Brien", "Tanaka", "Müller", "Khan", "Smith");
    private static final List<String> COLOURS = List.of("blue", "red", "green", "black", "white", "oak");
    private static final List<String> PRODUCTS = List.of("lamp", "chair", "kettle", "shelf", "notebook", "planter");
    // Commas, quotes, line breaks and a leading "=" are there to exercise CSV exports.
    private static final List<String> NOTES = List.of(
            "Leave at the front door",
            "Gift wrap, please",
            "Customer said \"call first\"",
            "Ring twice\nthen wait",
            "=1+1");

    private final OpenSearchClient client;
    private final OracleProperties properties;
    private final int orders;

    SampleData(OpenSearchClient client, OracleProperties properties, @Value("${seed.orders}") int orders) {
        this.client = client;
        this.properties = properties;
        this.orders = orders;
    }

    @Override
    public void run(ApplicationArguments args) throws IOException {
        var random = new Random(1);
        load("customers", CUSTOMERS, n -> customer(n, random));
        random.setSeed(2);
        load("items", ITEMS, n -> item(n, random));
        random.setSeed(3);
        load("orders", orders, n -> order(n, random));
    }

    private void load(String profileName, int count, IntFunction<Map<String, Object>> document) throws IOException {
        var profile = properties.profiles().get(profileName);
        var alias = profile.index();
        var index = alias + "-sample";

        client.indices().delete(d -> d.index(index).ignoreUnavailable(true));
        Assert.state(
                !client.indices().exists(e -> e.index(alias)).value(),
                () -> "'" + alias + "' already points to data that is not sample data; refusing to mix them");

        var mapping = new HashMap<String, Property>();
        profile.fields().forEach((name, field) -> mapping.put(name, property(field.type())));
        // Strict: fail if the generated data and the profile disagree.
        client.indices()
                .create(c -> c.index(index)
                        .settings(s -> s.numberOfReplicas(0))
                        .mappings(m -> m.dynamic(DynamicMapping.Strict).properties(mapping)));

        for (int from = 1; from <= count; from += BATCH_SIZE) {
            var bulk = new BulkRequest.Builder().index(index);
            for (int n = from; n < from + BATCH_SIZE && n <= count; n++) {
                var source = document.apply(n);
                var id = (String) source.get(profile.idField());
                bulk.operations(o -> o.index(i -> i.id(id).document(source)));
            }
            var response = client.bulk(bulk.build());
            Assert.state(
                    !response.errors(),
                    () -> "Loading " + index + " failed: "
                            + response.items().stream()
                                    .filter(item -> item.error() != null)
                                    .findFirst()
                                    .map(item -> item.error().reason())
                                    .orElse("unknown"));
        }
        client.indices().refresh(r -> r.index(index));
        // Last, so a half-loaded index is never searchable.
        client.indices().putAlias(a -> a.index(index).name(alias));
        log.info("Loaded {} {}", count, profileName);
    }

    private static Property property(FieldType type) {
        return switch (type) {
            case KEYWORD -> Property.of(p -> p.keyword(k -> k));
            case TEXT -> Property.of(p -> p.text(t -> t));
            case DATE -> Property.of(p -> p.date(d -> d));
            case INTEGER -> Property.of(p -> p.long_(l -> l));
            case DECIMAL -> Property.of(p -> p.double_(d -> d));
            case BOOLEAN -> Property.of(p -> p.boolean_(b -> b));
        };
    }

    private static Map<String, Object> order(int n, Random random) {
        var order = new HashMap<String, Object>();
        order.put("orderId", "ORD-%07d".formatted(n));
        order.put("customerId", "CUS-%05d".formatted(1 + random.nextInt(CUSTOMERS)));
        order.put("status", pick(STATUSES, random));
        order.put("createdAt", date(random));
        order.put("total", money(random));
        if (random.nextInt(4) == 0) {
            order.put("notes", pick(NOTES, random));
        }
        return order;
    }

    private static Map<String, Object> customer(int n, Random random) {
        var customer = new HashMap<String, Object>();
        customer.put("customerId", "CUS-%05d".formatted(n));
        customer.put("name", pick(FIRST_NAMES, random) + " " + pick(LAST_NAMES, random));
        // Some customers have no email, so sorting on a missing value can be tested.
        if (random.nextInt(20) != 0) {
            customer.put("email", "customer%d@example.com".formatted(n));
        }
        customer.put("country", pick(COUNTRIES, random));
        customer.put("active", random.nextInt(10) != 0);
        customer.put("registeredAt", date(random));
        return customer;
    }

    private static Map<String, Object> item(int n, Random random) {
        var name = pick(COLOURS, random) + " " + pick(PRODUCTS, random);
        return Map.of(
                "itemId", "ITM-%04d".formatted(n),
                "name", name,
                "description", "A " + name + " for everyday use",
                "category", pick(CATEGORIES, random),
                "price", money(random),
                "stock", random.nextInt(500));
    }

    private static String pick(List<String> values, Random random) {
        return values.get(random.nextInt(values.size()));
    }

    private static String date(Random random) {
        return START.plusSeconds(random.nextInt(TWO_YEARS_IN_SECONDS)).toString();
    }

    private static double money(Random random) {
        return (100 + random.nextInt(100_000)) / 100.0;
    }
}
