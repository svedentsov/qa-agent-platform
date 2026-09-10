package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.application.PushEvaluatorLlmSettingsPort.SavedSettings;
import com.svedentsov.qa.pushquality.application.PushEvaluatorLlmSettingsPort.Values;
import com.svedentsov.qa.pushquality.application.PushEvaluatorLlmSettingsResolver.Source;
import com.svedentsov.qa.pushquality.application.port.identity.PushActor;
import com.svedentsov.qa.pushquality.application.port.identity.PushPermissionPort;
import com.svedentsov.qa.pushquality.application.port.inference.PushLocalModelManifestPort;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorLlmSettingsContracts.*;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.ExecutionMechanism;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.ModelConfiguration;
import com.svedentsov.qa.pushquality.domain.PushLlmProvider;
import com.svedentsov.qa.shared.exception.AccessDeniedException;
import com.svedentsov.qa.shared.exception.NotFoundException;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.*;

import static com.svedentsov.qa.pushquality.application.PushQualityFailure.FailureKind.*;
import static com.svedentsov.qa.pushquality.application.port.identity.PushCapabilityCodes.PROFILE_EDIT;
import static com.svedentsov.qa.pushquality.application.port.identity.PushCapabilityCodes.PROFILE_READ;
import static com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.evaluatorCode;
import static com.svedentsov.qa.pushquality.domain.PushEvaluatorLlmSettingsContracts.VERSION;

/**
 * Project-scoped model settings for new evaluator runs only.
 */
@Service
public final class PushEvaluatorLlmSettingsService {

    private static final BigDecimal MINIMUM_TEMPERATURE = BigDecimal.ZERO;
    private static final BigDecimal MAXIMUM_TEMPERATURE = BigDecimal.valueOf(2);
    private static final int MAXIMUM_TEMPERATURE_FRACTION_DIGITS = 4;
    private static final Duration CAPABILITY_TIMEOUT = Duration.ofSeconds(5);

    private final PushProjectScopeAuthorizer projects;
    private final PushPermissionPort permissions;
    private final PushGlobalEvaluatorPort evaluators;
    private final PushEvaluatorLlmSettingsPort settings;
    private final PushEvaluatorLlmSettingsResolver resolver;
    private final PushSemanticRuntimeCapabilityPort runtime;
    private final PushLocalModelManifestPort models;

    public PushEvaluatorLlmSettingsService(
        PushProjectScopeAuthorizer projects,
        PushPermissionPort permissions,
        PushGlobalEvaluatorPort evaluators,
        PushEvaluatorLlmSettingsPort settings,
        PushEvaluatorLlmSettingsResolver resolver,
        PushSemanticRuntimeCapabilityPort runtime,
        PushLocalModelManifestPort models
    ) {
        this.projects = Objects.requireNonNull(projects, "projects");
        this.permissions = Objects.requireNonNull(permissions, "permissions");
        this.evaluators = Objects.requireNonNull(evaluators, "evaluators");
        this.settings = Objects.requireNonNull(settings, "settings");
        this.resolver = Objects.requireNonNull(resolver, "resolver");
        this.runtime = Objects.requireNonNull(runtime, "runtime");
        this.models = Objects.requireNonNull(models, "models");
    }

    public Mono<ProjectSettingsView> readProject(UUID projectId) {
        UUID project = requiredProject(projectId);
        return authorize(project, false)
            .then(Mono.defer(() -> settings.findProject(project)
                .map(Optional::of)
                .defaultIfEmpty(Optional.empty())
                .map(value -> projectView(project, value.orElse(null)))))
            .onErrorMap(error -> safe(error, "PUSH_LLM_SETTINGS_UNAVAILABLE"));
    }

    public Mono<ProjectSettingsView> updateProject(
        UUID projectId,
        long expectedRevision,
        Values values
    ) {
        UUID project = requiredProject(projectId);
        Values requested = requiredValues(values);
        requireExpectedRevision(expectedRevision);
        return authorize(project, true)
            .flatMap(identity -> validateRuntime(requested)
                .then(Mono.defer(() -> settings.appendProject(
                    project,
                    expectedRevision,
                    requested,
                    actor(identity)
                ))))
            .map(saved -> projectView(project, saved))
            .onErrorMap(error -> safe(error, "PUSH_LLM_SETTINGS_UNAVAILABLE"));
    }

    public Mono<EvaluatorSettingsView> readEvaluator(
        UUID projectId,
        String evaluatorCode
    ) {
        UUID project = requiredProject(projectId);
        String evaluator = requiredEvaluator(evaluatorCode);
        return authorize(project, false)
            .then(Mono.defer(() -> evaluatorFallback(evaluator)
                .flatMap(fallback -> evaluatorView(project, evaluator, fallback))))
            .onErrorMap(error -> safe(error, "PUSH_LLM_SETTINGS_UNAVAILABLE"));
    }

