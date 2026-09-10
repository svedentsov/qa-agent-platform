package com.svedentsov.qa.pushquality.application;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.pushquality.application.PushEvaluatorLlmSettingsPort.SavedSettings;
import com.svedentsov.qa.pushquality.application.PushEvaluatorLlmSettingsPort.Values;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.ModelConfiguration;
import com.svedentsov.qa.pushquality.domain.PushLlmProvider;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.*;

/**
 * Resolves override -> project -> documented system fallback for a new run.
 */
@Component
public final class PushEvaluatorLlmSettingsResolver {

    public static final String VERSION = "push-evaluator-llm-settings-v1";

    private final PushEvaluatorLlmSettingsPort settings;
    private final ObjectMapper mapper;

    public PushEvaluatorLlmSettingsResolver(
        PushEvaluatorLlmSettingsPort settings,
        ObjectMapper mapper
    ) {
        this.settings = Objects.requireNonNull(settings, "settings");
        this.mapper = Objects.requireNonNull(mapper, "mapper");
    }

    public Mono<ResolvedSettings> resolve(
        UUID projectId,
        String evaluatorCode,
        ModelConfiguration evaluatorFallback
    ) {
        UUID project = Objects.requireNonNull(projectId, "projectId");
        String evaluator = requiredCode(evaluatorCode);
        ModelConfiguration fallback = Objects.requireNonNull(
            evaluatorFallback,
            "evaluatorFallback"
        );
        return Mono.zip(
            settings.findProject(project).map(java.util.Optional::of)
                .defaultIfEmpty(java.util.Optional.empty()),
            settings.findEvaluator(project, evaluator)
                .map(java.util.Optional::of)
                .defaultIfEmpty(java.util.Optional.empty())
        ).map(tuple -> resolved(
            project,
            evaluator,
            fallback,
            tuple.getT1().orElse(null),
            tuple.getT2().orElse(null)
        ));
    }

    /**
     * Resolves one project publication with a single project-default read.
     * Evaluator revisions remain independent and the returned map follows a
     * deterministic evaluator-code order for stable admission evidence.
     */
    public Mono<Map<String, ResolvedSettings>> resolveAll(
        UUID projectId,
        Map<String, ModelConfiguration> evaluatorFallbacks
    ) {
        UUID project = Objects.requireNonNull(projectId, "projectId");
        List<Map.Entry<String, ModelConfiguration>> fallbacks =
            new ArrayList<>(Objects.requireNonNull(
                evaluatorFallbacks,
                "evaluatorFallbacks"
            ).entrySet());
        fallbacks.sort(Map.Entry.comparingByKey(
            Comparator.naturalOrder()
        ));
        if (fallbacks.isEmpty()) {
            return Mono.just(Map.of());
        }
        for (Map.Entry<String, ModelConfiguration> entry : fallbacks) {
            requiredCode(entry.getKey());
            Objects.requireNonNull(entry.getValue(), "evaluatorFallback");
        }
        return settings.findProject(project)
            .map(java.util.Optional::of)
            .defaultIfEmpty(java.util.Optional.empty())
            .flatMap(projectSetting -> Flux.fromIterable(fallbacks)
                .concatMap(entry -> settings.findEvaluator(
                        project,
                        entry.getKey()
                    )
                    .map(java.util.Optional::of)
                    .defaultIfEmpty(java.util.Optional.empty())
                    .map(evaluatorSetting -> Map.entry(
                        entry.getKey(),
                        resolved(
                            project,
                            entry.getKey(),
                            entry.getValue(),
                            projectSetting.orElse(null),
                            evaluatorSetting.orElse(null)
                        )
                    )))
                .collectList()
                .map(entries -> {
                    LinkedHashMap<String, ResolvedSettings> result =
                        new LinkedHashMap<>();
                    entries.forEach(entry -> result.put(
                        entry.getKey(),
                        entry.getValue()
                    ));
                    return Map.copyOf(result);
                }));
    }

    public ResolvedSettings systemDefault(
        UUID projectId,
        String evaluatorCode,
        ModelConfiguration evaluatorFallback
    ) {
        return resolved(
            Objects.requireNonNull(projectId, "projectId"),
            requiredCode(evaluatorCode),
            Objects.requireNonNull(evaluatorFallback, "evaluatorFallback"),
            null,
            null
        );
    }

    private ResolvedSettings resolved(
        UUID projectId,
        String evaluatorCode,
        ModelConfiguration fallback,
        SavedSettings project,
        SavedSettings evaluator
    ) {
        if (project != null && (project.evaluatorCode() != null
            || !project.projectId().equals(projectId))) {
            throw new IllegalStateException("Project LLM settings scope changed");
        }
        if (evaluator != null && (!projectId.equals(evaluator.projectId())
            || !evaluatorCode.equals(evaluator.evaluatorCode()))) {
            throw new IllegalStateException("Evaluator LLM settings scope changed");
        }
        Source source;
        Values values;
        if (evaluator != null && evaluator.active()) {
            source = Source.EVALUATOR_OVERRIDE;
            values = evaluator.values();
        } else if (project != null) {
            source = Source.PROJECT_DEFAULT;
            values = project.values();
        } else {
            source = Source.SYSTEM_DEFAULT;
            values = new Values(
                PushLlmProvider.OLLAMA,
                PushSemanticTaskRuntimePolicy.PINNED_MODEL,
                fallback.temperature()
            );
        }
        long projectRevision = project == null ? 0 : project.revision();
        long evaluatorRevision = evaluator == null ? 0 : evaluator.revision();
        Map<String, Object> identity = new LinkedHashMap<>();
        identity.put("settingsVersion", VERSION);
        identity.put("projectId", projectId);
        identity.put("evaluatorCode", evaluatorCode);
        identity.put("source", source);
        identity.put("projectRevision", projectRevision);
        identity.put("evaluatorRevision", evaluatorRevision);
        identity.put("values", values);
        return new ResolvedSettings(
            VERSION,
            projectId,
            evaluatorCode,
            source,
            projectRevision,
            evaluatorRevision,
            values,
            PushEvaluatorConfigurationFingerprint.digest(mapper, identity)
        );
    }

    private static String requiredCode(String value) {
        if (value == null || value.isBlank() || value.trim().length() > 120) {
            throw new IllegalArgumentException("evaluatorCode is invalid");
        }
        return value.trim();
    }

    public enum Source {
        EVALUATOR_OVERRIDE,
        PROJECT_DEFAULT,
        SYSTEM_DEFAULT
    }

    public record ResolvedSettings(
        String settingsVersion,
        UUID projectId,
        String evaluatorCode,
        Source source,
        long projectRevision,
        long evaluatorRevision,
        Values values,
        String fingerprint
    ) {
        public ResolvedSettings {
            if (!VERSION.equals(settingsVersion)) {
                throw new IllegalArgumentException(
                    "Unsupported evaluator LLM settings version"
                );
            }
            Objects.requireNonNull(projectId, "projectId");
            evaluatorCode = requiredCode(evaluatorCode);
            Objects.requireNonNull(source, "source");
            if (projectRevision < 0 || evaluatorRevision < 0) {
                throw new IllegalArgumentException(
                    "LLM settings revisions cannot be negative"
                );
            }
            Objects.requireNonNull(values, "values");
            if (fingerprint == null || !fingerprint.matches("[0-9a-f]{64}")) {
                throw new IllegalArgumentException(
                    "LLM settings fingerprint is invalid"
                );
            }
        }

        public String revisionCoordinate() {
            return "project:" + projectRevision
                + ";evaluator:" + evaluatorRevision;
        }
    }
}
