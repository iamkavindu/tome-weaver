package dev.iamkavindu.oracle;

import java.time.Duration;
import java.util.Map;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/** Unknown settings are rejected so that a typo in a profile stops startup instead of being ignored. */
@ConfigurationProperties(prefix = "oracle", ignoreUnknownFields = false)
record OracleProperties(OpenSearch opensearch, Map<String, SearchProfile> profiles) {

    record OpenSearch(
            String url,
            @DefaultValue("10s") Duration timeout,
            @DefaultValue("50") int maxConnections) {}
}
