package dev.iamkavindu.oracle;

import org.springframework.boot.SpringApplication;

public class TestTomeWeaverOracleApplication {

    public static void main(String[] args) {
        SpringApplication.from(TomeWeaverOracleApplication::main)
                .with(TestcontainersConfiguration.class)
                .run(args);
    }
}
