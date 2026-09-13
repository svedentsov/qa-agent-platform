package com.svedentsov.qa.pushquality.evaluatorquality.application;

import com.svedentsov.qa.iam.security.PermissionDecisionService;
import com.svedentsov.qa.pushquality.application.PushProjectScopeAuthorizer;
import com.svedentsov.qa.pushquality.application.PushQualityFailure;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.UUID;
import java.util.Comparator;

import static com.svedentsov.qa.iam.domain.IamPermissionCatalog.PUSH_QUALITY_EVALUATION_READ;
import static com.svedentsov.qa.iam.domain.IamPermissionCatalog.PUSH_QUALITY_GOLDEN_CURATE;
import static com.svedentsov.qa.pushquality.application.PushQualityFailure.FailureKind.NOT_FOUND;
import static com.svedentsov.qa.pushquality.application.PushQualityFailure.FailureKind.CONFLICT;
import static com.svedentsov.qa.pushquality.application.PushQualityFailure.FailureKind.BAD_REQUEST;

/** Native history and exact payload readback for the common dataset workspace. */
@Service
public final class PushGoldenInferenceReadService {
    private final PushProjectScopeAuthorizer projects;
    private final PermissionDecisionService permissions;
    private final PushGoldenInferencePort journal;
    private final PushGoldenRecordedCallPort recorded;

    public PushGoldenInferenceReadService(PushProjectScopeAuthorizer projects, PermissionDecisionService permissions,
                                         PushGoldenInferencePort journal, PushGoldenRecordedCallPort recorded) {
        this.projects = projects;
        this.permissions = permissions;
        this.journal = journal;
        this.recorded = recorded;
    }

    public Flux<PushGoldenInferenceHistoryEntry> history(UUID projectId, UUID datasetId, int limit, UUID beforeId) {
        return projects.requireProjectAccess(projectId).then(permissions.require(PUSH_QUALITY_EVALUATION_READ))
            .thenMany(Flux.defer(() -> {
                if (limit < 1 || limit > PushGoldenInferenceHistoryEntry.MAX_LIMIT)
                    return Flux.error(new PushQualityFailure(BAD_REQUEST, "GOLDEN_HISTORY_LIMIT_INVALID"));
                if (beforeId == null) return page(projectId, datasetId, limit, null);
                return findRecord(projectId, beforeId).filter(entry -> datasetId.equals(entry.goldenDatasetId()))
                    .switchIfEmpty(missing()).flatMapMany(entry -> page(projectId, datasetId, limit,
                        new PushGoldenInferenceHistoryEntry.Boundary(entry.createdAt(), entry.id())));
            }));
    }

    private Flux<PushGoldenInferenceHistoryEntry> page(UUID projectId, UUID datasetId, int limit,
                                                       PushGoldenInferenceHistoryEntry.Boundary before) {
        return Flux.merge(journal.history(projectId, datasetId, limit, before).map(PushGoldenInferenceHistoryEntry::from),
                recorded.history(projectId, datasetId, limit, before))
            .sort(Comparator.comparing(PushGoldenInferenceHistoryEntry::createdAt).reversed()
                // PostgreSQL UUID ordering is unsigned; UUID.compareTo uses signed longs.
                .thenComparing(entry -> entry.id().toString())).take(limit);
    }

    public Mono<PushGoldenInferenceHistoryEntry> find(UUID projectId, UUID operationId) {
        return projects.requireProjectAccess(projectId).then(permissions.require(PUSH_QUALITY_EVALUATION_READ))
            .then(findRecord(projectId, operationId));
    }

    public record Payload(byte[] body, String contentType) {
        public Payload { body = body.clone(); }
        @Override public byte[] body() { return body.clone(); }
    }

    public Mono<Payload> request(UUID projectId, UUID operationId) {
        return payloadAccess(projectId).then(findRecord(projectId, operationId)).flatMap(entry -> {
            if (entry.origin() == PushGoldenInferenceHistoryEntry.Origin.RECORDED_CALL)
                return Mono.error(new PushQualityFailure(NOT_FOUND, "GOLDEN_EXACT_REQUEST_NOT_RECORDED"));
            return journal.request(projectId, operationId).map(value -> new Payload(value.body(), "application/json"));
        }).switchIfEmpty(missing());
    }

    public Mono<Payload> response(UUID projectId, UUID operationId) {
        return payloadAccess(projectId).then(findRecord(projectId, operationId)).flatMap(entry ->
            entry.origin() == PushGoldenInferenceHistoryEntry.Origin.RECORDED_CALL
                ? recorded.response(projectId, operationId).map(bytes -> new Payload(bytes, "text/plain;charset=UTF-8"))
                : journal.response(projectId, operationId).flatMap(value -> Mono.justOrEmpty(value.body()))
                    .map(bytes -> new Payload(bytes, "application/json"))).switchIfEmpty(missing());
    }

    private Mono<PushGoldenInferenceHistoryEntry> findRecord(UUID projectId, UUID operationId) {
        // Query both typed journals; absence never enables a retired store or dispatch fallback.
        return Mono.zip(journal.find(projectId, operationId).map(PushGoldenInferenceHistoryEntry::from).singleOptional(),
            recorded.find(projectId, operationId).singleOptional()).flatMap(pair -> {
                if (pair.getT1().isPresent() && pair.getT2().isPresent())
                    return Mono.error(new PushQualityFailure(CONFLICT, "GOLDEN_HISTORY_ID_COLLISION"));
                return Mono.justOrEmpty(pair.getT1().or(() -> pair.getT2()));
            }).switchIfEmpty(missing());
    }

    private Mono<Void> payloadAccess(UUID projectId) {
        return projects.requireProjectAccess(projectId).then(permissions.require(PUSH_QUALITY_GOLDEN_CURATE));
    }

    private static <T> Mono<T> missing() {
        return Mono.error(new PushQualityFailure(NOT_FOUND, "GOLDEN_INFERENCE_RECORD_NOT_FOUND"));
    }
}
