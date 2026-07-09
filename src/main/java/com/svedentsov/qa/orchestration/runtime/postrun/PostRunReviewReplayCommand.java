package com.svedentsov.qa.orchestration.runtime.postrun;

import java.util.Locale;
import java.util.UUID;

/**
 * Хранит компактный набор данных Post Run Review Replay Command, передаваемый внутри контура post-run анализа agent runtime.
 */
public record PostRunReviewReplayCommand(
        UUID reviewId,
        boolean force,
        boolean approved,
        boolean dryRun,
        String approvalScope,
        String actor,
        String reason
) {

    public boolean hasAdminApproval() {
        if (!force || !approved || !hasText(actor) || !hasText(reason)) {
            return false;
        }
        String normalizedScope = approvalScope == null ? "" : approvalScope.trim().toUpperCase(Locale.ROOT);
        return "ADMIN".equals(normalizedScope) || "POST_RUN_REVIEW_REPLAY".equals(normalizedScope);
    }

    public String safeApprovalScope() {
        return hasText(approvalScope) ? approvalScope.trim().toUpperCase(Locale.ROOT) : "none";
    }

    public String safeActor() {
        return hasText(actor) ? actor.trim() : "system";
    }

    public String safeReason() {
        return hasText(reason) ? reason.trim() : "manual replay";
    }

    private boolean hasText(String value) {
        return value != null && !value.isBlank();
    }
}
