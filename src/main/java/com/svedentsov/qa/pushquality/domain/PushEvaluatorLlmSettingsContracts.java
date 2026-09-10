package com.svedentsov.qa.pushquality.domain;

import com.svedentsov.qa.pushquality.application.PushEvaluatorLlmSettingsPort.SavedSettings;
import com.svedentsov.qa.pushquality.application.PushEvaluatorLlmSettingsPort.Values;
import com.svedentsov.qa.pushquality.application.PushEvaluatorLlmSettingsResolver.ResolvedSettings;
import com.svedentsov.qa.pushquality.application.PushEvaluatorLlmSettingsResolver.Source;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * Public no-secret views for project/evaluator model settings.
 */
public final class PushEvaluatorLlmSettingsContracts {

    public static final String VERSION = "push-evaluator-llm-settings-v1";

    private PushEvaluatorLlmSettingsContracts() {
    }

    public record ProjectSettingsView(
        String schemaVersion,
        UUID projectId,
        long expectedRevision,
        SettingsRevision configured,
        Values effective,
        Source source
    ) {
        public ProjectSettingsView {
            requireVersion(schemaVersion);
            Objects.requireNonNull(projectId, "projectId");
            if (expectedRevision < 0 || configured != null
                && configured.revision() != expectedRevision) {
                throw new IllegalArgumentException(
                    "Project LLM settings view is invalid"
                );
            }
            Objects.requireNonNull(effective, "effective");
            Objects.requireNonNull(source, "source");
            if (source == Source.EVALUATOR_OVERRIDE
                || source == Source.PROJECT_DEFAULT && configured == null
                || source == Source.SYSTEM_DEFAULT && configured != null
                || configured != null && !configured.values().equals(effective)) {
                throw new IllegalArgumentException(
                    "Project LLM settings source is invalid"
                );
            }
        }
    }

    public record EvaluatorSettingsView(
        String schemaVersion,
        UUID projectId,
        String evaluatorCode,
        long expectedRevision,
        SettingsRevision override,
        ResolvedSettings resolved
    ) {
        public EvaluatorSettingsView {
            requireVersion(schemaVersion);
            Objects.requireNonNull(projectId, "projectId");
            if (evaluatorCode == null || evaluatorCode.isBlank()) {
                throw new IllegalArgumentException("evaluatorCode is invalid");
            }
            if (expectedRevision < 0 || override != null
                && (override.revision() != expectedRevision
            )) {
                throw new IllegalArgumentException(
                    "Evaluator LLM settings view is invalid"
                );
            }
            requireResolved(projectId, evaluatorCode, resolved);
        }
    }

    /**
     * Public revision metadata deliberately excludes the authenticated actor.
     */
    public record SettingsRevision(
        long revision,
        boolean active,
        Values values,
        Instant changedAt
    ) {
        public SettingsRevision {
            if (revision < 1 || active != (values != null)) {
                throw new IllegalArgumentException(
                    "Public LLM settings revision is invalid"
                );
            }
            Objects.requireNonNull(changedAt, "changedAt");
        }

        public static SettingsRevision from(SavedSettings saved) {
            SavedSettings value = Objects.requireNonNull(saved, "saved");
            return new SettingsRevision(
                value.revision(), value.active(), value.values(),
                value.createdAt()
            );
        }
    }

    public record AvailableModelsView(
        String schemaVersion,
        UUID projectId,
        List<AvailableModel> models,
        BigDecimal minimumTemperature,
        BigDecimal maximumTemperature,
        int maximumFractionDigits
    ) {
        public AvailableModelsView {
            requireVersion(schemaVersion);
            Objects.requireNonNull(projectId, "projectId");
            models = List.copyOf(Objects.requireNonNull(models, "models"));
            Objects.requireNonNull(minimumTemperature, "minimumTemperature");
            Objects.requireNonNull(maximumTemperature, "maximumTemperature");
            if (minimumTemperature.compareTo(maximumTemperature) > 0
                || maximumFractionDigits < 0 || maximumFractionDigits > 8) {
                throw new IllegalArgumentException(
                    "LLM settings numeric capabilities are invalid"
                );
            }
        }
    }

    public record AvailableModel(
        PushLlmProvider provider,
        String modelName,
        String digest,
        String family,
        String parameterSize,
        String quantization
    ) {
        public AvailableModel {
            Objects.requireNonNull(provider, "provider");
            modelName = required(modelName, "modelName", 200);
            digest = optional(digest, 200);
            family = optional(family, 200);
            parameterSize = optional(parameterSize, 80);
            quantization = optional(quantization, 80);
        }
    }

    private static void requireResolved(
        UUID projectId,
        String evaluatorCode,
        ResolvedSettings resolved
    ) {
        Objects.requireNonNull(resolved, "resolved");
        if (!projectId.equals(resolved.projectId())
            || evaluatorCode != null
            && !evaluatorCode.equals(resolved.evaluatorCode())) {
            throw new IllegalArgumentException(
                "Resolved LLM settings scope changed"
            );
        }
    }

    private static void requireVersion(String version) {
        if (!VERSION.equals(version)) {
            throw new IllegalArgumentException(
                "Unsupported evaluator LLM settings view"
            );
        }
    }

    private static String required(String value, String field, int maximum) {
        if (value == null || value.isBlank()
            || value.trim().length() > maximum) {
            throw new IllegalArgumentException(field + " is invalid");
        }
        return value.trim();
    }

    private static String optional(String value, int maximum) {
        if (value == null || value.isBlank()) {
            return null;
        }
        if (value.trim().length() > maximum) {
            throw new IllegalArgumentException("model metadata is invalid");
        }
        return value.trim();
    }
}
