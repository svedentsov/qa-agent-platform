package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.application.PushSemanticPromptEnvelopeFactory.ProfileTaskInstruction;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.Objects;
import java.util.Optional;

import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts.ConfigurableEvaluatorTaskInput;

import static com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts.SemanticTaskType.CONFIGURABLE_EVALUATOR_EXECUTE;

/**
 * Resolves one exact run-bound prompt without exposing raw text to metadata.
 */
@Component
public final class PushProfileRunPromptMaterialResolver {

    private final PushProfileRunPromptPort runs;
    private final PushEvaluatorPromptLineageCompiler
        evaluatorMaterialsByPublication;
    private final PushGlobalEvaluatorPromptMaterialResolver evaluatorMaterials;

    @org.springframework.beans.factory.annotation.Autowired
    public PushProfileRunPromptMaterialResolver(
        PushProfileRunPromptPort runs,
        PushEvaluatorPromptLineageCompiler
            evaluatorMaterialsByPublication,
        PushGlobalEvaluatorPromptMaterialResolver evaluatorMaterials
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

    /**
     * Resolves one evaluator-owned prompt after the private batch is read.
     */
    public Mono<ProfileTaskInstruction> resolve(
        PushSemanticBatchAccess access,
        PrivateSemanticBatch batch
    ) {
        Objects.requireNonNull(batch, "batch");
        return resolveOptional(access, configurableInput(batch))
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

    /**
     * Resolves the exact prompt of the one evaluator stored in this batch.
     */
    public Mono<Optional<ProfileTaskInstruction>> resolveOptional(
        PushSemanticBatchAccess access,
        PrivateSemanticBatch batch
    ) {
        Objects.requireNonNull(batch, "batch");
        return resolveOptional(access, configurableInput(batch));
    }

    private Mono<Optional<ProfileTaskInstruction>> resolveOptional(
        PushSemanticBatchAccess access,
        String evaluatorCode
    ) {
        return resolveOptional(access, evaluatorCode, null);
    }

    private Mono<Optional<ProfileTaskInstruction>> resolveOptional(
        PushSemanticBatchAccess access,
        ConfigurableEvaluatorTaskInput evaluatorInput
    ) {
        String evaluatorCode = evaluatorInput != null
            && evaluatorInput.items().size() == 1
            ? evaluatorInput.items().getFirst().ruleCode().name()
            : null;
        return resolveOptional(access, evaluatorCode, evaluatorInput);
    }

    private Mono<Optional<ProfileTaskInstruction>> resolveOptional(
        PushSemanticBatchAccess access,
        String evaluatorCode,
        ConfigurableEvaluatorTaskInput evaluatorInput
    ) {
        PushSemanticBatchAccess required = Objects.requireNonNull(
            access,
            "access"
        );
        return runs.findSource(
                required.projectId(),
                required.runId(),
                required.taskType(),
                required.configFingerprint()
            )
            .switchIfEmpty(Mono.error(new IllegalStateException(
                "Exact run prompt lineage is unavailable"
            )))
            .flatMap(source -> {
                source.requireAccess(required);
                Mono<ProfileTaskInstruction> resolved = source.diagnostic() == null ? instruction(
                    required,
                    source.publication(),
                    evaluatorCode,
                    evaluatorInput
                ) : diagnosticInstruction(source.diagnostic(), evaluatorInput);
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

    private Mono<ProfileTaskInstruction> diagnosticInstruction(PushEvaluatorTestRuntimeSnapshot runtime,
        ConfigurableEvaluatorTaskInput input) {
        var binding = runtime.material().bindings().getFirst();
        if (input == null || input.items().size() != 1
            || !input.items().getFirst().ruleCode().name().equals(binding.evaluatorCode())
            || !input.evaluatorGroup().name().equals(binding.familyCode())
            || !input.evaluatorVersion().equals("evaluator-version:" + binding.evaluatorVersionId() + ":" + binding.evaluatorVersion())
            || !input.runtimeConfiguration().equals(binding.executionConfiguration())
            || runtime.dependencies().inference() == null) {
            return Mono.error(new IllegalStateException("Exact diagnostic evaluator input is unavailable"));
        }
        return evaluatorMaterialsByPublication.resolveInstruction(runtime.projectId(), runtime.material(), binding.evaluatorCode())
            .filter(instruction -> matchesFrozenDiagnosticInference(
                runtime.dependencies().inference(),
                instruction
            ))
            .switchIfEmpty(Mono.error(new IllegalStateException("Frozen diagnostic inference changed")));
    }

    private static boolean matchesFrozenDiagnosticInference(
        PushSemanticResolvedInferenceManifest.Manifest frozen,
        ProfileTaskInstruction instruction
    ) {
        if (frozen.taskType() != CONFIGURABLE_EVALUATOR_EXECUTE) {
            return false;
        }
        return frozen.maxOutputTokens() == PushSemanticTaskRuntimePolicy
            .outputTokens(CONFIGURABLE_EVALUATOR_EXECUTE,
                instruction.modelConfiguration())
            && frozen.options().equals(PushSemanticTaskRuntimePolicy
                .runtimeOptions(CONFIGURABLE_EVALUATOR_EXECUTE,
                    instruction.modelConfiguration()));
    }

    private Mono<ProfileTaskInstruction> instruction(
        PushSemanticBatchAccess access,
        com.svedentsov.qa.pushquality.domain.PushEvaluatorProfileContracts
            .Publication publication,
        String evaluatorCode,
        ConfigurableEvaluatorTaskInput evaluatorInput
    ) {
        if (access.taskType() == CONFIGURABLE_EVALUATOR_EXECUTE) {
            return configurableEvaluatorInstruction(
                access,
                publication,
                evaluatorCode,
                evaluatorInput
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
                binding.evaluatorCode(),
                binding.evaluatorVersionId()
            )
            .map(PushGlobalEvaluatorPromptMaterialResolver
                .ResolvedEvaluatorPrompt::instruction);
    }

    private Mono<ProfileTaskInstruction> configurableEvaluatorInstruction(
        PushSemanticBatchAccess access,
        com.svedentsov.qa.pushquality.domain.PushEvaluatorProfileContracts
            .Publication publication,
        String evaluatorCode,
        ConfigurableEvaluatorTaskInput evaluatorInput
    ) {
        if (evaluatorInput != null && evaluatorInput.items().size() > 1) {
            return evaluatorMaterialsByPublication.resolveEvaluatorSet(
                access.projectId(),
                publication,
                evaluatorInput
            );
        }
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

    private static ConfigurableEvaluatorTaskInput configurableInput(
        PrivateSemanticBatch batch
    ) {
        if (!(batch.taskInput()
            instanceof ConfigurableEvaluatorTaskInput input)) {
            return null;
        }
        if (input.items().size() > 1
            && !input.evaluatorVersion().matches(
                "evaluator-set:[0-9a-f]{64}"
            )) {
            throw new IllegalArgumentException(
                "Shared evaluator batch identity is invalid"
            );
        }
        return input;
    }
}
