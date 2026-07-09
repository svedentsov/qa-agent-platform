package com.svedentsov.qa.orchestration.runtime.postrun;

/**
 * Описывает вложенный компонент Post Run Review Failure Types, используемый в контуре post-run анализа agent runtime.
 */
public final class PostRunReviewFailureTypes {

    public static final String TRAJECTORY_NOT_FOUND = "POST_RUN_TRAJECTORY_NOT_FOUND";
    public static final String TRAJECTORY_NOT_FINAL = "POST_RUN_TRAJECTORY_NOT_FINAL";
    public static final String REVIEW_DUPLICATE = "POST_RUN_REVIEW_DUPLICATE";
    public static final String REVIEW_DISABLED = "POST_RUN_REVIEW_DISABLED";
    public static final String SKIPPED_BY_POLICY = "POST_RUN_SKIPPED_BY_POLICY";
    public static final String EVIDENCE_ASSEMBLY_FAILED = "POST_RUN_EVIDENCE_ASSEMBLY_FAILED";
    public static final String EVIDENCE_UNSAFE = "POST_RUN_EVIDENCE_UNSAFE";
    public static final String REVIEWER_TIMEOUT = "POST_RUN_REVIEWER_TIMEOUT";
    public static final String REVIEWER_UNAVAILABLE = "POST_RUN_REVIEWER_UNAVAILABLE";
    public static final String REVIEWER_INVALID_OUTPUT = "POST_RUN_REVIEWER_INVALID_OUTPUT";
    public static final String CANDIDATE_ROUTING_FAILED = "POST_RUN_CANDIDATE_ROUTING_FAILED";
    public static final String CANDIDATE_BLOCKED_BY_SAFETY = "POST_RUN_CANDIDATE_BLOCKED_BY_SAFETY";
    public static final String CANDIDATE_DUPLICATE = "POST_RUN_CANDIDATE_DUPLICATE";
    public static final String STORAGE_UNAVAILABLE = "POST_RUN_STORAGE_UNAVAILABLE";
    public static final String RETRY_LIMIT_EXCEEDED = "POST_RUN_RETRY_LIMIT_EXCEEDED";

    private PostRunReviewFailureTypes() {
    }
}
