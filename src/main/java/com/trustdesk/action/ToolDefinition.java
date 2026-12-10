package com.trustdesk.action;

import com.trustdesk.common.JsonConverters.StringListConverter;
import jakarta.persistence.Convert;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import java.math.BigDecimal;
import java.util.List;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/** One entry of data/tool_actions.json. The catalog is the source of truth for every action rule. */
@Entity
@Getter
@Setter
@NoArgsConstructor
public class ToolDefinition {

    @Id
    private String toolName;
    private String description;
    private String riskLevel;
    private boolean requiresHumanApproval;

    @Convert(converter = StringListConverter.class)
    private List<String> allowedCategories;

    @Convert(converter = StringListConverter.class)
    private List<String> requiredFields;

    private BigDecimal maxAmountInr;

    public boolean allowsCategory(String category) {
        return category != null && allowedCategories.contains(category);
    }
}
