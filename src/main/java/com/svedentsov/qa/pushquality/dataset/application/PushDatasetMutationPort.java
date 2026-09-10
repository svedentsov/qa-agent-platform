package com.svedentsov.qa.pushquality.dataset.application;

import reactor.core.publisher.Mono;

import java.util.UUID;
import java.util.function.Supplier;

/** Executes a dataset mutation and persists its original public receipt atomically. */
public interface PushDatasetMutationPort {
    <T> Mono<T> execute(Identity identity, Class<T> responseType, Supplier<Mono<T>> mutation);

    record Identity(
        String keyHash, String operation, UUID projectId, UUID datasetId,
        String actor, String requestHash
    ) { }
}
