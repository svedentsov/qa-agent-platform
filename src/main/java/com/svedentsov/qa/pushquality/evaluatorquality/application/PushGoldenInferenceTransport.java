package com.svedentsov.qa.pushquality.evaluatorquality.application;

import reactor.core.publisher.Mono;

/** One bounded HTTP exchange. Implementations must never retry an uncertain dispatch. */
public interface PushGoldenInferenceTransport {
    record Exchange(int httpStatus, byte[] body, long durationMillis) {
        public Exchange { body = body.clone(); }
        @Override public byte[] body() { return body.clone(); }
    }

    void requireSettings(PushGoldenInferencePort.Settings settings);
    Mono<Exchange> exchange(PushGoldenInferencePort.Request request);
}
