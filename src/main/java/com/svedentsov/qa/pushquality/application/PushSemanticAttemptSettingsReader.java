package com.svedentsov.qa.pushquality.application;

import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.Objects;
import java.util.UUID;

/** Metadata-only lineage reader; callers authorize and resolve exact evaluator membership first. */
@Component
public final class PushSemanticAttemptSettingsReader {
    private final PushSemanticLlmSettingsPort settings;

    public PushSemanticAttemptSettingsReader(PushSemanticLlmSettingsPort settings) {
        this.settings = Objects.requireNonNull(settings);
    }

    public enum Origin { PHYSICAL, CACHE_SOURCE, UNAVAILABLE }

    /** Source identity is retained for cache hits. This is not control coverage or release approval. */
    public record Result(Origin origin, PushSemanticLlmSettingsPort.Settings physical) {
        public Result {
            Objects.requireNonNull(origin);
            if ((origin == Origin.UNAVAILABLE) != (physical == null)) {
                throw new IllegalArgumentException("Invalid attempt settings result");
            }
        }

        public PushSemanticLlmSettingsPort.Match compare(PushEvaluatorTestDependencies expected) {
            Objects.requireNonNull(expected);
            return physical == null ? PushSemanticLlmSettingsPort.Match.UNKNOWN : physical.compare(expected);
        }
    }

    public Mono<Result> read(UUID projectId, UUID runId, UUID batchId, UUID attemptId) {
        Objects.requireNonNull(projectId);
        Objects.requireNonNull(runId);
        Objects.requireNonNull(batchId);
        Objects.requireNonNull(attemptId);
        return Mono.defer(() -> settings.findSettings(projectId, runId, batchId, attemptId))
            .map(found -> {
                if (!projectId.equals(found.projectId()) || !runId.equals(found.runId())
                    || !batchId.equals(found.semanticBatchId()) || !attemptId.equals(found.attemptId())) {
                    throw new IllegalStateException("PHYSICAL_SETTINGS_SCOPE_MISMATCH");
                }
                return new Result(Origin.PHYSICAL, found);
            })
            .switchIfEmpty(Mono.defer(() -> settings.findCacheSourceSettings(projectId, runId, batchId, attemptId)
                .map(found -> {
                    if (!projectId.equals(found.projectId()) || attemptId.equals(found.attemptId())) {
                        throw new IllegalStateException("CACHE_SETTINGS_SCOPE_MISMATCH");
                    }
                    return new Result(Origin.CACHE_SOURCE, found);
                })))
            .defaultIfEmpty(new Result(Origin.UNAVAILABLE, null));
    }
}
