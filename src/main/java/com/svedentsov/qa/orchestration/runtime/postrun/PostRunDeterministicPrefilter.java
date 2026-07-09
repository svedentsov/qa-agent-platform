package com.svedentsov.qa.orchestration.runtime.postrun;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.Locale;

/**
 * Описывает вложенный компонент Post Run Deterministic Prefilter, используемый в контуре post-run анализа agent runtime.
 */
@Component
@RequiredArgsConstructor
public class PostRunDeterministicPrefilter {

    private final PostRunReviewProperties properties;

    public PostRunPrefilterResult evaluate(PostRunEvidencePackage evidence) {
        if (evidence == null) {
            return PostRunPrefilterResult.skipped("missing_evidence");
        }
        if (skipRuntimeMode(evidence.runtimeModeId())) {
            return PostRunPrefilterResult.skipped("reviewer_runtime_mode_skipped");
        }
        if (!properties.isEnabled()) {
            return PostRunPrefilterResult.skipped("post_run_review_disabled");
        }
        if (evidence.containsError() || evidence.hasSignal(PostRunReviewSignal.FAILED_TRAJECTORY)) {
            return properties.isRunForFailedTrajectories()
                    ? PostRunPrefilterResult.reviewRequired("failed_or_error_trajectory")
                    : PostRunPrefilterResult.skipped("failed_trajectory_review_disabled");
        }
        if (!evidence.signals().isEmpty()) {
            return PostRunPrefilterResult.reviewRequired("signals_present");
        }
        if (!properties.isRunForSuccessfulTrajectories()) {
            return PostRunPrefilterResult.skipped("successful_trajectory_review_disabled");
        }
        if (properties.isRecordNoOp()) {
            return PostRunPrefilterResult.noOp("boring_success_no_signal");
        }
        return PostRunPrefilterResult.skipped("boring_success_no_signal");
    }

    private boolean skipRuntimeMode(String runtimeModeId) {
        if (runtimeModeId == null || runtimeModeId.isBlank()) {
            return false;
        }
        String normalized = runtimeModeId.trim().toUpperCase(Locale.ROOT);
        return properties.getSkipReviewerRuntimeModes().stream()
                .filter(mode -> mode != null && !mode.isBlank())
                .map(mode -> mode.trim().toUpperCase(Locale.ROOT))
                .anyMatch(normalized::equals);
    }
}
