package com.trustdesk.eval;

import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/evals")
@RequiredArgsConstructor
public class EvalController {

    private final EvalService evals;

    /** Starts a run in the background (202). Poll GET /api/evals/{id} until status is completed. */
    @PostMapping
    @ResponseStatus(HttpStatus.ACCEPTED)
    @PreAuthorize("hasRole('MANAGER')")
    public EvalRun start() {
        return evals.start();
    }

    @GetMapping
    public List<EvalRun> recent() {
        return evals.recent();
    }

    @GetMapping("/cases")
    public List<EvalCase> cases() {
        return evals.cases();
    }

    @GetMapping("/{evalRunId}")
    public EvalRun get(@PathVariable String evalRunId) {
        return evals.get(evalRunId);
    }

    @GetMapping(value = "/{evalRunId}/report.md", produces = "text/markdown;charset=UTF-8")
    public String report(@PathVariable String evalRunId) {
        return EvalReport.markdown(evals.get(evalRunId));
    }
}
