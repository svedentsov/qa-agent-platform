package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.application.PushEvaluatorPromptMaterialResolver.ResolvedEvaluatorPrompt;
import com.svedentsov.qa.pushquality.application.PushSemanticPromptEnvelopeFactory.ProfileTaskInstruction;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.ModelBinding;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.ModelBindingMode;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.Arrays;
import java.util.Objects;
import java.util.UUID;

import static com.svedentsov.qa.pushquality.domain.PushProfilePromptContracts.MODEL_BINDING_VERSION;
import static com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts.SemanticTaskType.CONFIGURABLE_EVALUATOR_EXECUTE;

/** Reads prompt material only from an exact global evaluator version. */
@Component
public final class PushGlobalEvaluatorPromptMaterialResolver {

    private final PushEvaluatorTemplatePort evaluators;
    private final PushEvaluatorPromptCompiler compiler;

    public PushGlobalEvaluatorPromptMaterialResolver(
        PushEvaluatorTemplatePort evaluators,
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
}
