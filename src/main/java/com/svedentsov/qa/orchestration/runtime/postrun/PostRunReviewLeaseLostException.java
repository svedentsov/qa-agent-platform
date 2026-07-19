package com.svedentsov.qa.orchestration.runtime.postrun;

/** Raised when a stale worker tries to mutate a newer or already expired claim. */
class PostRunReviewLeaseLostException extends IllegalStateException {

    public PostRunReviewLeaseLostException(String message) {
        super(message);
    }
}
