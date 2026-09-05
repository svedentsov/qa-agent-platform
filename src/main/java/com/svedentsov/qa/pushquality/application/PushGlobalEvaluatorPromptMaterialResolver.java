package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.application.PushSemanticPromptEnvelopeFactory.ProfileTaskInstruction;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.ModelBinding;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.ModelBindingMode;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.ModelConfiguration;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.RuntimeConfiguration;
import com.svedentsov.qa.pushquality.domain.PushGlobalEvaluatorContracts.GlobalEvaluatorExample;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

import static com.svedentsov.qa.pushquality.domain.PushProfilePromptContracts.MODEL_BINDING_VERSION;
import static com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts.SemanticTaskType.CONFIGURABLE_EVALUATOR_EXECUTE;

/** Reads prompt material only from an exact global evaluator version. */
@Component
public final class PushGlobalEvaluatorPromptMaterialResolver {

    private final PushGlobalEvaluatorPort evaluators;
    private final PushEvaluatorPromptCompiler compiler;

    public PushGlobalEvaluatorPromptMaterialResolver(
        PushGlobalEvaluatorPort evaluators,
        PushEvaluatorPromptCompiler compiler
    ) {
        this.evaluators = Objects.requireNonNull(evaluators, "evaluators");
        this.compiler = Objects.requireNonNull(compiler, "compiler");
    }

    public Mono<ResolvedEvaluatorPrompt> resolve(
        String evaluatorCode,
        UUID evaluatorVersionId
    ) {
        String code = com.svedentsov.qa.pushquality.domain
            .PushEvaluatorPromptContracts.evaluatorCode(evaluatorCode);
        Objects.requireNonNull(evaluatorVersionId, "evaluatorVersionId");
        return evaluators.findVersion(code, evaluatorVersionId)
            .filter(version -> code.equals(
                version.definition().evaluatorCode()
            ))
            .switchIfEmpty(Mono.error(new PushQualityFailure(
                PushQualityFailure.FailureKind.NOT_FOUND,
                "PUSH_GLOBAL_EVALUATOR_VERSION_NOT_FOUND"
            )))
            .map(version -> {
                byte[] encoded = compiler.encode(version.compiledPrompt());
                try {
                    if (!compiler.digest(encoded).equals(
                        version.promptDigest()
                    )) {
                        throw new IllegalStateException(
                            "Global evaluator prompt digest mismatch"
                        );
                    }
                } finally {
                    Arrays.fill(encoded, (byte) 0);
                }
                ModelBinding modelBinding = new ModelBinding(
                    ModelBindingMode.PROJECT_DEFAULT,
                    null,
                    MODEL_BINDING_VERSION
                );
                return new ResolvedEvaluatorPrompt(
                    code,
                    version.versionId(),
                    version.version(),
                    version.promptDigest(),
                    modelBinding,
                    version.modelConfiguration(),
                    version.runtimeConfiguration(),
                    version.content().examples().stream()
                        .filter(GlobalEvaluatorExample::exactDecisionBoundary)
                        .toList(),
                    new ProfileTaskInstruction(
                        CONFIGURABLE_EVALUATOR_EXECUTE,
                        "global-evaluator-version:" + version.versionId()
                            + ":" + version.version(),
                        version.compiledPrompt(),
                        null,
                        version.promptDigest(),
                        version.modelConfiguration()
                    )
                );
            });
    }

    /** Exact immutable material resolved from the single global chain. */
    public record ResolvedEvaluatorPrompt(
        String evaluatorCode,
        UUID evaluatorVersionId,
        int evaluatorVersion,
        String promptDigest,
        ModelBinding modelBinding,
        ModelConfiguration modelConfiguration,
        RuntimeConfiguration runtimeConfiguration,
        List<GlobalEvaluatorExample> exactDecisionBoundaries,
        ProfileTaskInstruction instruction
    ) {
        public ResolvedEvaluatorPrompt {
            Objects.requireNonNull(evaluatorVersionId, "evaluatorVersionId");
            if (evaluatorVersion < 1) {
                throw new IllegalArgumentException(
                    "Evaluator version must be positive"
                );
            }
            Objects.requireNonNull(modelBinding, "modelBinding");
            Objects.requireNonNull(modelConfiguration, "modelConfiguration");
            Objects.requireNonNull(runtimeConfiguration, "runtimeConfiguration");
            exactDecisionBoundaries = List.copyOf(Objects.requireNonNull(
                exactDecisionBoundaries,
                "exactDecisionBoundaries"
            ));
            Objects.requireNonNull(instruction, "instruction");
        }

        public ResolvedEvaluatorPrompt(
            String evaluatorCode,
            UUID evaluatorVersionId,
            int evaluatorVersion,
            String promptDigest,
            ModelBinding modelBinding,
            ModelConfiguration modelConfiguration,
            RuntimeConfiguration runtimeConfiguration,
            ProfileTaskInstruction instruction
        ) {
            this(
                evaluatorCode,
                evaluatorVersionId,
                evaluatorVersion,
                promptDigest,
                modelBinding,
                modelConfiguration,
                runtimeConfiguration,
                List.of(),
                instruction
            );
        }

        public ResolvedEvaluatorPrompt(
            String evaluatorCode,
            UUID evaluatorVersionId,
            int evaluatorVersion,
            String promptDigest,
            ModelBinding modelBinding,
            ModelConfiguration modelConfiguration,
            ProfileTaskInstruction instruction
        ) {
            this(
                evaluatorCode,
                evaluatorVersionId,
                evaluatorVersion,
                promptDigest,
                modelBinding,
                modelConfiguration,
                RuntimeConfiguration.DEFAULT_LLM,
                List.of(),
                instruction
            );
        }

        public ResolvedEvaluatorPrompt(
            String evaluatorCode,
            UUID evaluatorVersionId,
            int evaluatorVersion,
            String promptDigest,
            ModelBinding modelBinding,
            ProfileTaskInstruction instruction
        ) {
            this(
                evaluatorCode,
                evaluatorVersionId,
                evaluatorVersion,
                promptDigest,
                modelBinding,
                instruction == null
                    ? ModelConfiguration.DEFAULT
                    : instruction.modelConfiguration(),
                RuntimeConfiguration.DEFAULT_LLM,
                List.of(),
                instruction
            );
        }
    }
}
