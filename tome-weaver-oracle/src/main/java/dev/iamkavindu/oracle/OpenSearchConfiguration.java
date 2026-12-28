package dev.iamkavindu.oracle;

import java.net.URISyntaxException;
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

    // A bean of its own so Spring closes the connections on shutdown; the client has no close method.
    @Bean
    OpenSearchTransport openSearchTransport(OracleProperties properties) throws URISyntaxException {
        var timeout = Timeout.of(properties.opensearch().timeout());
        return ApacheHttpClient5TransportBuilder.builder(
                        HttpHost.create(properties.opensearch().url()))
                .setRequestConfigCallback(
                        config -> config.setConnectionRequestTimeout(timeout).setResponseTimeout(timeout))
                .build();
    }

    @Bean
    OpenSearchClient openSearchClient(OpenSearchTransport transport) {
        return new OpenSearchClient(transport);
    }
}
