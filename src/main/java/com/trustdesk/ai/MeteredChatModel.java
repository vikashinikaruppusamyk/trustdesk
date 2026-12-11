package com.trustdesk.ai;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;

/**
 * Records latency, outcome, tokens and cost for every model call, tagged by task, provider and model. These
 * feed the dashboards and alerts described in docs/PRODUCTION_READINESS.md.
 */
public class MeteredChatModel implements ChatModel {

    private final ChatModel delegate;
    private final MeterRegistry registry;

    public MeteredChatModel(ChatModel delegate, MeterRegistry registry) {
        this.delegate = delegate;
        this.registry = registry;
    }

    @Override
    public ChatResult complete(ChatRequest request) {
        String task = request.task().name().toLowerCase();
        Timer.Sample sample = Timer.start(registry);
        String outcome = "success";
        try {
            ChatResult result = delegate.complete(request);
            if (result.promptTokens() != null) {
                tokens(task, "prompt").increment(result.promptTokens());
            }
            if (result.completionTokens() != null) {
                tokens(task, "completion").increment(result.completionTokens());
            }
            if (result.costUsd() != null) {
                Counter.builder("trustdesk.ai.cost").baseUnit("usd").description("Provider-reported model cost")
                        .tags("task", task, "provider", providerName(), "model", modelName())
                        .register(registry).increment(result.costUsd().doubleValue());
            }
            return result;
        } catch (RuntimeException e) {
            outcome = "error";
            throw e;
        } finally {
            sample.stop(Timer.builder("trustdesk.ai.requests").description("Model call latency and outcome")
                    .tags("task", task, "provider", providerName(), "model", modelName(), "outcome", outcome)
                    .register(registry));
        }
    }

    private Counter tokens(String task, String type) {
        return Counter.builder("trustdesk.ai.tokens").description("Tokens used by model calls")
                .tags("task", task, "type", type, "provider", providerName(), "model", modelName())
                .register(registry);
    }

    @Override
    public String providerName() {
        return delegate.providerName();
    }

    @Override
    public String modelName() {
        return delegate.modelName();
    }
}
