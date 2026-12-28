package dev.iamkavindu.oracle;

import org.opensearch.testcontainers.OpenSearchContainer;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.test.context.DynamicPropertyRegistrar;

@TestConfiguration(proxyBeanMethods = false)
class TestcontainersConfiguration {

    @Bean
    OpenSearchContainer<?> openSearchContainer() {
        return new OpenSearchContainer<>("opensearchproject/opensearch:3.10.1");
    }

    @Bean
    DynamicPropertyRegistrar openSearchProperties(OpenSearchContainer<?> container) {
        return registry -> registry.add("oracle.opensearch.url", container::getHttpHostAddress);
    }
}
