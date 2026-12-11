package com.trustdesk.config;

import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.security.SecurityRequirement;
import io.swagger.v3.oas.models.security.SecurityScheme;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** API description served at /v3/api-docs and browsable at /swagger-ui.html. */
@Configuration
public class OpenApiConfig {

    @Bean
    OpenAPI trustDeskOpenApi() {
        return new OpenAPI()
                .info(new Info().title("TrustDesk API").version("1.0")
                        .description("AI support operations: triage, cited drafts, approval-gated actions, traces and evals. "
                                + "Errors use {\"error\": {code, message, details, timestamp, request_id}}."))
                .components(new Components().addSecuritySchemes("bearer",
                        new SecurityScheme().type(SecurityScheme.Type.HTTP).scheme("bearer")
                                .description("AGENT or MANAGER token")))
                .addSecurityItem(new SecurityRequirement().addList("bearer"));
    }
}
