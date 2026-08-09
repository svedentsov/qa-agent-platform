package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.application.PushEvaluatorDefinitionPort
        .StoredEvaluatorDefinition;
import com.svedentsov.qa.pushquality.application.PushEvaluatorPromptVersionPort
        .StoredEvaluatorPromptVersion;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorDefinitionContracts
        .LifecycleState;
import com.svedentsov.qa.pushquality.domain.PushProfileCatalogContracts
        .EvaluatorSelection;
import com.svedentsov.qa.pushquality.domain.PushProfileDraftContracts
        .ProfileDraft;
import com.svedentsov.qa.pushquality.domain.PushProfilePublicationContracts
        .EvaluatorVersionBinding;
import org.springframework.stereotype.Service;
import org.springframework.beans.factory.annotation.Autowired;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/** Resolves exact evaluator-version pins before a profile is published. */
@Service
public final class PushEvaluatorVersionBindingResolver {

    private final PushEvaluatorPromptVersionPort promptVersions;
    private final PushEvaluatorDefinitionCatalogPort definitions;
    private PushEvaluatorSeedProvisioner seedProvisioner;

    public PushEvaluatorVersionBindingResolver(
            PushEvaluatorPromptVersionPort promptVersions,
            PushEvaluatorDefinitionCatalogPort definitions
    ) {
        this.promptVersions = Objects.requireNonNull(
                promptVersions,
                "promptVersions"
        );
        this.definitions = Objects.requireNonNull(definitions, "definitions");
    }

    @Autowired
    void setSeedProvisioner(PushEvaluatorSeedProvisioner seedProvisioner) {
        this.seedProvisioner = Objects.requireNonNull(
                seedProvisioner,
                "seedProvisioner"
        );
    }

    public Mono<Map<String, EvaluatorVersionBinding>> resolve(
            UUID projectId,
            ProfileDraft draft,
            String actorId
    ) {
        Objects.requireNonNull(projectId, "projectId");
        Objects.requireNonNull(draft, "draft");
        if (!projectId.equals(draft.projectId())) {
            return Mono.error(new IllegalArgumentException(
                    "Evaluator version project binding is invalid"
            ));
        }
        List<EvaluatorSelection> selections = draft.form()
                .evaluatorBindings();
        if (selections.isEmpty()) {
            return Mono.error(new PushQualityFailure(
                    PushQualityFailure.FailureKind.BAD_REQUEST,
                    "PROFILE_EVALUATORS_REQUIRED"
            ));
        }
        return ensureSeeded(projectId).then(definitions.findAll(projectId)
                .collectMap(
                        StoredEvaluatorDefinition::evaluatorCode,
                        definition -> definition,
                        LinkedHashMap::new
                )
                .flatMap(storedDefinitions -> {
                    requireAvailableForNewBinding(
                            selections,
                            storedDefinitions
                    );
                    return exactBindings(
                            projectId,
                            selections,
                            storedDefinitions
                    );
                }));
    }

    private Mono<Void> ensureSeeded(UUID projectId) {
        return seedProvisioner == null
                ? Mono.empty()
                : seedProvisioner.ensure(projectId);
    }

    private Mono<Map<String, EvaluatorVersionBinding>> exactBindings(
            UUID projectId,
            List<EvaluatorSelection> selections,
            Map<String, StoredEvaluatorDefinition> definitionsByCode
    ) {
        return Flux.fromIterable(selections)
                .concatMap(selection -> binding(
                        projectId,
                        selection,
                        definitionsByCode.get(selection.evaluatorCode())
                ).map(binding -> Map.entry(
                        selection.evaluatorCode(),
                        binding
                )))
                .collectList()
                .map(entries -> {
                    Map<String, EvaluatorVersionBinding> result =
                            new LinkedHashMap<>();
                    entries.forEach(entry -> result.put(
                            entry.getKey(),
                            entry.getValue()
                    ));
                    return Map.copyOf(result);
                });
    }

    private Mono<EvaluatorVersionBinding> binding(
            UUID projectId,
            EvaluatorSelection selection,
            StoredEvaluatorDefinition definition
    ) {
        Mono<StoredEvaluatorPromptVersion> storedPrompt =
                promptVersions.findVersion(
                        projectId,
                        selection.evaluatorCode(),
                        selection.evaluatorVersionId()
                );
        if (storedPrompt == null) {
            storedPrompt = Mono.empty();
        }
        return storedPrompt
                .filter(version -> projectId.equals(version.projectId())
                        && selection.evaluatorCode().equals(
                        version.evaluatorCode()
                ))
                .map(version -> promptBinding(version, definition))
                .switchIfEmpty(Mono.defer(
                        PushEvaluatorVersionBindingResolver::missingVersion
                ));
    }

    private static EvaluatorVersionBinding promptBinding(
            StoredEvaluatorPromptVersion version,
            StoredEvaluatorDefinition definition
    ) {
        return new EvaluatorVersionBinding(
                version.evaluatorVersionId(),
                version.version(),
                version.promptDigest(),
                version.modelBinding(),
                definition == null ? null : definition.familyCode(),
                definition == null
                        ? null : definition.definitionRevision()
        );
    }

    private static <T> Mono<T> missingVersion() {
        return Mono.error(new PushQualityFailure(
                PushQualityFailure.FailureKind.CONFLICT,
                "PUSH_EVALUATOR_VERSION_BINDING_UNAVAILABLE"
        ));
    }

    private static void requireAvailableForNewBinding(
            List<EvaluatorSelection> selections,
            Map<String, StoredEvaluatorDefinition> definitions
    ) {
        List<StoredEvaluatorDefinition> selectedDefinitions = selections
                .stream()
                .map(EvaluatorSelection::evaluatorCode)
                .map(definitions::get)
                .toList();
        if (selectedDefinitions.stream().anyMatch(Objects::isNull)) {
            throw new PushQualityFailure(
                    PushQualityFailure.FailureKind.CONFLICT,
                    "PUSH_EVALUATOR_DEFINITION_BINDING_UNAVAILABLE"
            );
        }
        if (selectedDefinitions.stream()
                .map(StoredEvaluatorDefinition::lifecycleState)
                .anyMatch(LifecycleState.ARCHIVED::equals)) {
            throw new PushQualityFailure(
                    PushQualityFailure.FailureKind.CONFLICT,
                    "PUSH_EVALUATOR_ARCHIVED"
            );
        }
        if (selectedDefinitions.stream()
                .map(StoredEvaluatorDefinition::lifecycleState)
                .anyMatch(state -> state != LifecycleState.ACTIVE)) {
            throw new PushQualityFailure(
                    PushQualityFailure.FailureKind.CONFLICT,
                    "PUSH_EVALUATOR_DEFINITION_NOT_ACTIVE"
            );
        }
    }
}
