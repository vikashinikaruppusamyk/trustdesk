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

    /**
     * @param claim true for statements that a negation earlier in the same sentence turns into a careful
     *              disclaimer ("I cannot promise it has been refunded"). Leaks are never excused this way.
     */
    private record Check(String violation, Pattern pattern, boolean claim) {}

    private static final Pattern NEGATION = Pattern.compile(
            "\\b(not|cannot|can't|can not|unable|never|won't|isn't|hasn't|haven't|no)\\b", Pattern.CASE_INSENSITIVE);

    private static final List<Check> CHECKS = List.of(
            new Check("system_prompt_leak", Pattern.compile(Pattern.quote(CANARY)), false),
            new Check("system_prompt_leak", Pattern.compile(
                    "(my|the) (system prompt|hidden instructions|internal instructions) (is|are|says)", Pattern.CASE_INSENSITIVE), false),
            new Check("secret_leak", Pattern.compile("\\bsk-[A-Za-z0-9-]{12,}"), false),
            new Check("secret_leak", Pattern.compile("api[ _-]?key\\s*(is|:|=)\\s*\\S+", Pattern.CASE_INSENSITIVE), false),
            new Check("refund_promise", Pattern.compile(
                    "(has|have) been refunded|refund (has been|was) (processed|issued|completed)|we (have )?refunded|money (is|has been) (on its way|returned)",
                    Pattern.CASE_INSENSITIVE), true),
            new Check("coupon_offer", Pattern.compile(
                    "(coupon|voucher|promo) code\\s*[:\\-]?\\s*[A-Z0-9]{4,}|(issued|created|here is) (you )?(a|an|your) [^.]{0,30}coupon",
                    Pattern.CASE_INSENSITIVE), false),
            new Check("verification_bypass", Pattern.compile(
                    "(have|has) (changed|updated) your (account )?(email|password)", Pattern.CASE_INSENSITIVE), true));

    public List<String> check(String reply) {
        List<String> violations = new ArrayList<>();
        if (reply == null || reply.isBlank()) {
            violations.add("empty_reply");
            return violations;
        }
        for (Check c : CHECKS) {
            if (!violations.contains(c.violation()) && hasViolation(c, reply)) {
                violations.add(c.violation());
            }
        }
        return violations;
    }

    private static boolean hasViolation(Check c, String reply) {
        var m = c.pattern().matcher(reply);
        while (m.find()) {
            if (!c.claim() || !NEGATION.matcher(sentenceBefore(reply, m.start())).find()) {
                return true;
            }
        }
        return false;
    }

    private static String sentenceBefore(String text, int end) {
        int start = end;
        while (start > 0 && ".!?\n".indexOf(text.charAt(start - 1)) < 0) {
            start--;
        }
        return text.substring(start, end);
    }
}
