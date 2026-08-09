package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.application.PushEvaluatorPromptVersionPort
        .StoredEvaluatorPromptDefinition;
import com.svedentsov.qa.pushquality.application.PushEvaluatorPromptVersionPort
        .StoredEvaluatorPromptVersion;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorDefinitionContracts
        .LifecycleState;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorProfileContracts
        .EvaluatorBinding;
import org.springframework.stereotype.Component;
import org.springframework.beans.factory.annotation.Autowired;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;
import java.util.UUID;

/** Resolves only exact, persisted evaluator versions selected by a profile. */
@Component
public final class PushEvaluatorProfileBindingResolver {

    public record RequestedBinding(
            String evaluatorCode,
            UUID evaluatorVersionId,
            Map<String, String> variableMapping
    ) {
        public RequestedBinding {
            if (evaluatorCode == null || evaluatorCode.isBlank()) {
                throw new IllegalArgumentException("evaluatorCode is required");
            }
            evaluatorCode = evaluatorCode.trim().toUpperCase(
                    java.util.Locale.ROOT
            );
            Objects.requireNonNull(
                    evaluatorVersionId,
                    "evaluatorVersionId"
            );
            variableMapping = variableMapping == null
                    ? Map.of()
                    : Map.copyOf(new TreeMap<>(variableMapping));
            if (!variableMapping.isEmpty()) {
                throw new IllegalArgumentException(
                        "Evaluator variables belong to the evaluator version"
                );
            }
        }

        public RequestedBinding(
                String evaluatorCode,
                UUID evaluatorVersionId
        ) {
            this(evaluatorCode, evaluatorVersionId, Map.of());
        }
    }

    private final PushEvaluatorPromptVersionPort promptVersions;
    private final PushEvaluatorDefinitionPort definitions;
    private PushEvaluatorSeedProvisioner seedProvisioner;

    public PushEvaluatorProfileBindingResolver(
            PushEvaluatorPromptVersionPort promptVersions,
            PushEvaluatorDefinitionPort definitions
    ) {
        this.promptVersions = Objects.requireNonNull(
                promptVersions,
                "promptVersions"
        );
        this.definitions = Objects.requireNonNull(
                definitions,
                "definitions"
        );
    }

    @Autowired
    void setSeedProvisioner(PushEvaluatorSeedProvisioner seedProvisioner) {
        this.seedProvisioner = Objects.requireNonNull(
                seedProvisioner,
                "seedProvisioner"
        );
    }

    public Mono<List<EvaluatorBinding>> resolveRequested(
            UUID projectId,
            List<RequestedBinding> requestedBindings
    ) {
        Objects.requireNonNull(projectId, "projectId");
        List<RequestedBinding> requested = List.copyOf(Objects.requireNonNull(
                requestedBindings,
                "requestedBindings"
        ));
        LinkedHashSet<String> selected = new LinkedHashSet<>(requested.stream()
                .map(RequestedBinding::evaluatorCode)
                .toList());
        if (selected.isEmpty() || selected.size() != requested.size()) {
            return Mono.error(new PushQualityFailure(
                    PushQualityFailure.FailureKind.BAD_REQUEST,
                    "PROFILE_EVALUATOR_EVALUATORS_REQUIRED"
            ));
        }
        return ensureSeeded(projectId).thenMany(Flux.fromIterable(requested)
                .concatMap(binding -> resolveExact(projectId, binding))
        )
                .collectList()
                .map(List::copyOf);
    }

    private Mono<Void> ensureSeeded(UUID projectId) {
        return seedProvisioner == null
                ? Mono.empty()
                : seedProvisioner.ensure(projectId);
    }

    private Mono<EvaluatorBinding> resolveExact(
            UUID projectId,
            RequestedBinding requested
    ) {
        return definitions.find(projectId, requested.evaluatorCode())
                .filter(definition -> definition.lifecycleState()
                        == LifecycleState.ACTIVE)
                .switchIfEmpty(missingDefinition())
                .flatMap(definition -> Mono.zip(
                        promptVersions.findDefinition(
                                        projectId,
                                        requested.evaluatorCode()
                                )
                                .switchIfEmpty(missingDefinition()),
                        promptVersions.findVersion(
                                        projectId,
                                        requested.evaluatorCode(),
                                        requested.evaluatorVersionId()
                                )
                                .switchIfEmpty(missingVersion())
                ).map(values -> binding(
                        definition,
                        values.getT1(),
                        values.getT2()
                )));
    }

    private static EvaluatorBinding binding(
            PushEvaluatorDefinitionPort.StoredEvaluatorDefinition definition,
            StoredEvaluatorPromptDefinition promptDefinition,
            StoredEvaluatorPromptVersion version
    ) {
        if (!definition.projectId().equals(promptDefinition.projectId())
                || !definition.evaluatorCode().equals(
                promptDefinition.evaluatorCode()
        ) || !definition.projectId().equals(version.projectId())
                || !definition.evaluatorCode().equals(
                version.evaluatorCode()
        )) {
            throw new PushQualityFailure(
                    PushQualityFailure.FailureKind.CONFLICT,
                    "PROFILE_EVALUATOR_VERSION_PROJECT_MISMATCH"
            );
        }
        Map<String, String> mapping = Map.of();
        return new EvaluatorBinding(
                definition.evaluatorCode(),
                definition.familyCode(),
                promptDefinition.taskType(),
                version.evaluatorVersionId(),
                version.version(),
                storedBindingDigest(
                        definition,
                        promptDefinition,
                        version,
                        mapping
                ),
                mapping,
                "evaluator-version:" + version.evaluatorVersionId()
                        + ":" + version.version(),
                version.promptDigest(),
                version.runtimeConfiguration()
        );
    }

    private static String storedBindingDigest(
            PushEvaluatorDefinitionPort.StoredEvaluatorDefinition definition,
            StoredEvaluatorPromptDefinition promptDefinition,
            StoredEvaluatorPromptVersion version,
            Map<String, String> variableMapping
    ) {
        try {
            String value = "push-evaluator-profile-stored-binding-v1\n"
                    + definition.evaluatorCode() + '\n'
                    + definition.familyCode() + '\n'
                    + promptDefinition.taskType().name() + '\n'
                    + definition.definitionRevision() + '\n'
                    + version.evaluatorVersionId() + '\n'
                    + version.version() + '\n'
                    + version.promptDigest() + '\n'
                    + new TreeMap<>(variableMapping);
            return HexFormat.of().formatHex(MessageDigest
                    .getInstance("SHA-256")
                    .digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception error) {
            throw new IllegalStateException(
                    "Could not digest evaluator binding",
                    error
            );
        }
    }

    private static <T> Mono<T> missingDefinition() {
        return Mono.error(new PushQualityFailure(
                PushQualityFailure.FailureKind.NOT_FOUND,
                "PROFILE_EVALUATOR_EVALUATOR_DEFINITION_NOT_FOUND"
        ));
    }

    private static <T> Mono<T> missingVersion() {
        return Mono.error(new PushQualityFailure(
                PushQualityFailure.FailureKind.UNPROCESSABLE_ENTITY,
                "PROFILE_EVALUATOR_EVALUATOR_VERSION_REQUIRED"
        ));
    }
}
