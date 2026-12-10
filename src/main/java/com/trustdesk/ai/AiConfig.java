package com.trustdesk.ai;

import com.trustdesk.config.LimitsProperties;
import com.trustdesk.config.TrustDeskProperties;
import io.micrometer.core.instrument.MeterRegistry;
import java.time.Clock;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Slf4j
@Configuration
public class AiConfig {

    @Bean
    ChatModel chatModel(TrustDeskProperties props, LimitsProperties limits, MeterRegistry registry) {
        ChatModel budgeted = new BudgetedChatModel(provider(props.ai()), limits.dailyBudgetUsd(), limits.dailyCallLimit(),
                props.businessZone(), Clock.systemUTC());
        return new MeteredChatModel(budgeted, registry);
    }

    private static ChatModel provider(TrustDeskProperties.Ai ai) {
        if (ai.isMock()) {
            log.info("AI provider: mock (deterministic, no network)");
            return new MockChatModel();
        }
        if (!"openrouter".equalsIgnoreCase(ai.provider())) {
            throw new IllegalStateException("Unknown AI_PROVIDER '" + ai.provider() + "'. Use 'mock' or 'openrouter'.");
        }
        if (ai.apiKey() == null || ai.apiKey().isBlank()) {
            throw new IllegalStateException("AI_PROVIDER=openrouter needs OPENAI_API_KEY (or OPENROUTER_API_KEY).");
        }
        log.info("AI provider: openrouter, model {}", ai.model());
        return new OpenRouterChatModel(ai);
    }
}
