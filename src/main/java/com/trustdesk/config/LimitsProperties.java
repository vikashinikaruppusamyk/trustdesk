package com.trustdesk.config;

import java.math.BigDecimal;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Cost and abuse limits.
 *
 * @param aiRequestsPerMinute per-user limit on endpoints that call the model (triage, drafts, evals)
 * @param dailyBudgetUsd      provider-reported spend allowed per business day; 0 disables the check
 * @param dailyCallLimit      model calls allowed per business day; 0 disables the check
 */
@ConfigurationProperties(prefix = "trustdesk.limits")
public record LimitsProperties(int aiRequestsPerMinute, BigDecimal dailyBudgetUsd, int dailyCallLimit) {}
