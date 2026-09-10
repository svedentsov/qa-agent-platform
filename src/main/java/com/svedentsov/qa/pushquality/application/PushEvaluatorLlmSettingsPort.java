package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.domain.PushLlmProvider;
import reactor.core.publisher.Mono;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * Append-only persistence boundary for new-run LLM settings.
 */
public interface PushEvaluatorLlmSettingsPort {

    Mono<SavedSettings> findProject(UUID projectId);

    Mono<SavedSettings> findEvaluator(UUID projectId, String evaluatorCode);

    Mono<SavedSettings> appendProject(
        UUID projectId,
        long expectedRevision,
        Values values,
        String actorId
    );

    Mono<SavedSettings> appendEvaluator(
        UUID projectId,
        String evaluatorCode,
        long expectedRevision,
        Values values,
        boolean active,
        String actorId
    );

    record Values(
        PushLlmProvider provider,
        String modelName,
        BigDecimal temperature
    ) {
        public Values {
            provider = Objects.requireNonNull(provider, "provider");
            if (provider != PushLlmProvider.OLLAMA) {
                throw new IllegalArgumentException(
                    "Only the configured Ollama provider is supported"
                );
            }
            if (modelName == null || modelName.isBlank()
                || modelName.trim().length() > 200) {
                throw new IllegalArgumentException("modelName is invalid");
            }
            modelName = modelName.trim();
            temperature = Objects.requireNonNull(
                temperature,
                "temperature"
            ).stripTrailingZeros();
            if (temperature.compareTo(BigDecimal.ZERO) < 0
                || temperature.compareTo(BigDecimal.valueOf(2)) > 0
                || Math.max(temperature.scale(), 0) > 4) {
                throw new IllegalArgumentException(
                    "temperature must be within [0, 2] with at most four fractional digits"
                );
            }
            if (temperature.scale() < 0) {
                temperature = temperature.setScale(0);
            }
        }
    }

    record SavedSettings(
        UUID projectId,
        String evaluatorCode,
        long revision,
        boolean active,
        Values values,
        String createdBy,
        Instant createdAt
    ) {
        public SavedSettings {
            Objects.requireNonNull(projectId, "projectId");
            if (evaluatorCode != null) {
                evaluatorCode = evaluatorCode.trim();
                if (evaluatorCode.isEmpty() || evaluatorCode.length() > 120) {
                    throw new IllegalArgumentException(
                        "evaluatorCode is invalid"
                    );
                }
            }
            if (revision < 1 || active != (values != null)) {
                throw new IllegalArgumentException(
                    "saved LLM setting state is invalid"
                );
            }
            if (createdBy == null || createdBy.isBlank()
                || createdBy.length() > 255) {
                throw new IllegalArgumentException("createdBy is invalid");
            }
            Objects.requireNonNull(createdAt, "createdAt");
        }
    }
}
