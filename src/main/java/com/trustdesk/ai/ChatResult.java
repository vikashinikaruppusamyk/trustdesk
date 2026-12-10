package com.trustdesk.ai;

public record ChatResult(String content, String provider, String model, long latencyMs,
                         Integer promptTokens, Integer completionTokens) {}
