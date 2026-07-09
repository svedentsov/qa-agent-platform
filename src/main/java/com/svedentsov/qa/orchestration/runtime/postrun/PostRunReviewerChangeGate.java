package com.svedentsov.qa.orchestration.runtime.postrun;

/**
 * Описывает вложенный компонент Post Run Reviewer Change Gate, используемый в контуре post-run анализа agent runtime.
 */
public class PostRunReviewerChangeGate {

    public void requirePassedEvaluation(String reviewerVersion, String model, PostRunEvaluationReport report) {
        if (report == null) {
            throw new IllegalStateException("post_run_reviewer_change_requires_eval_report");
        }
        if (!report.passed()) {
            throw new IllegalStateException("post_run_reviewer_change_eval_failed");
        }
        if (reviewerVersion != null && !reviewerVersion.isBlank() && !reviewerVersion.equals(report.reviewerVersion())) {
            throw new IllegalStateException("post_run_reviewer_change_eval_version_mismatch");
        }
        if (model != null && !model.isBlank() && report.model() != null && !model.equals(report.model())) {
            throw new IllegalStateException("post_run_reviewer_change_eval_model_mismatch");
        }
    }
}
