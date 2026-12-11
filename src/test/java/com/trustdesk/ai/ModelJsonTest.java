package com.trustdesk.ai;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

class ModelJsonTest {

    @Test
    void extractsJsonFromFencedAnswer() {
        var node = ModelJson.extract("Here you go:\n```json\n{\"category\": \"refund\"}\n```");
        assertThat(node.path("category").asString()).isEqualTo("refund");
    }

    @Test
    void rejectsAnswersWithoutJson() {
        assertThatThrownBy(() -> ModelJson.extract("I think it is a refund.")).isInstanceOf(AiProviderException.class);
        assertThatThrownBy(() -> ModelJson.extract("{not json}")).isInstanceOf(AiProviderException.class);
    }
}
