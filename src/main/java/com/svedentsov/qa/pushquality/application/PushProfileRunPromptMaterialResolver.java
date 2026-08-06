package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.application.PushSemanticPromptEnvelopeFactory
        .ProfileTaskInstruction;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.Objects;
import java.util.Optional;

import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts
        .ConfigurableEvaluatorTaskInput;

import static com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts
        .SemanticTaskType.CONFIGURABLE_EVALUATOR_EXECUTE;

/** Resolves one exact run-bound prompt without exposing raw text to metadata. */
@Component
public final class PushProfileRunPromptMaterialResolver {

    private final PushProfileRunPromptPort runs;
    private final PushEvaluatorPromptLineageCompiler
            evaluatorMaterialsByPublication;
    private final PushEvaluatorPromptMaterialResolver evaluatorMaterials;

    @org.springframework.beans.factory.annotation.Autowired
    public PushProfileRunPromptMaterialResolver(
            PushProfileRunPromptPort runs,
            PushEvaluatorPromptLineageCompiler
                    evaluatorMaterialsByPublication,
            PushEvaluatorPromptMaterialResolver evaluatorMaterials
    ) {
        this.runs = Objects.requireNonNull(runs, "runs");
        this.evaluatorMaterialsByPublication = Objects.requireNonNull(
                evaluatorMaterialsByPublication,
                "evaluatorMaterialsByPublication"
        );
        this.evaluatorMaterials = Objects.requireNonNull(
                evaluatorMaterials, "evaluatorMaterials"
        );
    }

    public Mono<ProfileTaskInstruction> resolve(
            PushSemanticBatchAccess access
    ) {
        return resolveOptional(access)
                .flatMap(instruction -> instruction
                        .map(Mono::just)
                        .orElseGet(Mono::empty));
    }

    /** Resolves one evaluator-owned prompt after the private batch is read. */
    public Mono<ProfileTaskInstruction> resolve(
            PushSemanticBatchAccess access,
            PrivateSemanticBatch batch
    ) {
        Objects.requireNonNull(batch, "batch");
        String evaluatorCode = evaluatorCode(batch);
        return resolveOptional(access, evaluatorCode)
                .flatMap(instruction -> instruction
                        .map(Mono::just)
                        .orElseGet(Mono::empty));
    }

    /**
     * Resolves an exact evaluator-owned replay binding.
     */
    public Mono<Optional<ProfileTaskInstruction>> resolveOptional(
            PushSemanticBatchAccess access
    ) {
        return resolveOptional(access, (String) null);
    }

    /** Resolves the exact prompt of the one evaluator stored in this batch. */
    public Mono<Optional<ProfileTaskInstruction>> resolveOptional(
            PushSemanticBatchAccess access,
            PrivateSemanticBatch batch
    ) {
        Objects.requireNonNull(batch, "batch");
        return resolveOptional(access, evaluatorCode(batch));
    }

    private Mono<Optional<ProfileTaskInstruction>> resolveOptional(
            PushSemanticBatchAccess access,
            String evaluatorCode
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
                .flatMap(publication -> {
                    Mono<ProfileTaskInstruction> resolved = instruction(
                            required, publication, evaluatorCode
                    );
                    return resolved
                            .switchIfEmpty(Mono.error(
                                    new IllegalStateException(
                                            "Exact profile prompt material "
                                                    + "is unavailable"
                                    )
                            ))
                            .map(Optional::of);
                });
    }

    private Mono<ProfileTaskInstruction> instruction(
            PushSemanticBatchAccess access,
            com.svedentsov.qa.pushquality.domain.PushEvaluatorProfileContracts
                    .Publication publication,
            String evaluatorCode
    ) {
        if (access.taskType() == CONFIGURABLE_EVALUATOR_EXECUTE) {
            return configurableEvaluatorInstruction(
                    access, publication, evaluatorCode
            );
        }
        var matches = publication.bindings().stream()
                .filter(binding -> binding.taskType() == access.taskType())
                .toList();
        if (matches.size() != 1) {
            return Mono.error(new IllegalStateException(
                    "Exact evaluator prompt binding is unavailable"
            ));
        }
        var binding = matches.getFirst();
        return evaluatorMaterials.resolve(
                        access.projectId(),
                        binding.evaluatorCode(),
                        binding.evaluatorVersionId()
                )
                .map(PushEvaluatorPromptMaterialResolver
                        .ResolvedEvaluatorPrompt::instruction);
    }

    private Mono<ProfileTaskInstruction> configurableEvaluatorInstruction(
            PushSemanticBatchAccess access,
            com.svedentsov.qa.pushquality.domain.PushEvaluatorProfileContracts
                    .Publication publication,
            String evaluatorCode
    ) {
        if (evaluatorCode == null) {
            return Mono.error(new IllegalStateException(
                    "Exact evaluator code is required"
            ));
        }
        return evaluatorMaterialsByPublication.resolveEvaluator(
                access.projectId(),
                publication,
                evaluatorCode
        );
    }

    private static String evaluatorCode(PrivateSemanticBatch batch) {
        if (!(batch.taskInput() instanceof ConfigurableEvaluatorTaskInput input)) {
            return null;
        }
        if (input.items().size() != 1) {
            throw new IllegalArgumentException(
                    "One evaluator batch must contain one evaluator"
            );
        }
        return input.items().getFirst().ruleCode().name();
    }
}
