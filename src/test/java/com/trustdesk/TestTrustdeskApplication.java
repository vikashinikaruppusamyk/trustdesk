package com.trustdesk;

import org.springframework.boot.SpringApplication;

public class TestTrustdeskApplication {

	public static void main(String[] args) {
		SpringApplication.from(TrustdeskApplication::main).with(TestcontainersConfiguration.class).run(args);
	}

}
