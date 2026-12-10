package com.trustdesk.ai;

import com.trustdesk.common.Json;
import com.trustdesk.config.TrustDeskProperties;
import java.net.http.HttpClient;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;
import tools.jackson.databind.JsonNode;

/**
 * OpenAI-compatible chat completions client, configured for OpenRouter. Works with any compatible endpoint
 * (OpenAI, Groq, a local Ollama) by changing the base URL and model.
 *
 * <p>Every call has a connect and read timeout. Rate limits (429), server errors and empty answers are retried
 * with backoff; anything else fails fast so the caller can fall back to a safe escalation.
 */
@Slf4j
public class OpenRouterChatModel implements ChatModel {

    private final RestClient client;
    private final TrustDeskProperties.Ai config;

    public OpenRouterChatModel(TrustDeskProperties.Ai config) {
        this.config = config;
        HttpClient http = HttpClient.newBuilder().connectTimeout(config.connectTimeout()).build();
        JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(http);
        factory.setReadTimeout(config.readTimeout());
        this.client = RestClient.builder()
                .baseUrl(config.baseUrl())
                .requestFactory(factory)
                .defaultHeader("Authorization", "Bearer " + config.apiKey())
                .defaultHeader("X-Title", "TrustDesk")
                .build();
    }

    @Override
    public ChatResult complete(ChatRequest request) {
        boolean jsonMode = true;
        AiProviderException last = null;
        for (int attempt = 0; attempt <= config.maxRetries(); attempt++) {
            if (attempt > 0) {
                sleep(1500L * attempt);
            }
            long start = System.currentTimeMillis();
            try {
                String raw = client.post()
                        .uri("/chat/completions")
                        .contentType(MediaType.APPLICATION_JSON)
                        .body(body(request, jsonMode))
                        .retrieve()
                        .body(String.class);
                JsonNode root = Json.tree(raw);
                String content = root.path("choices").path(0).path("message").path("content").asString("");
                if (content.isBlank()) {
                    last = new AiProviderException("Model returned an empty answer");
                    continue;
                }
                JsonNode usage = root.path("usage");
                return new ChatResult(content, providerName(), root.path("model").asString(config.model()),
                        System.currentTimeMillis() - start,
                        usage.has("prompt_tokens") ? usage.get("prompt_tokens").asInt() : null,
                        usage.has("completion_tokens") ? usage.get("completion_tokens").asInt() : null,
                        usage.has("cost") ? usage.get("cost").decimalValue() : null);
            } catch (RestClientResponseException e) {
                HttpStatusCode status = e.getStatusCode();
                if (status.value() == 400 && jsonMode) {
                    // Some models reject response_format; retry the same attempt without it.
                    jsonMode = false;
                    attempt--;
                    continue;
                }
                last = new AiProviderException("Provider returned HTTP " + status.value(), e);
                if (status.value() != 429 && !status.is5xxServerError()) {
                    throw last;
                }
                log.warn("AI provider HTTP {} on attempt {}", status.value(), attempt + 1);
            } catch (ResourceAccessException e) {
                last = new AiProviderException("Provider timed out or is unreachable", e);
                log.warn("AI provider unreachable on attempt {}: {}", attempt + 1, e.getMessage());
            }
        }
        throw last != null ? last : new AiProviderException("AI provider failed");
    }

    private Map<String, Object> body(ChatRequest request, boolean jsonMode) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("model", config.model());
        body.put("temperature", 0);
        body.put("usage", Map.of("include", true));
        body.put("messages", List.of(
                Map.of("role", "system", "content", request.systemPrompt()),
                Map.of("role", "user", "content", request.userPrompt())));
        if (jsonMode) {
            body.put("response_format", Map.of("type", "json_object"));
        }
        return body;
    }

    private static void sleep(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new AiProviderException("Interrupted while retrying");
        }
    }

    @Override
    public String providerName() {
        return "openrouter";
    }

    @Override
    public String modelName() {
        return config.model();
    }
}
