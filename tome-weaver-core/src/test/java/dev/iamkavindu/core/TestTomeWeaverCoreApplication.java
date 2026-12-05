package dev.iamkavindu.core;

import org.springframework.boot.SpringApplication;

public class TestTomeWeaverCoreApplication {

	public static void main(String[] args) {
		SpringApplication.from(TomeWeaverCoreApplication::main).with(TestcontainersConfiguration.class).run(args);
	}

}
