package dev.iamkavindu.oracle;

import java.util.Map;
import org.springframework.boot.context.properties.ConfigurationProperties;

/** Unknown settings are rejected so that a typo in a profile stops startup instead of being ignored. */
@ConfigurationProperties(prefix = "oracle", ignoreUnknownFields = false)
record OracleProperties(OpenSearch opensearch, Map<String, SearchProfile> profiles) {

    record OpenSearch(String url) {}
}
