package com.trustdesk;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.micrometer.metrics.test.autoconfigure.AutoConfigureMetrics;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.test.web.servlet.MockMvc;

/** Full application against a real PostgreSQL (Testcontainers), with the deterministic mock model. */
@SpringBootTest(properties = "trustdesk.ai.provider=mock")
@AutoConfigureMockMvc
@AutoConfigureMetrics
@Import(TestcontainersConfiguration.class)
public abstract class IntegrationTest {

    protected static final String AGENT = "Bearer agent-demo-token";
    protected static final String MANAGER = "Bearer manager-demo-token";

    @Autowired
    protected MockMvc mvc;
}
