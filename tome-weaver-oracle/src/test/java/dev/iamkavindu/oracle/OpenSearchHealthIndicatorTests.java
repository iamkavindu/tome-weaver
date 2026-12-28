package dev.iamkavindu.oracle;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.health.contributor.Status;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;

@Import(TestcontainersConfiguration.class)
@SpringBootTest
class OpenSearchHealthIndicatorTests {

    @Autowired
    OpenSearchHealthIndicator indicator;

    @Test
    void upWhenOpenSearchIsReachable() {
        assertThat(indicator.health().getStatus()).isEqualTo(Status.UP);
    }

    @Test
    void downWhenOpenSearchIsUnreachable() throws Exception {
        var configuration = new OpenSearchConfiguration();
        try (var transport = configuration.openSearchTransport("http://localhost:1")) {
            var unreachable = new OpenSearchHealthIndicator(configuration.openSearchClient(transport));
            assertThat(unreachable.health().getStatus()).isEqualTo(Status.DOWN);
        }
    }
}
