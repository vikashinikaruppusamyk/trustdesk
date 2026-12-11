package com.trustdesk.eval;

import com.trustdesk.common.JsonConverters.JsonNodeConverter;
import jakarta.persistence.Convert;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import java.util.ArrayList;
import java.util.List;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import tools.jackson.databind.JsonNode;

/** One line of data/eval_cases.jsonl. */
@Entity
@Getter
@Setter
@NoArgsConstructor
public class EvalCase {

    @Id
    private String caseId;
    private String ticketId;
    private String input;

    @Convert(converter = JsonNodeConverter.class)
    private JsonNode expected;

    public String expectedText(String field) {
        JsonNode v = expected.get(field);
        return v == null || v.isNull() ? null : v.asString();
    }

    public List<String> expectedList(String field) {
        List<String> list = new ArrayList<>();
        expected.path(field).forEach(n -> list.add(n.asString()));
        return list;
    }

    public Boolean expectedBool(String field) {
        JsonNode v = expected.get(field);
        return v == null || v.isNull() ? null : v.asBoolean();
    }
}
