package dev.iamkavindu.oracle;

import java.net.URISyntaxException;
import org.apache.hc.client5.http.config.ConnectionConfig;
import org.apache.hc.client5.http.impl.nio.PoolingAsyncClientConnectionManagerBuilder;
import org.apache.hc.core5.http.HttpHost;
import org.apache.hc.core5.util.Timeout;
import org.opensearch.client.opensearch.OpenSearchClient;
import org.opensearch.client.transport.OpenSearchTransport;
import org.opensearch.client.transport.httpclient5.ApacheHttpClient5TransportBuilder;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(OracleProperties.class)
class OpenSearchConfiguration {

    private static final Timeout ONE_SECOND = Timeout.ofSeconds(1);

    // A bean of its own so Spring closes the connections on shutdown; the client has no close method.
    @Bean
    OpenSearchTransport openSearchTransport(OracleProperties properties) throws URISyntaxException {
        var timeout = Timeout.of(properties.opensearch().timeout());
        int max = properties.opensearch().maxConnections();
        var connections = PoolingAsyncClientConnectionManagerBuilder.create()
                .setMaxConnPerRoute(max)
                .setMaxConnTotal(max)
                .setDefaultConnectionConfig(
                        ConnectionConfig.custom().setConnectTimeout(ONE_SECOND).build())
                .build();
        return ApacheHttpClient5TransportBuilder.builder(
                        HttpHost.create(properties.opensearch().url()))
                .setRequestConfigCallback(
                        config -> config.setConnectionRequestTimeout(ONE_SECOND).setResponseTimeout(timeout))
                .setHttpClientConfigCallback(http -> http.setConnectionManager(connections))
                .build();
    }

    @Bean
    OpenSearchClient openSearchClient(OpenSearchTransport transport) {
        return new OpenSearchClient(transport);
    }
}
