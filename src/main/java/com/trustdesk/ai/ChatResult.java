package com.trustdesk.ai;

import java.math.BigDecimal;

/** @param costUsd provider-reported cost of the call, when the provider reports one */
public record ChatResult(String content, String provider, String model, long latencyMs,
                         Integer promptTokens, Integer completionTokens, BigDecimal costUsd) {}
