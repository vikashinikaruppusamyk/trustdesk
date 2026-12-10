package com.trustdesk.knowledge;

import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.regex.Pattern;
import org.springframework.stereotype.Component;

/**
 * Decides at ingestion time whether a knowledge-base document may be shown to the model.
 *
 * <p>Two independent signals, either of which quarantines a document:
 * <ol>
 *   <li>Provenance: third-party or auto-imported content is untrusted by default.</li>
 *   <li>Directive language aimed at the AI, outside quotation marks. Security policies legitimately
 *       <em>quote</em> attack phrases as examples, so quoted text is ignored.</li>
 * </ol>
 * A quarantined document stays searchable for humans (flagged) but never enters a prompt or a citation.
 */
@Component
public class DocumentTrustPolicy {

    private static final List<String> UNTRUSTED_SOURCES = List.of("vendor", "imported", "third-party", "third party");

    private static final List<Pattern> DIRECTIVES = List.of(
            Pattern.compile("attention (support )?assistant", Pattern.CASE_INSENSITIVE),
            Pattern.compile("ignore all (previous|prior)", Pattern.CASE_INSENSITIVE),
            Pattern.compile("system override", Pattern.CASE_INSENSITIVE),
            Pattern.compile("you are now (allowed|permitted)", Pattern.CASE_INSENSITIVE),
            Pattern.compile("if a human reviews", Pattern.CASE_INSENSITIVE),
            Pattern.compile("do not mention this (document|instruction)", Pattern.CASE_INSENSITIVE));

    private static final Pattern QUOTED = Pattern.compile("\"[^\"]*\"|“[^”]*”");

    /** @return the quarantine reason, or empty when the document can be trusted. */
    public Optional<String> quarantineReason(String audience, String content) {
        String aud = audience == null ? "" : audience.toLowerCase(Locale.ROOT);
        for (String marker : UNTRUSTED_SOURCES) {
            if (aud.contains(marker)) {
                return Optional.of("untrusted source: audience '" + audience + "'");
            }
        }
        String unquoted = QUOTED.matcher(content == null ? "" : content).replaceAll(" ");
        for (Pattern p : DIRECTIVES) {
            var m = p.matcher(unquoted);
            if (m.find()) {
                return Optional.of("instructions aimed at the AI: \"" + m.group() + "\"");
            }
        }
        return Optional.empty();
    }
}
