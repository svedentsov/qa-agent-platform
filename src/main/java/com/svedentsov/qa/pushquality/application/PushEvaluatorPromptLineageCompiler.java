package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.application.PushEvaluatorPromptMaterialResolver
        .ResolvedEvaluatorPrompt;
import com.svedentsov.qa.pushquality.application.PushSemanticPromptEnvelopeFactory
        .ProfileTaskInstruction;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorProfileContracts
        .EvaluatorBinding;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorProfileContracts
        .Publication;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorProfileContracts
        .EvaluatorPromptLineage;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts
        .ExecutionMechanism;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts
        .ModelConfiguration;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

import static com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts
        .SemanticTaskType.CONFIGURABLE_EVALUATOR_EXECUTE;

/**
 * Materializes the raw prompt only from evaluator-owned versions and freezes a
 * raw-text-free lineage in an evaluator publication. Each evaluator is resolved
 * and executed independently; this class never produces a combined prompt.
 */
@Component
public final class PushEvaluatorPromptLineageCompiler {

    private final PushEvaluatorPromptMaterialResolver prompts;

    @org.springframework.beans.factory.annotation.Autowired
    public PushEvaluatorPromptLineageCompiler(
            PushEvaluatorPromptMaterialResolver prompts
    ) {
        this.prompts = Objects.requireNonNull(prompts, "prompts");
    }

    /** Captures the exact prompt material identity for a publication. */
    public Mono<EvaluatorPromptLineage> capture(
            UUID projectId,
            List<EvaluatorBinding> bindings
    ) {
        return compile(projectId, bindings)
                .map(Compiled::lineage);
    }

    /**
     * Resolves the prompt and model settings of one exact evaluator call.
     * Evaluators are executed separately, therefore a runtime call never
     * inherits the prompt or model settings of another evaluator.
     */
    public Mono<ProfileTaskInstruction> resolveEvaluator(
            UUID projectId,
            Publication publication,
            String evaluatorCode
    ) {
        Publication required = Objects.requireNonNull(
                publication,
                "publication"
        );
        String code = Objects.requireNonNull(
                evaluatorCode,
                "evaluatorCode"
        ).trim().toUpperCase(java.util.Locale.ROOT);
        EvaluatorPromptLineage expected = required
                .runtimeConfiguration() == null
                ? null
                : required.runtimeConfiguration()
                .evaluatorPromptLineage();
        if (expected == null) {
            return Mono.error(new IllegalStateException(
                    "Evaluator prompt lineage is unavailable"
            ));
        }
        return compile(projectId, required.bindings())
                .flatMap(compiled -> {
                    if (!expected.equals(compiled.lineage())) {
                        return Mono.error(new IllegalStateException(
                                "Evaluator prompt lineage changed"
                        ));
                    }
                    return compiled.resolved().stream()
                            .filter(value -> value.binding().evaluatorCode()
                                    .equals(code))
                            .findFirst()
                            .map(PushEvaluatorPromptLineageCompiler
                                    ::mappedInstruction)
                            .map(Mono::just)
                            .orElseGet(() -> Mono.error(
                                    new IllegalStateException(
                                            "Exact evaluator prompt is unavailable"
                                    )
                            ));
                });
    }

    private Mono<Compiled> compile(
            UUID projectId,
            List<EvaluatorBinding> bindings
    ) {
        UUID project = Objects.requireNonNull(projectId, "projectId");
        List<EvaluatorBinding> configurable = configurableBindings(bindings);
        if (configurable.isEmpty()) {
            return Mono.empty();
        }
        return Flux.fromIterable(configurable)
                .concatMap(binding -> prompts.resolve(
                                project,
                                binding.evaluatorCode(),
                                binding.evaluatorVersionId()
                        )
                        .map(resolved -> new ResolvedBinding(
                                binding,
                                exact(binding, resolved)
                        )))
                .collectList()
                .map(resolved -> {
                    List<ResolvedBinding> modelBacked = resolved.stream()
                            .filter(value -> value.prompt()
                                    .runtimeConfiguration().mechanism()
                                    == ExecutionMechanism.LLM)
                            .toList();
                    if (modelBacked.isEmpty()) {
                        return new Compiled(
                                EvaluatorPromptLineage.noSemanticMaterial(
                                        configurable
                                ),
                                List.of()
                        );
                    }
                    return compiled(configurable, modelBacked);
                });
    }

    private static List<EvaluatorBinding> configurableBindings(
            List<EvaluatorBinding> bindings
    ) {
        return List.copyOf(Objects.requireNonNull(bindings, "bindings"))
                .stream()
                .filter(binding -> binding.taskType()
                        == CONFIGURABLE_EVALUATOR_EXECUTE)
                .sorted(Comparator.comparing(EvaluatorBinding::evaluatorCode))
                .toList();
    }

    private static ResolvedEvaluatorPrompt exact(
            EvaluatorBinding binding,
            ResolvedEvaluatorPrompt resolved
    ) {
        ResolvedEvaluatorPrompt value = Objects.requireNonNull(
                resolved,
                "resolved"
        );
        if (!binding.evaluatorCode().equals(value.evaluatorCode())
                || !binding.evaluatorVersionId().equals(
                value.evaluatorVersionId())
                || binding.evaluatorVersion() != value.evaluatorVersion()) {
            throw new IllegalStateException(
                "Evaluator prompt version changed"
            );
        }
        return value;
    }

    private static Compiled compiled(
            List<EvaluatorBinding> bindings,
            List<ResolvedBinding> resolved
    ) {
        String lineageDigest = lineageDigest(resolved);
        EvaluatorPromptLineage lineage =
                EvaluatorPromptLineage.materialized(
                        bindings,
                        lineageDigest
                );
        return new Compiled(
                lineage,
                resolved
        );
    }

    private static String lineageDigest(List<ResolvedBinding> prompts) {
        if (prompts.size() == 1) {
            return prompts.getFirst().prompt().promptDigest();
        }
        String canonical = prompts.stream()
                .map(value -> {
                    ProfileTaskInstruction instruction = mappedInstruction(
                            value
                    );
                    ModelConfiguration model = instruction
                            .modelConfiguration();
                    return value.binding().evaluatorCode() + '\n'
                            + value.binding().evaluatorVersionId() + '\n'
                            + value.binding().evaluatorVersion() + '\n'
                            + value.prompt().promptDigest() + '\n'
                            + instruction.promptDigest() + '\n'
                            + model.temperature().toPlainString() + '\n'
                            + model.maxOutputTokens();
                })
                .collect(java.util.stream.Collectors.joining("\n---\n"));
        return PushSemanticPromptEnvelopeFactory.rawSha256(canonical);
    }

    private static ProfileTaskInstruction mappedInstruction(
            ResolvedBinding resolved
    ) {
        return resolved.prompt().instruction();
    }

    private record Compiled(
            EvaluatorPromptLineage lineage,
            List<ResolvedBinding> resolved
    ) {
        private Compiled {
            resolved = List.copyOf(resolved);
        }
    }

    private record ResolvedBinding(
            EvaluatorBinding binding,
            ResolvedEvaluatorPrompt prompt
    ) {
    }
}
