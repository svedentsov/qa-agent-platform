package com.svedentsov.qa.orchestration.runtime.postrun;

/**
 * Описывает вложенный компонент Post Run Reviewer Output Exception, используемый в контуре post-run анализа agent runtime.
 */
public class PostRunReviewerOutputException extends RuntimeException {

    private final String failureType;

    public PostRunReviewerOutputException(String message) {
        this(message, PostRunReviewFailureTypes.REVIEWER_INVALID_OUTPUT, null);
    }

    public PostRunReviewerOutputException(String message, Throwable cause) {
        this(message, PostRunReviewFailureTypes.REVIEWER_INVALID_OUTPUT, cause);
    }

    public PostRunReviewerOutputException(String message, String failureType, Throwable cause) {
        super(message, cause);
        this.failureType = failureType == null || failureType.isBlank()
                ? PostRunReviewFailureTypes.REVIEWER_INVALID_OUTPUT
                : failureType;
    }

    public String failureType() {
        return failureType;
    }
}