    public Mono<EvaluatorSettingsView> updateEvaluator(
        UUID projectId,
        String evaluatorCode,
        long expectedRevision,
        Values values
    ) {
        UUID project = requiredProject(projectId);
        String evaluator = requiredEvaluator(evaluatorCode);
        Values requested = requiredValues(values);
        requireExpectedRevision(expectedRevision);
        return authorize(project, true)
            .flatMap(identity -> evaluatorFallback(evaluator)
                .flatMap(fallback -> validateRuntime(requested)
                    .then(Mono.defer(() -> settings.appendEvaluator(
                        project,
                        evaluator,
                        expectedRevision,
                        requested,
                        true,
                        actor(identity)
                    )))
                    .then(Mono.defer(() -> evaluatorView(
                        project,
                        evaluator,
                        fallback
                    )))))
            .onErrorMap(error -> safe(error, "PUSH_LLM_SETTINGS_UNAVAILABLE"));
    }

    /**
     * Appends an inheritance tombstone; it never copies project values.
     */
    public Mono<EvaluatorSettingsView> inheritProjectSettings(
        UUID projectId,
        String evaluatorCode,
        long expectedRevision
    ) {
        UUID project = requiredProject(projectId);
        String evaluator = requiredEvaluator(evaluatorCode);
        requireExpectedRevision(expectedRevision);
        return authorize(project, true)
            .flatMap(identity -> evaluatorFallback(evaluator)
                .flatMap(fallback -> Mono.defer(() ->
                        settings.appendEvaluator(
                            project,
                            evaluator,
                            expectedRevision,
                            null,
                            false,
                            actor(identity)
                        ))
                    .then(Mono.defer(() -> evaluatorView(
                        project,
                        evaluator,
                        fallback
                    )))))
            .onErrorMap(error -> safe(error, "PUSH_LLM_SETTINGS_UNAVAILABLE"));
    }

    public Mono<AvailableModelsView> availableModels(UUID projectId) {
        UUID project = requiredProject(projectId);
        return authorize(project, false)
            .then(Mono.defer(models::readLocalModels))
            .map(values -> availableModels(project, values))
            .onErrorMap(error -> safe(error, "PUSH_LLM_MODELS_UNAVAILABLE"));
    }

    private Mono<EvaluatorSettingsView> evaluatorView(
        UUID projectId,
        String evaluatorCode,
        ModelConfiguration fallback
    ) {
        Mono<Optional<SavedSettings>> override = settings
            .findEvaluator(projectId, evaluatorCode)
            .map(Optional::of)
            .defaultIfEmpty(Optional.empty());
        return Mono.zip(
            override,
            resolver.resolve(projectId, evaluatorCode, fallback)
        ).map(tuple -> {
            SavedSettings saved = tuple.getT1().orElse(null);
            return new EvaluatorSettingsView(
                VERSION,
                projectId,
                evaluatorCode,
                saved == null ? 0 : saved.revision(),
                saved == null ? null : SettingsRevision.from(saved),
                tuple.getT2()
            );
        });
    }

    private Mono<ModelConfiguration> evaluatorFallback(String evaluatorCode) {
        return evaluators.findDefinition(evaluatorCode)
            .switchIfEmpty(Mono.error(new PushQualityFailure(
                NOT_FOUND,
                "PUSH_LLM_EVALUATOR_NOT_FOUND"
            )))
            .flatMap(definition -> {
                if (definition.executionMechanism()
                    == ExecutionMechanism.DETERMINISTIC) {
                    return Mono.error(new PushQualityFailure(
                        UNPROCESSABLE_ENTITY,
                        "PUSH_LLM_EVALUATOR_NOT_MODEL_BACKED"
                    ));
                }
                UUID versionId = definition.currentVersionId();
                if (versionId == null) {
                    return Mono.error(new PushQualityFailure(
                        UNPROCESSABLE_ENTITY,
                        "PUSH_LLM_EVALUATOR_VERSION_UNAVAILABLE"
                    ));
                }
                return evaluators.findVersion(evaluatorCode, versionId)
                    .switchIfEmpty(Mono.error(new PushQualityFailure(
                        UNPROCESSABLE_ENTITY,
                        "PUSH_LLM_EVALUATOR_VERSION_UNAVAILABLE"
                    )))
                    .map(PushGlobalEvaluatorPort.StoredGlobalEvaluatorVersion
                        ::modelConfiguration);
            });
    }

