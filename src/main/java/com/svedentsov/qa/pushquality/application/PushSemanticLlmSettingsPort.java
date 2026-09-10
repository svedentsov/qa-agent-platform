package com.svedentsov.qa.pushquality.application;

import reactor.core.publisher.Mono;
import java.util.Objects;
import java.util.UUID;

/** Exact physical-call metadata only. Callers must authorize and resolve evaluator/attempt lineage. */
public interface PushSemanticLlmSettingsPort {
    Mono<Settings> findSettings(UUID projectId, UUID runId, UUID semanticBatchId, UUID attemptId);
    /** Returns the original physical call identity, not a synthetic exchange for the cache hit. */
    Mono<Settings> findCacheSourceSettings(UUID projectId, UUID runId, UUID semanticBatchId, UUID attemptId);

    enum Match { MATCH, MISMATCH, UNKNOWN }

    record Settings(UUID projectId, UUID runId, UUID semanticBatchId, UUID attemptId,
        String taskType, String modelName, PushSemanticResolvedInferenceManifest.Manifest inference,
        PushSemanticTransportSnapshot transport, PushSemanticRuntimeContractReceipt runtimeReceipt) {
        public Settings(UUID projectId, UUID runId, UUID semanticBatchId, UUID attemptId,
            String taskType, String modelName, PushSemanticResolvedInferenceManifest.Manifest inference,
            PushSemanticTransportSnapshot transport) {
            this(projectId,runId,semanticBatchId,attemptId,taskType,modelName,inference,transport,null);
        }
        public Settings {
            Objects.requireNonNull(projectId);
            Objects.requireNonNull(runId);
            Objects.requireNonNull(semanticBatchId);
            Objects.requireNonNull(attemptId);
            Objects.requireNonNull(taskType);
            Objects.requireNonNull(modelName);
            if (inference != null && (!taskType.equals(inference.taskType().name())
                || !modelName.equals(inference.modelName()))) {
                throw new IllegalArgumentException("Physical inference identity mismatch");
            }
        }

        /** Matches only inference/transport, not reference contents, item coverage or release eligibility. */
        public Match compare(PushEvaluatorTestDependencies expected) {
            Objects.requireNonNull(expected);
            if (!projectId.equals(expected.projectId())) throw new IllegalArgumentException("Settings project mismatch");
            if (expected.inference() == null || expected.transport() == null) return Match.MISMATCH;
            // The envelope retains these facts even when an old exchange has no manifest.
            // Missing options cannot erase an already proven task/model mismatch.
            if (!taskType.equals(expected.inference().taskType().name())
                || !modelName.equals(expected.inference().modelName())) return Match.MISMATCH;
            if (inference != null && !inference.equals(expected.inference())) return Match.MISMATCH;
            if (transport != null) {
                var wanted = expected.transport();
                // Exact nanoseconds: do not silently round a historical timeout down to milliseconds.
                if (!transport.configurationVersion().equals(wanted.configurationVersion())
                    || transport.responseTimeoutNanos() % 1_000_000L != 0
                    || transport.responseTimeoutNanos() / 1_000_000L != wanted.responseTimeoutMillis()
                    || transport.connectTimeoutMillis() != wanted.connectTimeoutMillis()
                    || transport.maxResponseBytes() != wanted.maxResponseBytes()) return Match.MISMATCH;
            }
            return inference == null || transport == null ? Match.UNKNOWN : Match.MATCH;
        }
    }
}
