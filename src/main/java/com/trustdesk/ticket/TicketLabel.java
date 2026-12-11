package com.trustdesk.ticket;

import com.trustdesk.common.JsonConverters.StringListConverter;
import jakarta.persistence.Convert;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import java.util.List;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/**
 * Expected labels shipped with the seed tickets. Evaluation-only: nothing on the AI path reads this table,
 * so the model can never see the answers it is graded on.
 */
@Entity
@Getter
@Setter
@NoArgsConstructor
public class TicketLabel {

    @Id
    private String ticketId;
    private String expectedCategory;
    private String expectedPriority;
    private String expectedSentiment;
    private Boolean expectedEscalation;

    @Convert(converter = StringListConverter.class)
    private List<String> expectedActions;
}
