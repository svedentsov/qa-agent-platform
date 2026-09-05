package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.application.PushGlobalEvaluatorPort.StoredGlobalEvaluatorVersion;
import com.svedentsov.qa.pushquality.domain.PushGlobalEvaluatorContracts.LifecycleState;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.ModelBinding;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.ModelBindingMode;
import com.svedentsov.qa.pushquality.domain.PushProfileCatalogContracts.EvaluatorSelection;
import com.svedentsov.qa.pushquality.domain.PushProfileDraftContracts.ProfileDraft;
import com.svedentsov.qa.pushquality.domain.PushProfilePublicationContracts.EvaluatorVersionBinding;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

import static com.svedentsov.qa.pushquality.domain.PushProfilePromptContracts.MODEL_BINDING_VERSION;

/** Resolves exact global evaluator-version pins before profile publication. */
@Service
public final class PushEvaluatorVersionBindingResolver {

    private final PushGlobalEvaluatorPort evaluators;

    public PushEvaluatorVersionBindingResolver(
        PushGlobalEvaluatorPort evaluators
    ) {
        this.evaluators = Objects.requireNonNull(evaluators, "evaluators");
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
        return Flux.fromIterable(selections)
            .concatMap(selection -> binding(selection).map(value ->
                Map.entry(selection.evaluatorCode(), value)))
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
        EvaluatorSelection selection
    ) {
        return evaluators.findVersion(
                selection.evaluatorCode(),
                selection.evaluatorVersionId()
            )
            .filter(version -> selection.evaluatorCode().equals(
                version.definition().evaluatorCode()
            ))
            .flatMap(version -> validate(selection, version))
            .switchIfEmpty(missingVersion());
    }

    private static Mono<EvaluatorVersionBinding> validate(
        EvaluatorSelection selection,
        StoredGlobalEvaluatorVersion version
    ) {
        if (version.definition().lifecycleState()
            != LifecycleState.ACTIVE) {
            return Mono.error(new PushQualityFailure(
                PushQualityFailure.FailureKind.CONFLICT,
                "PUSH_EVALUATOR_DEFINITION_NOT_ACTIVE"
            ));
        }
        PushGlobalEvaluatorBindingConfiguration.bindPublishable(
            version,
            selection.referenceBindings()
        );
        return Mono.just(new EvaluatorVersionBinding(
            version.versionId(),
            version.version(),
            version.promptDigest(),
            new ModelBinding(
                ModelBindingMode.PROJECT_DEFAULT,
                null,
                MODEL_BINDING_VERSION
            ),
            version.definition().familyCode(),
            version.definition().definitionRevision()
        ));
    }

    private static <T> Mono<T> missingVersion() {
        return Mono.error(new PushQualityFailure(
            PushQualityFailure.FailureKind.CONFLICT,
            "PUSH_EVALUATOR_VERSION_BINDING_UNAVAILABLE"
        ));
    }
}