    private Mono<Void> validateRuntime(Values requested) {
        return runtime.inspect(requested.modelName())
            .timeout(CAPABILITY_TIMEOUT)
            .switchIfEmpty(Mono.error(new IllegalStateException(
                "Ollama returned no model capability facts"
            )))
            .flatMap(facts -> {
                if (!requested.modelName().equals(facts.modelName())
                    || facts.nativeContextTokens()
                    < PushSemanticTaskRuntimePolicy
                    .CONFIGURABLE_EVALUATOR_CONTEXT_TOKENS
                    || !facts.capabilities().contains("completion")) {
                    return Mono.<Void>error(new PushQualityFailure(
                        UNPROCESSABLE_ENTITY,
                        "PUSH_LLM_MODEL_INCOMPATIBLE"
                    ));
                }
                return Mono.<Void>empty();
            })
            .onErrorMap(error -> error instanceof PushQualityFailure
                ? error
                : new PushQualityFailure(
                UNPROCESSABLE_ENTITY,
                "PUSH_LLM_MODEL_UNAVAILABLE",
                error
            ));
    }

    private Mono<PushActor> authorize(UUID projectId, boolean edit) {
        return projects.requireProjectAccess(projectId)
            .switchIfEmpty(Mono.error(new PushQualityFailure(
                NOT_FOUND,
                "PUSH_LLM_PROJECT_NOT_FOUND"
            )))
            .flatMap(identity -> permissions.require(PROFILE_READ)
                .then(edit
                    ? Mono.defer(() -> permissions.require(
                    PROFILE_EDIT
                ))
                    : Mono.empty())
                .thenReturn(identity));
    }

    private static ProjectSettingsView projectView(
        UUID projectId,
        SavedSettings saved
    ) {
        Values effective = saved == null
            ? new Values(
            PushLlmProvider.OLLAMA,
            PushSemanticTaskRuntimePolicy.PINNED_MODEL,
            ModelConfiguration.DEFAULT.temperature()
        )
            : saved.values();
        return new ProjectSettingsView(
            VERSION,
            projectId,
            saved == null ? 0 : saved.revision(),
            saved == null ? null : SettingsRevision.from(saved),
            effective,
            saved == null ? Source.SYSTEM_DEFAULT : Source.PROJECT_DEFAULT
        );
    }

    private static AvailableModelsView availableModels(
        UUID projectId,
        List<PushLocalModelManifestPort.ModelManifest> input
    ) {
        LinkedHashMap<String, AvailableModel> unique = new LinkedHashMap<>();
        for (PushLocalModelManifestPort.ModelManifest value :
            input == null ? List.<PushLocalModelManifestPort.ModelManifest>of() : input) {
            if (value == null) {
                continue;
            }
            String modelName = firstText(value.name(), value.alias());
            if (modelName == null || modelName.length() > 200) {
                continue;
            }
            unique.putIfAbsent(modelName, new AvailableModel(
                PushLlmProvider.OLLAMA,
                modelName,
                value.digest(),
                null,
                null,
                null
            ));
        }
        List<AvailableModel> result = unique.values().stream()
            .sorted(Comparator.comparing(
                AvailableModel::modelName,
                String.CASE_INSENSITIVE_ORDER
            ))
            .toList();
        return new AvailableModelsView(
            VERSION,
            projectId,
            result,
            MINIMUM_TEMPERATURE,
            MAXIMUM_TEMPERATURE,
            MAXIMUM_TEMPERATURE_FRACTION_DIGITS
        );
    }

    private static String firstText(String... values) {
        for (String value : values) {
            if (value != null && !value.isBlank()) {
                return value.trim();
            }
        }
        return null;
    }

    private static UUID requiredProject(UUID value) {
        if (value == null) {
            throw new PushQualityFailure(BAD_REQUEST, "PUSH_LLM_PROJECT_INVALID");
        }
        return value;
    }

    private static String requiredEvaluator(String value) {
        try {
            return evaluatorCode(value);
        } catch (RuntimeException error) {
            throw new PushQualityFailure(
                BAD_REQUEST,
                "PUSH_LLM_EVALUATOR_INVALID",
                error
            );
        }
    }

    private static Values requiredValues(Values value) {
        if (value == null) {
            throw new PushQualityFailure(BAD_REQUEST, "PUSH_LLM_SETTINGS_INVALID");
        }
        return value;
    }

    private static void requireExpectedRevision(long value) {
        if (value < 0) {
            throw new PushQualityFailure(
                BAD_REQUEST,
                "PUSH_LLM_SETTINGS_REVISION_INVALID"
            );
        }
    }

    private static String actor(PushActor identity) {
        String value = identity.userId() == null
            ? identity.username().orElse(null)
            : identity.userId();
        if (value == null || value.isBlank() || value.length() > 255) {
            throw new PushQualityFailure(
                UNAUTHORIZED,
                "AUTHENTICATED_ACTOR_REQUIRED"
            );
        }
        return value;
    }

    private static Throwable safe(Throwable error, String unavailableCode) {
        if (error instanceof PushQualityFailure
            || error instanceof AccessDeniedException) {
            return error;
        }
        if (error instanceof NotFoundException) {
            return new PushQualityFailure(
                NOT_FOUND,
                "PUSH_LLM_PROJECT_NOT_FOUND"
            );
        }
        return new PushQualityFailure(
            SERVICE_UNAVAILABLE,
            unavailableCode,
            error
        );
    }
}
