package dev.iamkavindu.oracle;

import java.io.IOException;
import org.opensearch.client.opensearch.OpenSearchClient;
import org.opensearch.client.opensearch._types.HealthStatus;
import org.springframework.boot.health.contributor.AbstractHealthIndicator;
import org.springframework.boot.health.contributor.Health;
import org.springframework.stereotype.Component;

@Component
class OpenSearchHealthIndicator extends AbstractHealthIndicator {

    private final OpenSearchClient client;

    OpenSearchHealthIndicator(OpenSearchClient client) {
        super("OpenSearch health check failed");
        this.client = client;
    }

    @Override
    protected void doHealthCheck(Health.Builder builder) throws IOException {
        var status = client.cluster().health().status();
        // Yellow is normal for a single node: replicas have nowhere to go, but searches work.
        builder.status(status == HealthStatus.Red ? "DOWN" : "UP").withDetail("cluster", status.jsonValue());
    }
}
