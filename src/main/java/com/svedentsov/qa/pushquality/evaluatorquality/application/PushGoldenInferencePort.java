package com.svedentsov.qa.pushquality.evaluatorquality.application;

import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/** Native, project-scoped inference facts. Payloads never have file names or paths. */
public interface PushGoldenInferencePort {
    enum State { PREPARED, IN_FLIGHT, SUCCEEDED, REJECTED, UNKNOWN }

    record Lease(UUID projectId, UUID programId, UUID runId, String workerId,
                 UUID fencingToken, long fenceGeneration) { }

    record Binding(UUID projectId, UUID programId, UUID goldenDatasetId, String evaluatorCode,
                   UUID evaluatorVersionId, String stage, String role, String packetKey,
                   int attempt, UUID principalGrantId, String authorityManifestHash, String referencesHash) { }

    record Settings(String provider, String model, int contextTokens, int maximumOutputTokens,
                    BigDecimal temperature, int timeoutSeconds) { }

    record Request(UUID operationId, Binding binding, Settings settings, String fingerprint,
                   byte[] body, String bodySha256) {
        public Request { body = body.clone(); }
        @Override public byte[] body() { return body.clone(); }
    }

    record Operation(UUID id, Binding binding, Settings settings, String fingerprint,
                     State state, UUID dispatchToken, Instant dispatchDeadline, String failureCode,
                     long revision, Instant createdAt, Instant updatedAt) { }

    record Claim(Operation operation, boolean acquired) { }

    record Response(UUID operationId, UUID dispatchToken, State outcome, String failureCode,
                    Integer httpStatus, byte[] body, String bodySha256, long durationMillis) {
        public Response { body = body == null ? null : body.clone(); }
        @Override public byte[] body() { return body == null ? null : body.clone(); }
    }

    Mono<Operation> prepare(Lease lease, Request request);

    /** Only PREPARED can acquire dispatch ownership. IN_FLIGHT is never re-dispatched. */
    Mono<Claim> claim(Lease lease, UUID operationId);

    Mono<Request> request(UUID projectId, UUID operationId);
    Mono<Response> response(UUID projectId, UUID operationId);
    Mono<Operation> find(UUID projectId, UUID operationId);
    Flux<Operation> history(UUID projectId, UUID goldenDatasetId, int limit, PushGoldenInferenceHistoryEntry.Boundary before);

    /** An exact dispatch receipt may arrive after the run lease expired; it cannot mutate a run. */
    Mono<Operation> complete(UUID projectId, Response response);

    /** After dispatch deadline, uncertainty is recorded without granting a new dispatch. */
    Mono<Operation> recover(Lease lease, UUID operationId);
}
