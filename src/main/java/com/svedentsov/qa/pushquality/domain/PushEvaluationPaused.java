package com.svedentsov.qa.pushquality.domain;

/** Internal cooperative signal emitted only after a durable row checkpoint. */
public final class PushEvaluationPaused extends RuntimeException {

    public PushEvaluationPaused() {
        super("Push Quality evaluation pause requested");
    }
}
