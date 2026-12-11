package com.trustdesk.agent;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import java.security.Principal;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api")
@RequiredArgsConstructor
public class AgentController {

    private final TriageService triage;
    private final DraftService drafts;

    public record ReviewBody(@NotNull Boolean approve, String note) {}

    @PostMapping("/tickets/{ticketId}/triage")
    public TriageService.TriageResult triage(@PathVariable String ticketId) {
        return triage.triage(ticketId, null);
    }

    @PostMapping("/tickets/{ticketId}/drafts")
    @ResponseStatus(HttpStatus.CREATED)
    public DraftService.DraftView draft(@PathVariable String ticketId) {
        return drafts.generate(ticketId, null);
    }

    @GetMapping("/tickets/{ticketId}/drafts")
    public List<DraftReply> drafts(@PathVariable String ticketId) {
        return drafts.forTicket(ticketId);
    }

    @PostMapping("/drafts/{draftId}/review")
    public DraftReply review(@PathVariable String draftId, @Valid @RequestBody ReviewBody body, Principal user) {
        return drafts.review(draftId, user.getName(), body.approve(), body.note());
    }
}
