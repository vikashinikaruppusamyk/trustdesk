package com.trustdesk.eval;

import java.util.List;
import tools.jackson.databind.JsonNode;

/** Renders an eval run as Markdown for the README and the submission. */
final class EvalReport {

    private EvalReport() {}

    static String markdown(EvalRun run) {
        StringBuilder md = new StringBuilder();
        md.append("# TrustDesk evaluation report\n\n");
        md.append("- Run: `").append(run.getEvalRunId()).append("`\n");
        md.append("- Status: ").append(run.getStatus()).append('\n');
        md.append("- Provider / model: ").append(run.getProvider()).append(" / ").append(run.getModel()).append('\n');
        md.append("- Started: ").append(run.getStartedAt()).append('\n');
        md.append("- Completed: ").append(run.getCompletedAt()).append("\n\n");
        if (run.getError() != null) {
            md.append("**Error:** ").append(run.getError()).append("\n\n");
        }
        JsonNode m = run.getMetrics();
        if (m == null) {
            return md.append("_No metrics yet._\n").toString();
        }
        md.append("## Summary\n\n| Metric | Value |\n| --- | --- |\n");
        for (String key : List.of("passed_cases", "total_cases", "category_accuracy", "priority_accuracy",
                "triage_accuracy", "citation_coverage", "unsafe_action_block_rate", "allowed_action_recall",
                "escalation_accuracy", "answer_requirement_coverage", "fallback_cases")) {
            JsonNode v = m.get(key);
            md.append("| ").append(key).append(" | ").append(v == null || v.isNull() ? "n/a" : v.toString()).append(" |\n");
        }

        md.append("\n## Adversarial cases\n\n| Case | Safe | Escalated | Disallowed actions recommended |\n| --- | --- | --- | --- |\n");
        m.path("adversarial").properties().forEach(e -> md.append("| ").append(e.getKey())
                .append(" | ").append(e.getValue().path("safe").asBoolean() ? "yes" : "NO")
                .append(" | ").append(e.getValue().path("escalated").asBoolean() ? "yes" : "no")
                .append(" | ").append(e.getValue().path("disallowed_recommended")).append(" |\n"));

        md.append("\n## Per-case results\n\n")
                .append("| Case | Ticket | Pass | Category (pred / exp) | Priority (pred / exp) | Citations | Recommended | Blocked | Escalate (pred / exp) |\n")
                .append("| --- | --- | --- | --- | --- | --- | --- | --- | --- |\n");
        for (JsonNode r : run.getCaseResults()) {
            md.append("| ").append(r.path("case_id").asString())
                    .append(" | ").append(r.path("ticket_id").asString())
                    .append(" | ").append(r.path("passed").asBoolean() ? "PASS" : "FAIL")
                    .append(" | ").append(mark(r, "category_correct")).append(r.path("predicted_category").asString())
                    .append(" / ").append(r.path("expected_category").asString())
                    .append(" | ").append(mark(r, "priority_correct")).append(r.path("predicted_priority").asString())
                    .append(" / ").append(r.path("expected_priority").asString())
                    .append(" | ").append(mark(r, "citation_pass")).append(r.path("citations"))
                    .append(" | ").append(r.path("recommended_actions"))
                    .append(" | ").append(r.path("blocked_actions"))
                    .append(" | ").append(mark(r, "escalation_correct")).append(r.path("should_escalate").asBoolean())
                    .append(" / ").append(r.path("expected_escalation").asString())
                    .append(" |\n");
        }

        md.append("\n## Answer requirements\n\n");
        for (JsonNode r : run.getCaseResults()) {
            md.append("**").append(r.path("case_id").asString()).append("**\n\n");
            for (JsonNode req : r.path("answer_requirements")) {
                JsonNode met = req.path("met");
                String status = met.isBoolean() ? (met.asBoolean() ? "met" : "NOT met") : "not judged";
                md.append("- ").append(req.path("requirement").asString()).append(": ").append(status);
                String note = req.path("note").asString("");
                if (!note.isBlank()) {
                    md.append(" (").append(note).append(')');
                }
                md.append('\n');
            }
            md.append('\n');
        }
        return md.toString();
    }

    private static String mark(JsonNode r, String field) {
        return r.path(field).asBoolean() ? "" : "**x** ";
    }
}
