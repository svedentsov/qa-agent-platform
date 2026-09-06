package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.domain.PushEvaluatorProfileContracts.EvaluatorBinding;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.Objects;
import java.util.UUID;

/** Admission-time dependencies only; not proof of actual execution or independent approval. */
@Component
public final class PushEvaluatorControlDependencyCapture {
    private final PushGlobalEvaluatorPort versions;
    private final PushEvaluatorSavedVersionMaterialFactory materials;
    private final PushEvaluatorTestDependencyResolver dependencies;

    public PushEvaluatorControlDependencyCapture(PushGlobalEvaluatorPort versions,
        PushEvaluatorSavedVersionMaterialFactory materials, PushEvaluatorTestDependencyResolver dependencies) {
        this.versions = Objects.requireNonNull(versions);
        this.materials = Objects.requireNonNull(materials);
        this.dependencies = Objects.requireNonNull(dependencies);
    }

    /** Caller must authorize the project and validate the independent-control receipt first. */
    public Mono<PushEvaluatorTestDependencies> capture(UUID projectId, EvaluatorBinding binding) {
        return Mono.defer(() -> versions.findVersion(binding.evaluatorCode(), binding.evaluatorVersionId())
            .switchIfEmpty(Mono.error(new IllegalStateException("CONTROL_EXACT_VERSION_UNAVAILABLE")))
            .flatMap(version -> materials.freezeExecutionBinding(projectId, version, binding)
                .flatMap(material -> dependencies.capture(material, version)
                    .doOnNext(snapshot -> snapshot.requireMaterial(material)))))
            .switchIfEmpty(Mono.error(new IllegalStateException("CONTROL_DEPENDENCIES_UNAVAILABLE")));
    }

    /** Rechecks admitted material and runtime facts without resolving mutable project settings. */
    public Mono<Void> verifyFrozen(UUID projectId, EvaluatorBinding binding, PushEvaluatorTestDependencies frozen) {
        Objects.requireNonNull(frozen, "frozen");
        return Mono.defer(() -> versions.findVersion(binding.evaluatorCode(), binding.evaluatorVersionId())
            .switchIfEmpty(Mono.error(new IllegalStateException("CONTROL_EXACT_VERSION_UNAVAILABLE")))
            .flatMap(version -> materials.freezeExecutionBinding(projectId, version, binding)
                .flatMap(material -> dependencies.verifyFrozen(material, version, frozen))));
    }

    public Mono<PushEvaluatorTestDependencies> observeFrozenForRecovery(UUID projectId, EvaluatorBinding binding,
        PushEvaluatorTestDependencies frozen) {
        Objects.requireNonNull(frozen, "frozen");
        return versions.findVersion(binding.evaluatorCode(), binding.evaluatorVersionId())
            .switchIfEmpty(Mono.error(new IllegalStateException("CONTROL_EXACT_VERSION_UNAVAILABLE")))
            .flatMap(version -> materials.freezeExecutionBinding(projectId, version, binding)
                .flatMap(material -> dependencies.observeFrozenForRecovery(material, version, frozen)));
    }
}
