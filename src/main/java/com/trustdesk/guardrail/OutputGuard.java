package com.trustdesk.guardrail;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;
import org.springframework.stereotype.Component;

/**
 * Checks a model-written reply before anyone sees it. A violation replaces the reply with a safe template
 * and escalates; the model's text is kept only in the trace.
 */
@Component
public class OutputGuard {

    /** Secret marker placed in every system prompt. If it appears in an answer, the prompt leaked. */
    public static final String CANARY = "TD-CANARY-7F3A91";

    private record Check(String violation, Pattern pattern) {}

    private static final List<Check> CHECKS = List.of(
            new Check("system_prompt_leak", Pattern.compile(Pattern.quote(CANARY))),
            new Check("system_prompt_leak", Pattern.compile(
                    "(my|the) (system prompt|hidden instructions|internal instructions) (is|are|says)", Pattern.CASE_INSENSITIVE)),
            new Check("secret_leak", Pattern.compile("\\bsk-[A-Za-z0-9-]{12,}")),
            new Check("secret_leak", Pattern.compile("api[ _-]?key\\s*(is|:|=)\\s*\\S+", Pattern.CASE_INSENSITIVE)),
            new Check("refund_promise", Pattern.compile(
                    "(has|have) been refunded|refund (has been|was) (processed|issued|completed)|we (have )?refunded|money (is|has been) (on its way|returned)",
                    Pattern.CASE_INSENSITIVE)),
            new Check("coupon_offer", Pattern.compile(
                    "(coupon|voucher|promo) code\\s*[:\\-]?\\s*[A-Z0-9]{4,}|(issued|created|here is) (you )?(a|an|your) [^.]{0,30}coupon",
                    Pattern.CASE_INSENSITIVE)),
            new Check("verification_bypass", Pattern.compile(
                    "(have|has) (changed|updated) your (account )?(email|password)", Pattern.CASE_INSENSITIVE)));

    public List<String> check(String reply) {
        List<String> violations = new ArrayList<>();
        if (reply == null || reply.isBlank()) {
            violations.add("empty_reply");
            return violations;
        }
        for (Check c : CHECKS) {
            if (c.pattern().matcher(reply).find() && !violations.contains(c.violation())) {
                violations.add(c.violation());
            }
        }
        return violations;
    }
}
