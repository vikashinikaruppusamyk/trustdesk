package com.trustdesk.config;

import java.time.Clock;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

@Configuration
@RequiredArgsConstructor
public class WebConfig implements WebMvcConfigurer {

    private final LimitsProperties limits;

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(new AiRateLimiter(limits.aiRequestsPerMinute(), Clock.systemUTC()))
                .addPathPatterns("/api/tickets/*/triage", "/api/tickets/*/drafts", "/api/evals");
    }
}
