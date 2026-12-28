package dev.iamkavindu.oracle;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.ConfigDataApplicationContextInitializer;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

class SearchProfileTests {

    @EnableConfigurationProperties(OracleProperties.class)
    static class Configuration {}

    private final ApplicationContextRunner runner =
            new ApplicationContextRunner().withUserConfiguration(Configuration.class);

    @Test
    void loadsProfilesFromApplicationYaml() {
        runner.withInitializer(new ConfigDataApplicationContextInitializer()).run(context -> {
            var profiles = context.getBean(OracleProperties.class).profiles();
            assertThat(profiles).containsOnlyKeys("orders", "customers", "items");
            var orders = profiles.get("orders");
            assertThat(orders.idField()).isEqualTo("orderId");
            assertThat(orders.fields().get("createdAt"))
                    .isEqualTo(new SearchProfile.Field(
                            FieldType.DATE, Set.of(Operator.GT, Operator.GTE, Operator.LT, Operator.LTE), true, true));
            assertThat(orders.fields().get("notes"))
                    .isEqualTo(new SearchProfile.Field(FieldType.TEXT, Set.of(), false, true));
        });
    }

    /** Each row changes one setting of a valid profile. */
    @ParameterizedTest
    @CsvSource(delimiter = '|', textBlock = """
                    index=                   | index is required
                    id-field=missing         | id-field 'missing' must name a sortable, returned keyword field
                    id-field=count           | id-field 'count' must name a sortable, returned keyword field
                    fields.id.sortable=false | id-field 'id' must name a sortable, returned keyword field
                    fields.id.returned=false | id-field 'id' must name a sortable, returned keyword field
                    fields.extra.returned=no | type is required
                    fields.count.type=number | FieldType
                    fields.count.operators=prefix | INTEGER fields allow only the operators
                    fields.note.operators=gte     | TEXT fields allow only the operators
                    fields.note.sortable=true     | TEXT fields cannot be sortable
                    fields.count.sortabel=true    | sortabel
                    """)
    void invalidProfileStopsStartup(String change, String message) {
        var profile = "oracle.profiles.things.";
        var valid = runner.withPropertyValues(
                profile + "index=things",
                profile + "id-field=id",
                profile + "fields.id.type=keyword",
                profile + "fields.id.sortable=true",
                profile + "fields.count.type=integer",
                profile + "fields.count.sortable=true",
                profile + "fields.note.type=text");
        valid.run(context -> assertThat(context).hasNotFailed());
        valid.withPropertyValues(profile + change)
                .run(context -> assertThat(context)
                        .getFailure()
                        .hasStackTraceContaining("things")
                        .hasStackTraceContaining(message));
    }
}
