package com.trustdesk.ai;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.trustdesk.MutableClock;
import java.math.BigDecimal;
import java.time.ZoneId;
import java.util.Map;
import org.junit.jupiter.api.Test;

class BudgetedChatModelTest {

    private static final ZoneId IST = ZoneId.of("Asia/Kolkata");
    private static final ChatRequest REQUEST = new ChatRequest(ChatRequest.Task.TRIAGE, "s", "u", Map.of());

    private final MutableClock clock = new MutableClock("2026-07-01T10:00:00Z");

    private static ChatModel costing(String usd) {
        return new ChatModel() {
            @Override
            public ChatResult complete(ChatRequest request) {
                return new ChatResult("{}", "test", "test", 1, 10, 5, new BigDecimal(usd));
            }

            @Override
            public String providerName() {
                return "test";
            }

            @Override
            public String modelName() {
                return "test";
            }
        };
    }

    @Test
    void stopsCallsOnceTheDailySpendIsReachedAndResetsNextDay() {
        var model = new BudgetedChatModel(costing("0.30"), new BigDecimal("0.50"), 0, IST, clock);
        model.complete(REQUEST);
        model.complete(REQUEST);
        assertThatThrownBy(() -> model.complete(REQUEST)).isInstanceOf(AiProviderException.class)
                .hasMessageContaining("budget");

        clock.set("2026-07-01T18:31:00Z"); // 00:01 on 2 July in India
        assertThat(model.complete(REQUEST).content()).isEqualTo("{}");
        assertThat(model.spentToday()).isEqualByComparingTo("0.30");
    }

    @Test
    void stopsCallsAtTheDailyCallLimit() {
        var model = new BudgetedChatModel(costing("0"), BigDecimal.ZERO, 2, IST, clock);
        model.complete(REQUEST);
        model.complete(REQUEST);
        assertThatThrownBy(() -> model.complete(REQUEST)).hasMessageContaining("call limit");
    }
}
