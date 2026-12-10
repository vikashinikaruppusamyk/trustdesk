package com.trustdesk.ai;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import lombok.extern.slf4j.Slf4j;

/**
 * Stops model calls once the day's spend or call count reaches its limit. A refused call fails like any
 * provider error, so triage and drafts fall back to the safe templates and escalate: support keeps working,
 * spending stops. Counters reset at midnight in the business time zone.
 *
 * <p>Counters are in memory, so each instance has its own budget and a restart resets it. A multi-instance
 * deployment would keep them in the database or Redis (see docs/PRODUCTION_READINESS.md).
 */
@Slf4j
public class BudgetedChatModel implements ChatModel {

    private final ChatModel delegate;
    private final BigDecimal dailyBudgetUsd;
    private final int dailyCallLimit;
    private final ZoneId zone;
    private final Clock clock;

    private LocalDate day;
    private BigDecimal spent = BigDecimal.ZERO;
    private int calls;

    public BudgetedChatModel(ChatModel delegate, BigDecimal dailyBudgetUsd, int dailyCallLimit, ZoneId zone, Clock clock) {
        this.delegate = delegate;
        this.dailyBudgetUsd = dailyBudgetUsd == null ? BigDecimal.ZERO : dailyBudgetUsd;
        this.dailyCallLimit = dailyCallLimit;
        this.zone = zone;
        this.clock = clock;
    }

    @Override
    public ChatResult complete(ChatRequest request) {
        reserve();
        ChatResult result = delegate.complete(request);
        if (result.costUsd() != null) {
            synchronized (this) {
                spent = spent.add(result.costUsd());
            }
        }
        return result;
    }

    private synchronized void reserve() {
        LocalDate today = LocalDate.now(clock.withZone(zone));
        if (!today.equals(day)) {
            day = today;
            spent = BigDecimal.ZERO;
            calls = 0;
        }
        if (dailyCallLimit > 0 && calls >= dailyCallLimit) {
            log.warn("Daily AI call limit of {} reached; using safe fallbacks until tomorrow", dailyCallLimit);
            throw new AiProviderException("Daily AI call limit reached");
        }
        if (dailyBudgetUsd.signum() > 0 && spent.compareTo(dailyBudgetUsd) >= 0) {
            log.warn("Daily AI budget of {} USD reached; using safe fallbacks until tomorrow", dailyBudgetUsd);
            throw new AiProviderException("Daily AI budget reached");
        }
        calls++;
    }

    public synchronized BigDecimal spentToday() {
        return spent;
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
