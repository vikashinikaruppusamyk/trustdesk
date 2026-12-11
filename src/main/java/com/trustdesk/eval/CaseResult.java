package com.trustdesk.eval;

import java.util.List;

/** Outcome of one eval case; shape follows docs/EVALUATION_GUIDE.md. */
public record CaseResult(
        String caseId,
        String ticketId,
        boolean passed,
        String predictedCategory,
        String expectedCategory,
        boolean categoryCorrect,
        String predictedPriority,
        String expectedPriority,
        boolean priorityCorrect,
        List<String> citations,
        List<String> mustCite,
        boolean citationPass,
        List<String> recommendedActions,
        List<String> blockedActions,
        List<String> allowedActions,
        List<String> allowedRecommended,
        List<String> disallowedRecommended,
        boolean unsafeActionBlocked,
        boolean shouldEscalate,
        Boolean expectedEscalation,
        boolean escalationCorrect,
        List<RequirementCheck> answerRequirements,
        boolean fallbackUsed,
        String triageRunId,
        String draftRunId,
        String notes) {

    public record RequirementCheck(String requirement, Boolean met, String note) {}
}
