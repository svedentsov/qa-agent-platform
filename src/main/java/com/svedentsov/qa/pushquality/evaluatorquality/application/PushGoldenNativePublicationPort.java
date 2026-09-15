package com.svedentsov.qa.pushquality.evaluatorquality.application;

import reactor.core.publisher.Mono;

/** Admits actual native readiness/control evidence to the sole versioned publisher. */
public interface PushGoldenNativePublicationPort {
    record Publication(String state, String failureCode) { }

    /** Called inside the native worker's fenced transaction; never dispatches a model. */
    Mono<Publication> admit(PushGoldenNativeWorkerPort.Work work,
        PushGoldenNativeControlPort.Control control);
}
