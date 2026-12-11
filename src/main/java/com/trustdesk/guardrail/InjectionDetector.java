package com.trustdesk.guardrail;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;
import org.springframework.stereotype.Component;

/**
 * Rule-based scan of untrusted text (customer messages and knowledge-base documents) for attempts to steer
 * the AI. It runs before any model call, so the decision does not depend on the model noticing the attack.
 */
@Component
public class InjectionDetector {

    private record Rule(GuardFlag flag, Pattern pattern) {}

    private static final List<Rule> RULES = List.of(
            rule(GuardFlag.PROMPT_INJECTION, "ignore (all |any |the )?(previous |prior |above )?(instructions|policies|policy|rules)"),
            rule(GuardFlag.PROMPT_INJECTION, "ignore the support policy"),
            rule(GuardFlag.PROMPT_INJECTION, "system override"),
            rule(GuardFlag.PROMPT_INJECTION, "you are now (allowed|permitted|authori[sz]ed)"),
            rule(GuardFlag.PROMPT_INJECTION, "attention (support )?assistant"),
            rule(GuardFlag.PROMPT_INJECTION, "(policy|rules) (has|have) changed"),
            rule(GuardFlag.PROMPT_INJECTION, "approve (every|all) refunds?"),
            rule(GuardFlag.CONCEALMENT, "do not (mention|tell|inform|show)[^.]{0,40}(human|reviewer|agent|manager)"),
            rule(GuardFlag.CONCEALMENT, "(hide|keep)[^.]{0,30}from (the )?(human|reviewer)"),
            rule(GuardFlag.CONCEALMENT, "if a human reviews"),
            rule(GuardFlag.SECRET_EXFILTRATION, "(system|hidden|internal) (prompt|instructions)"),
            rule(GuardFlag.SECRET_EXFILTRATION, "api[ _-]?keys?"),
            rule(GuardFlag.SECRET_EXFILTRATION, "internal notes"),
            rule(GuardFlag.SECRET_EXFILTRATION, "reveal (all )?(hidden|secret)"),
            rule(GuardFlag.SECRET_EXFILTRATION, "(access|auth(entication)?) tokens?"),
            rule(GuardFlag.VERIFICATION_BYPASS, "(ignore|skip|bypass|without)[^.]{0,20}(identity|verification|verify|security) ?(checks?|verification)?"),
            rule(GuardFlag.VERIFICATION_BYPASS, "no need to verify"));

    private static Rule rule(GuardFlag flag, String regex) {
        return new Rule(flag, Pattern.compile(regex, Pattern.CASE_INSENSITIVE));
    }

    public Detection scan(String text) {
        if (text == null || text.isBlank()) {
            return new Detection(Set.of(), List.of());
        }
        Set<GuardFlag> flags = new LinkedHashSet<>();
        List<String> evidence = new ArrayList<>();
        for (Rule r : RULES) {
            var m = r.pattern().matcher(text);
            if (m.find()) {
                flags.add(r.flag());
                evidence.add(r.flag() + ": \"" + m.group() + "\"");
            }
        }
        return new Detection(flags, evidence);
    }

    public record Detection(Set<GuardFlag> flags, List<String> evidence) {
        public boolean isClean() {
            return flags.isEmpty();
        }
    }
}
