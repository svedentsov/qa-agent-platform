package com.svedentsov.qa.pushquality.application.port.evaluation;

import com.svedentsov.qa.pushquality.application.PushUploadSource;
import reactor.core.publisher.Mono;

/**
 * Normalizes one supported tabular upload into the canonical CSV byte stream
 * consumed by the existing preflight and ingestion pipeline.
 */
public interface PushUploadNormalizerPort {

    Mono<PushUploadSource> normalize(PushUploadSource source);
}
