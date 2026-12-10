package com.trustdesk.ai;

import java.util.Map;

/**
 * @param task         what the call is for; real providers ignore it, the mock uses it to pick behaviour
 * @param systemPrompt trusted instructions
 * @param userPrompt   untrusted data wrapped in tags, plus the task
 * @param context      structured copy of the same facts, used only by the mock
 */
public record ChatRequest(Task task, String systemPrompt, String userPrompt, Map<String, Object> context) {

    public enum Task { TRIAGE, DRAFT, JUDGE }
}
