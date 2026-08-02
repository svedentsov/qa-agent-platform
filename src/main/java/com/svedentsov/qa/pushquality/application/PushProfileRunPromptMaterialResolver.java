package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.application.PushSemanticPromptEnvelopeFactory
        .ProfileTaskInstruction;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.Optional;
import java.util.Objects;

/** Resolves one exact run-bound prompt without exposing raw text to metadata. */
@Component
public final class PushProfileRunPromptMaterialResolver {

    private final PushProfileRunPromptPort runs;
    private final PushProfilePromptMaterialResolver materials;

    public PushProfileRunPromptMaterialResolver(
            PushProfileRunPromptPort runs,
            PushProfilePromptMaterialResolver materials
    ) {
        this.runs = Objects.requireNonNull(runs, "runs");
        this.materials = Objects.requireNonNull(materials, "materials");
    }

    public Mono<ProfileTaskInstruction> resolve(
            PushSemanticBatchAccess access
    ) {
        return resolveOptional(access)
                .flatMap(instruction -> instruction
                        .map(Mono::just)
                        .orElseGet(Mono::empty));
    }

    /**
     * Resolves an exact replay binding while preserving the distinction
     * between an intentional legacy built-in prompt and missing lineage.
     */
    public Mono<Optional<ProfileTaskInstruction>> resolveOptional(
            PushSemanticBatchAccess access
    ) {
        PushSemanticBatchAccess required = Objects.requireNonNull(
                access,
                "access"
        );
        return runs.find(
                        required.projectId(),
                        required.runId(),
                        required.taskType(),
                        required.configFingerprint()
                )
                .switchIfEmpty(Mono.error(new IllegalStateException(
                        "Exact run prompt lineage is unavailable"
                )))
                .flatMap(selection -> {
                    if (!selection.managedProfile()) {
                        return Mono.just(Optional.empty());
                    }
                    return materials.resolve(
                                    required.projectId(),
                                    selection.prompt()
                            )
                            .switchIfEmpty(Mono.error(
                                    new IllegalStateException(
                                            "Exact profile prompt material "
                                                    + "is unavailable"
                                    )
                            ))
                            .map(Optional::of);
                });
    }
}
