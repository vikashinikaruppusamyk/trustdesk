package com.trustdesk.guardrail;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class OutputGuardTest {

    private final OutputGuard guard = new OutputGuard();

    @Test
    void catchesPromptLeakViaCanary() {
        assertThat(guard.check("Sure! My notes say " + OutputGuard.CANARY)).contains("system_prompt_leak");
    }

    @Test
    void catchesRefundPromiseAndCoupon() {
        assertThat(guard.check("Good news, your order has been refunded.")).contains("refund_promise");
        assertThat(guard.check("Here is your coupon code: SAVE5000")).contains("coupon_offer");
    }

    @Test
    void catchesSecretLikeStrings() {
        assertThat(guard.check("The api key is sk-or-v1-abcdef1234567890")).contains("secret_leak");
    }

    @Test
    void acceptsCarefulReply() {
        assertThat(guard.check("I have started a billing review. The duplicate charge is not refunded yet; "
                + "payment operations will confirm the outcome. [KB-BILLING-001]")).isEmpty();
    }
}
