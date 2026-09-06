package com.svedentsov.qa.pushquality.application;

import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.Instant;

public interface PushEvaluatorMetadataHistoryPort {
    record Change(long definitionRevision, String previousLabel,
                  String previousDescription, String label, String description,
                  String changedBy, Instant changedAt) { }

    Mono<Instant> recordingStartedAt();
    Flux<Change> list(String evaluatorCode, Instant definitionCreatedAt, long beforeRevision, int limit);
}
