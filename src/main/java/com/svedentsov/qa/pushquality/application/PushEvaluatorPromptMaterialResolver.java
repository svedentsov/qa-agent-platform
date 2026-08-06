package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.application.PushSemanticPromptEnvelopeFactory
        .ProfileTaskInstruction;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts
        .ModelBinding;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts
        .ModelConfiguration;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts
        .RuntimeConfiguration;
import com.svedentsov.qa.pushquality.domain.PushProfilePromptContracts
        .PromptProtection;
import com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts
        .SemanticTaskType;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.Arrays;
import java.util.Objects;
import java.util.UUID;

/** Reads only an exact evaluator prompt version stored for the project. */
@Component
public final class PushEvaluatorPromptMaterialResolver {

    private final PushEvaluatorPromptVersionPort versions;
    private final PushEvaluatorPromptArtifactPort artifacts;
    private final PushEvaluatorPromptCompiler compiler;

    public PushEvaluatorPromptMaterialResolver(
            PushEvaluatorPromptVersionPort versions,
            PushEvaluatorPromptArtifactPort artifacts,
            PushEvaluatorPromptCompiler compiler
    ) {
        this.versions = Objects.requireNonNull(versions, "versions");
        this.artifacts = Objects.requireNonNull(artifacts, "artifacts");
        this.compiler = Objects.requireNonNull(compiler, "compiler");
    }

    public Mono<ResolvedEvaluatorPrompt> resolve(
            UUID projectId,
            String evaluatorCode,
            UUID evaluatorVersionId
    ) {
        Objects.requireNonNull(projectId, "projectId");
        String code = com.svedentsov.qa.pushquality.domain
                .PushEvaluatorPromptContracts.evaluatorCode(evaluatorCode);
        Objects.requireNonNull(evaluatorVersionId, "evaluatorVersionId");
        return Mono.zip(
                        versions.findVersion(
                                projectId,
                                code,
                                evaluatorVersionId
                        ),
                        versions.findDefinition(projectId, code)
                )
                .switchIfEmpty(missingVersion())
                .flatMap(result -> read(
                        result.getT1(),
                        result.getT2().taskType()
                ));
    }

    private Mono<ResolvedEvaluatorPrompt> read(
            PushEvaluatorPromptVersionPort.StoredEvaluatorPromptVersion version,
            SemanticTaskType taskType
    ) {
        PromptProtection supported = compiler.protection(taskType);
        if (!PushEvaluatorPromptProtectionCompatibility.canRead(
                version.protection(),
                supported
        )) {
            return Mono.error(new PushQualityFailure(
                    PushQualityFailure.FailureKind.CONFLICT,
                    "PUSH_EVALUATOR_PROMPT_COMPILER_UNAVAILABLE"
            ));
        }
        return artifacts.read(version.coordinate(), version.storedArtifact())
                .map(plaintext -> {
                    try {
                        if (!compiler.digest(plaintext).equals(
                                version.promptDigest()
                        )) {
                            throw new IllegalStateException(
                                    "Evaluator prompt digest mismatch"
                            );
                        }
                        String prompt = compiler.decode(plaintext);
                        return new ResolvedEvaluatorPrompt(
                                version.evaluatorCode(),
                                version.evaluatorVersionId(),
                                version.version(),
                                version.promptDigest(),
                                version.modelBinding(),
                                version.modelConfiguration(),
                                version.runtimeConfiguration(),
                                new ProfileTaskInstruction(
                                        taskType,
                                        "evaluator-version:"
                                                + version.evaluatorVersionId()
                                                + ":" + version.version(),
                                        prompt,
                                        null,
                                        version.promptDigest(),
                                        version.modelConfiguration()
                                )
                        );
                    } finally {
                        Arrays.fill(plaintext, (byte) 0);
                    }
                });
    }

    private static <T> Mono<T> missingVersion() {
        return Mono.error(new PushQualityFailure(
                PushQualityFailure.FailureKind.NOT_FOUND,
                "PUSH_EVALUATOR_VERSION_NOT_FOUND"
        ));
    }

    public record ResolvedEvaluatorPrompt(
            String evaluatorCode,
            UUID evaluatorVersionId,
            int evaluatorVersion,
            String promptDigest,
            ModelBinding modelBinding,
            ModelConfiguration modelConfiguration,
            RuntimeConfiguration runtimeConfiguration,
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
            Objects.requireNonNull(instruction, "instruction");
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
                    instruction
            );
        }
    }
}
