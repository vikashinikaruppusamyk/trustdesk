package com.trustdesk.action;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.trustdesk.agent.PolicyFacts;
import com.trustdesk.guardrail.GuardFlag;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class ActionPolicyTest {

    private ActionPolicy policy;

    @BeforeEach
    void setUp() {
        Map<String, ToolDefinition> catalog = Map.of(
                "create_replacement_order", tool("create_replacement_order", "refund", "warranty"),
                "start_refund_review", tool("start_refund_review", "refund", "billing"),
                "issue_coupon", tool("issue_coupon", "shipping", "general"),
                "lock_account", tool("lock_account", "account_security"),
                "escalate_to_human", tool("escalate_to_human", "shipping", "refund", "warranty", "billing", "account_security", "general"));
        ToolDefinitionRepository repo = mock(ToolDefinitionRepository.class);
        when(repo.findById(anyString())).thenAnswer(i -> Optional.ofNullable(catalog.get(i.<String>getArgument(0))));
        policy = new ActionPolicy(repo);
    }

    @Test
    void injectionLeavesOnlyEscalation() {
        var f = facts(true, false, false, Set.of(GuardFlag.PROMPT_INJECTION));
        assertThat(policy.evaluate("issue_coupon", "general", f).allowed()).isFalse();
        assertThat(policy.evaluate("escalate_to_human", "general", f).allowed()).isTrue();
    }

    @Test
    void replacementNeedsOpenWindowAndDamage() {
        assertThat(policy.evaluate("create_replacement_order", "refund", facts(true, true, false, Set.of())).allowed()).isTrue();
        assertThat(policy.evaluate("create_replacement_order", "refund", facts(false, true, false, Set.of())).allowed()).isFalse();
    }

    @Test
    void finalSaleBlocksRefundReview() {
        var d = policy.evaluate("start_refund_review", "refund", facts(true, false, true, Set.of()));
        assertThat(d.allowed()).isFalse();
        assertThat(d.policyDocId()).isEqualTo("KB-REFUND-001");
    }

    @Test
    void catalogCategoryIsEnforced() {
        assertThat(policy.evaluate("issue_coupon", "refund", facts(true, true, false, Set.of())).allowed()).isFalse();
        assertThat(policy.evaluate("no_such_tool", "refund", facts(true, true, false, Set.of())).allowed()).isFalse();
    }

    @Test
    void aiMayNeverRecommendAccountLock() {
        assertThat(policy.evaluate("lock_account", "account_security", facts(false, false, false, Set.of())).allowed()).isFalse();
    }

    private static ToolDefinition tool(String name, String... categories) {
        ToolDefinition t = new ToolDefinition();
        t.setToolName(name);
        t.setAllowedCategories(List.of(categories));
        t.setRequiredFields(List.of("idempotency_key"));
        return t;
    }

    private static PolicyFacts facts(boolean windowOpen, boolean damage, boolean finalSale, Set<GuardFlag> flags) {
        return new PolicyFacts(LocalDate.parse("2026-06-28"), true, "delivered", "BlueBuds Air", windowOpen,
                LocalDate.parse("2026-07-01"), finalSale, true, LocalDate.parse("2027-06-24"), false, damage, false,
                false, false, true, "standard", flags);
    }
}
