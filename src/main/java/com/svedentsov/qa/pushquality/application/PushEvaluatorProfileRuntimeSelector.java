package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.application.PushEvaluatorProfilePublicationPort.StoredPublication;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorDefinitionContracts.LifecycleState;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.ExecutionMechanism;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.ScoreScale;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Resolves the selected immutable evaluator publication.
 *
 * <p>The selector intentionally uses only evaluator default/publication lineage. A
 * publication without its complete runtime configuration is never eligible
 * for a new run.</p>
 */
@Component
public final class PushEvaluatorProfileRuntimeSelector {

    private final PushEvaluatorProfilePublicationPort publications;
    private final PushEvaluatorProfileDefaultPort defaults;
    private final PushEvaluatorDefinitionPort definitions;

    public PushEvaluatorProfileRuntimeSelector(
        PushEvaluatorProfilePublicationPort publications,
        PushEvaluatorProfileDefaultPort defaults,
        PushEvaluatorDefinitionPort definitions
    ) {
        this.publications = Objects.requireNonNull(
            publications,
            "publications"
        );
        this.defaults = Objects.requireNonNull(defaults, "defaults");
        this.definitions = Objects.requireNonNull(definitions, "definitions");
    }

    public Mono<StoredPublication> selected(
        UUID projectId,
        UUID requestedProfileId
    ) {
        Objects.requireNonNull(projectId, "projectId");
        Objects.requireNonNull(requestedProfileId, "requestedProfileId");
        return defaults.findLatest(projectId)
            .flatMap(event -> publications.findById(
                projectId,
                event.publicationId()
            ))
            .filter(stored -> requestedProfileId.equals(
                stored.publication().profileId()
            ))
            .filter(PushEvaluatorProfileRuntimeSelector::numericV2ForNewRun)
            .flatMap(this::requireActiveDefinitions);
    }

    /**
     * Returns the sole eligible evaluator default for a new operational run.
     */
    public Mono<StoredPublication> selectedDefault(UUID projectId) {
        Objects.requireNonNull(projectId, "projectId");
        return defaults.findLatest(projectId)
            .flatMap(event -> publications.findById(
                projectId,
                event.publicationId()
            ))
            .filter(PushEvaluatorProfileRuntimeSelector::numericV2ForNewRun)
            .flatMap(this::requireActiveDefinitions);
    }

    private static boolean numericV2ForNewRun(StoredPublication stored) {
        return stored.publication().bindings().stream().allMatch(binding -> {
            var runtime = binding.executionConfiguration();
            if (runtime.mechanism() != ExecutionMechanism.LLM) {
                return true;
            }
            var scale = runtime.output().scoreScale();
            return runtime.output().numeric()
                && scale != null
                && ScoreScale.CURRENT_VERSION.equals(scale.scaleVersion())
                && scale.mode() != null;
        });
    }

    private Mono<StoredPublication> requireActiveDefinitions(
        StoredPublication stored
    ) {
        if (!stored.publication().hasStandaloneRuntimeConfiguration()
            || stored.publication().bindings().isEmpty()) {
            return Mono.empty();
        }
        UUID projectId = stored.publication().projectId();
        Set<String> requiredCodes = stored.publication().bindings().stream()
            .map(binding -> binding.evaluatorCode())
            .collect(Collectors.toUnmodifiableSet());
        return definitions.findAll(projectId)
            .filter(definition -> definition.lifecycleState()
                == LifecycleState.ACTIVE)
            .map(definition -> definition.evaluatorCode())
            .filter(requiredCodes::contains)
            .distinct()
            .count()
            .flatMap(activeCount -> activeCount == requiredCodes.size()
                ? Mono.just(stored)
                : Mono.empty());
    }
}
