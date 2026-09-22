package com.svedentsov.qa.pushquality.dataset.application;

import reactor.core.publisher.Mono;

/**
 * Exact evaluator-code lookup used by the temporal dataset validator.  It is
 * deliberately a narrow read port: schema validation cannot infer or create
 * an evaluator when the catalog does not contain the requested stable code.
 */
@FunctionalInterface
public interface PushDatasetEvaluatorCodeReadPort {

    Mono<Boolean> exists(String evaluatorCode);
}
