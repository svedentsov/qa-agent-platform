package com.svedentsov.qa.pushquality.application;

import com.fasterxml.jackson.annotation.JsonIgnore;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * Durable diagnostic jobs over existing frozen dataset inputs. Callers must
 * authorize project access and freeze the exact saved version/dependencies
 * before create. This port cannot create control evidence or publish profiles.
 */
public interface PushEvaluatorTestRunPort {
    Mono<Snapshot> create(Create command);
    Mono<Snapshot> find(UUID projectId, UUID runId);
    /** Trusted worker scan; never expose this cross-project port directly as an API. */
    Flux<Job> findRecoverable(int limit);
    Mono<Snapshot> retryFailed(UUID projectId, UUID parentRunId, String idempotencyKeyHash, String actor, Instant now);
    Mono<SelectedItem> claimNext(UUID projectId, UUID runId, Instant now);
    Mono<Snapshot> finish(UUID projectId, UUID runId, UUID itemId, long expectedStateRevision,
                          ItemStatus outcome, String failureCode, Instant now);
    Mono<Snapshot> cancel(UUID projectId, UUID runId, Instant now);
    Flux<SelectedInput> loadInputs(UUID projectId, UUID runId);

    enum Status { PREPARING, RUNNING, COMPLETED, PARTIAL, FAILED, CANCEL_REQUESTED, CANCELLED }
    enum ItemStatus { QUEUED, RUNNING, COMPLETED, FAILED, CANCELLED }
    enum SelectionMode { SELECTED, FAILED_ONLY }

    record Create(UUID id, UUID projectId, UUID datasetId, UUID datasetRevisionId,
                  PushEvaluatorExecutionMaterial material, PushEvaluatorTestDependencies dependencies,
                  List<UUID> itemIds, String idempotencyKeyHash, String actor, Instant now) {
        public Create {
            Objects.requireNonNull(id, "id");
            Objects.requireNonNull(projectId, "projectId");
            Objects.requireNonNull(datasetId, "datasetId");
            Objects.requireNonNull(datasetRevisionId, "datasetRevisionId");
            Objects.requireNonNull(material, "material");
            if (!projectId.equals(material.projectId()) || material.bindings().size() != 1) {
                throw new IllegalArgumentException("One project-scoped saved evaluator version is required");
            }
            Objects.requireNonNull(dependencies, "dependencies").requireMaterial(material);
            itemIds = List.copyOf(Objects.requireNonNull(itemIds, "itemIds"));
            if (itemIds.isEmpty() || itemIds.size() > 20 || itemIds.stream().distinct().count() != itemIds.size()) {
                throw new IllegalArgumentException("Select one to 20 unique frozen items");
            }
            hash(idempotencyKeyHash);
            actor = PushEvaluatorTestRunPort.actor(actor);
            Objects.requireNonNull(now, "now");
        }
        public String dependencyFingerprint() { return dependencies.fingerprint(); }
    }

    record Job(UUID id, UUID projectId, UUID datasetId, UUID datasetRevisionId,
               PushEvaluatorExecutionMaterial material, PushEvaluatorTestDependencies dependencies,
               String requestFingerprint, String datasetPurpose, SelectionMode selectionMode,
               UUID parentRunId, int attempt, int itemCount, Status status, long revision,
               String createdBy, Instant createdAt, Instant updatedAt, Instant completedAt) {
        public Job {
            Objects.requireNonNull(dependencies, "dependencies").requireMaterial(material);
            if (!projectId.equals(material.projectId())) throw new IllegalArgumentException("Test job project mismatch");
        }
        public String dependencyFingerprint() { return dependencies.fingerprint(); }
        public String executionScope() { return "EVALUATOR_VERSION"; }
        public String executionKind() { return "EVALUATOR_TEST"; }
        public String evidenceRole() { return "DIAGNOSTIC"; }
    }

    record SelectedItem(UUID executionItemId, UUID itemId, int executionOrdinal, int frozenOrdinal,
                        long frozenItemRevision, ItemStatus status, long stateRevision,
                        String failureCode, Instant startedAt, Instant completedAt) { }

    record Snapshot(Job job, List<SelectedItem> items) {
        public Snapshot { Objects.requireNonNull(job, "job"); items = List.copyOf(items); }
    }

    record SelectedInput(SelectedItem selection, @JsonIgnore String inputJson) {
        @Override public String toString() { return "SelectedInput[selection=" + selection + ", input=[REDACTED]]"; }
    }

    private static void hash(String value) {
        if (value == null || !value.matches("[0-9a-f]{64}")) {
            throw new IllegalArgumentException("A SHA-256 fingerprint is required");
        }
    }

    static String actor(String value) {
        if (value == null || value.isBlank() || value.length() > 255) {
            throw new IllegalArgumentException("A bounded actor is required");
        }
        return value.trim();
    }
}
