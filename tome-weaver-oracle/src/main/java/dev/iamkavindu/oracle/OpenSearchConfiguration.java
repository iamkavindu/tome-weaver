package dev.iamkavindu.oracle;

import java.net.URISyntaxException;
import org.apache.hc.core5.http.HttpHost;
import org.opensearch.client.opensearch.OpenSearchClient;
import org.opensearch.client.transport.OpenSearchTransport;
import org.opensearch.client.transport.httpclient5.ApacheHttpClient5TransportBuilder;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
class OpenSearchConfiguration {

    // A bean of its own so Spring closes the connections on shutdown; the client has no close method.
    @Bean
    OpenSearchTransport openSearchTransport(@Value("${oracle.opensearch.url}") String url) throws URISyntaxException {
        return ApacheHttpClient5TransportBuilder.builder(HttpHost.create(url)).build();
    }

    @Bean
    OpenSearchClient openSearchClient(OpenSearchTransport transport) {
        return new OpenSearchClient(transport);
    }
}
