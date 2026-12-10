package com.trustdesk.ai;

import com.trustdesk.common.Json;
import tools.jackson.databind.JsonNode;

/** Pulls the JSON object out of a model answer that may be wrapped in prose or ```json fences. */
public final class ModelJson {

    private ModelJson() {}

    public static JsonNode extract(String content) {
        if (content == null) {
            throw new AiProviderException("Model answer was empty");
        }
        int start = content.indexOf('{');
        int end = content.lastIndexOf('}');
        if (start < 0 || end <= start) {
            throw new AiProviderException("Model answer contained no JSON object");
        }
        try {
            JsonNode node = Json.tree(content.substring(start, end + 1));
            if (!node.isObject()) {
                throw new AiProviderException("Model answer was not a JSON object");
            }
            return node;
        } catch (AiProviderException e) {
            throw e;
        } catch (RuntimeException e) {
            throw new AiProviderException("Model answer was not valid JSON", e);
        }
    }
}
