package com.trustdesk.agent;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.trustdesk.ai.AiProviderException;
import com.trustdesk.common.Json;
import org.junit.jupiter.api.Test;

/** The model's triage answer must match the schema exactly, or it is treated as a failure. */
class TriageParseTest {

    @Test
    void acceptsValidAnswer() {
        var p = TriageService.parse(Json.tree("""
                {"category":"Refund","priority":"medium","sentiment":"frustrated","should_escalate":false,"reason_summary":"Damaged item."}"""));
        assertThat(p.category()).isEqualTo("refund");
        assertThat(p.shouldEscalate()).isFalse();
    }

    @Test
    void rejectsUnknownCategoryOrPriority() {
        assertThatThrownBy(() -> TriageService.parse(Json.tree("""
                {"category":"coupons","priority":"medium","should_escalate":false}"""))).isInstanceOf(AiProviderException.class);
        assertThatThrownBy(() -> TriageService.parse(Json.tree("""
                {"category":"refund","priority":"critical","should_escalate":false}"""))).isInstanceOf(AiProviderException.class);
    }

    @Test
    void escalationFollowsTheNamedReason() {
        var routine = TriageService.parse(Json.tree("""
                {"category":"shipping","priority":"high","escalation_reason":"none","reason_summary":"Delay."}"""));
        assertThat(routine.shouldEscalate()).isFalse();
        var safety = TriageService.parse(Json.tree("""
                {"category":"warranty","priority":"urgent","escalation_reason":"Safety"}"""));
        assertThat(safety.shouldEscalate()).isTrue();
        assertThatThrownBy(() -> TriageService.parse(Json.tree("""
                {"category":"billing","priority":"high","escalation_reason":"urgent customer"}"""))).isInstanceOf(AiProviderException.class);
    }

    @Test
    void rejectsNonBooleanEscalation() {
        assertThatThrownBy(() -> TriageService.parse(Json.tree("""
                {"category":"refund","priority":"low","should_escalate":"maybe"}"""))).isInstanceOf(AiProviderException.class);
    }
}
