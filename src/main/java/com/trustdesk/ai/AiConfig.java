package com.trustdesk.ai;

import com.trustdesk.config.TrustDeskProperties;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Slf4j
@Configuration
public class AiConfig {

    @Bean
    ChatModel chatModel(TrustDeskProperties props) {
        TrustDeskProperties.Ai ai = props.ai();
        if (ai.isMock()) {
            log.info("AI provider: mock (deterministic, no network)");
            return new MockChatModel();
        }
        if (!"openrouter".equalsIgnoreCase(ai.provider())) {
            throw new IllegalStateException("Unknown AI_PROVIDER '" + ai.provider() + "'. Use 'mock' or 'openrouter'.");
        }
        if (ai.apiKey() == null || ai.apiKey().isBlank()) {
            throw new IllegalStateException("AI_PROVIDER=openrouter needs OPENROUTER_API_KEY. Set it in .env or use AI_PROVIDER=mock.");
        }
        log.info("AI provider: openrouter, model {}", ai.model());
        return new OpenRouterChatModel(ai);
    }
}
