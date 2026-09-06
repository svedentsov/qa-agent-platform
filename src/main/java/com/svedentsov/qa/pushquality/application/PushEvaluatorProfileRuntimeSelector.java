package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.application.PushEvaluatorProfilePublicationPort.StoredPublication;
import com.svedentsov.qa.pushquality.domain.PushGlobalEvaluatorContracts.LifecycleState;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.ExecutionMechanism;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.ScoreScale;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.Objects;
import java.util.UUID;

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
    private final PushGlobalEvaluatorPort globalEvaluators;

    public PushEvaluatorProfileRuntimeSelector(
        PushEvaluatorProfilePublicationPort publications,
        PushEvaluatorProfileDefaultPort defaults,
        PushGlobalEvaluatorPort globalEvaluators
    ) {
        this.publications = Objects.requireNonNull(
            publications,
            "publications"
        );
        this.defaults = Objects.requireNonNull(defaults, "defaults");
        this.globalEvaluators = Objects.requireNonNull(
            globalEvaluators,
            "globalEvaluators"
        );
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

    /**
     * Resolves an explicitly chosen published profile for a terminal-run
     * rescore. Unlike {@link #selectedDefault(UUID)}, this never follows the
     * mutable project default.
     */
    public Mono<StoredPublication> published(
        UUID projectId,
        UUID profileId,
        long profileVersion
    ) {
        Objects.requireNonNull(projectId, "projectId");
        Objects.requireNonNull(profileId, "profileId");
        if (profileVersion < 1) {
            return Mono.empty();
        }
        return publications.findPublished(projectId, profileId, profileVersion)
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
        return Flux.fromIterable(stored.publication().bindings())
            .concatMap(binding -> globalEvaluators.findVersion(
                    binding.evaluatorCode(),
                    binding.evaluatorVersionId()
                )
                .filter(version -> binding.evaluatorCode().equals(
                    version.definition().evaluatorCode()
                ))
                .filter(version -> version.definition().lifecycleState()
                    == LifecycleState.ACTIVE)
            )
            .count()
            .flatMap(activeCount -> activeCount
                == stored.publication().bindings().size()
                ? Mono.just(stored)
                : Mono.empty());
    }
}
