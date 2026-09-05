package com.svedentsov.qa.pushquality.application;

import com.google.common.cache.Cache;
import com.google.common.cache.CacheBuilder;
import com.svedentsov.qa.pushquality.application.PushGlobalEvaluatorPromptMaterialResolver.ResolvedEvaluatorPrompt;
import com.svedentsov.qa.pushquality.application.PushSemanticPromptEnvelopeFactory.ProfileTaskInstruction;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorProfileContracts.EvaluatorBinding;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorProfileContracts.Publication;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorProfileContracts.EvaluatorPromptLineage;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.ExecutionMechanism;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.ModelConfiguration;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts.ConfigurableEvaluatorItem;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts.ConfigurableEvaluatorTaskInput;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.math.BigDecimal;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

import static com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts.SemanticTaskType.CONFIGURABLE_EVALUATOR_EXECUTE;

/**
 * Materializes the raw prompt only from evaluator-owned versions and freezes a
 * raw-text-free lineage in exact execution material. A shared instruction is
 * emitted only for an exact, compatible subset of immutable bindings.
 */
@Component
public final class PushEvaluatorPromptLineageCompiler {

    private static final String SHARED_CALL_IDENTITY_VERSION =
        "push-configurable-evaluator-shared-call-v1";
    private static final int MAX_CACHED_MATERIALS = 256;

    private final PushGlobalEvaluatorPromptMaterialResolver prompts;
    private final Cache<PushEvaluatorExecutionMaterial, Mono<Compiled>>
        compiledMaterials;

    @org.springframework.beans.factory.annotation.Autowired
    public PushEvaluatorPromptLineageCompiler(
        PushGlobalEvaluatorPromptMaterialResolver prompts
    ) {
        this.prompts = Objects.requireNonNull(prompts, "prompts");
        this.compiledMaterials = CacheBuilder.newBuilder()
            .maximumSize(MAX_CACHED_MATERIALS)
            .expireAfterAccess(30, TimeUnit.MINUTES)
            .build();
    }

    /**
     * Captures the exact prompt material identity for a publication.
     */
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
        return Mono.defer(() -> resolveInstruction(projectId,
            PushEvaluatorExecutionMaterial.fromPublication(publication), evaluatorCode));
    }

    /** Resolves only the instruction pinned by trusted, exact execution material. */
    public Mono<ProfileTaskInstruction> resolveInstruction(
        UUID projectId,
        PushEvaluatorExecutionMaterial material,
        String evaluatorCode
    ) {
        PushEvaluatorExecutionMaterial required = Objects.requireNonNull(material, "material");
        String code = Objects.requireNonNull(
            evaluatorCode,
            "evaluatorCode"
        ).trim().toUpperCase(java.util.Locale.ROOT);
        return compiledMaterial(projectId, required)
            .flatMap(compiled -> {
                return compiled.resolved().stream()
                    .filter(value -> value.binding().evaluatorCode()
                        .equals(code))
                    .findFirst()
                    .map(value -> {
                        assertPromptBinding(value.binding(), value.prompt());
                        return mappedInstruction(value);
                    })
                    .map(Mono::just)
                    .orElseGet(() -> Mono.error(
                        new IllegalStateException(
                            "Exact evaluator prompt is unavailable"
                        )
                    ));
            });
    }

    /**
     * Resolves every requested single-call input against the same immutable
     * publication. The complete publication is compiled once and cached by
     * its immutable lineage, so row execution does not add a prompt N+1.
     */
    public Mono<List<ResolvedEvaluatorMaterial>> resolveEvaluatorMaterials(
        UUID projectId,
        Publication publication,
        List<ConfigurableEvaluatorTaskInput> evaluatorInputs
    ) {
        return Mono.defer(() -> resolveMaterials(projectId,
            PushEvaluatorExecutionMaterial.fromPublication(publication), evaluatorInputs));
    }

    /** Materializes calls without requiring or manufacturing profile provenance. */
    public Mono<List<ResolvedEvaluatorMaterial>> resolveMaterials(
        UUID projectId,
        PushEvaluatorExecutionMaterial material,
        List<ConfigurableEvaluatorTaskInput> evaluatorInputs
    ) {
        UUID project = Objects.requireNonNull(projectId, "projectId");
        PushEvaluatorExecutionMaterial required = Objects.requireNonNull(material, "material");
        if (!project.equals(required.projectId())) {
            return Mono.error(new IllegalStateException(
                "Evaluator execution material project changed"
            ));
        }
        List<ConfigurableEvaluatorTaskInput> inputs = List.copyOf(
            Objects.requireNonNull(evaluatorInputs, "evaluatorInputs")
        );
        if (inputs.isEmpty()
            || inputs.stream().anyMatch(Objects::isNull)
            || inputs.stream().anyMatch(input -> input.items().size() != 1)
            || inputs.stream().map(input -> input.items().getFirst()
                .ruleCode().name()).distinct().count() != inputs.size()) {
            return Mono.error(new IllegalArgumentException(
                "Exact single evaluator inputs are required"
            ));
        }
        return compiledMaterial(project, required)
            .map(compiled -> {
                Map<String, ResolvedBinding> byCode = new LinkedHashMap<>();
                compiled.resolved().forEach(value -> {
                    if (byCode.put(
                        value.binding().evaluatorCode(),
                        value
                    ) != null) {
                        throw new IllegalStateException(
                            "Evaluator prompt binding is ambiguous"
                        );
                    }
                });
                return inputs.stream()
                    .map(input -> exactMaterial(input, byCode))
                    .toList();
            });
    }

    /**
     * Reconstructs the one shared instruction stored by a synthetic batch.
     * Missing, stale or incompatible publication bindings fail closed.
     */
    public Mono<ProfileTaskInstruction> resolveEvaluatorSet(
        UUID projectId,
        Publication publication,
        ConfigurableEvaluatorTaskInput sharedInput
    ) {
        return Mono.defer(() -> resolveSharedInstruction(projectId,
            PushEvaluatorExecutionMaterial.fromPublication(publication), sharedInput));
    }

    /** Reconstructs a shared call against the same exact material as planning. */
    public Mono<ProfileTaskInstruction> resolveSharedInstruction(
        UUID projectId,
        PushEvaluatorExecutionMaterial material,
        ConfigurableEvaluatorTaskInput sharedInput
    ) {
        PushEvaluatorExecutionMaterial required = Objects.requireNonNull(material, "material");
        ConfigurableEvaluatorTaskInput input = Objects.requireNonNull(
            sharedInput,
            "sharedInput"
        );
        if (input.items().size() < 2 || input.items().size() > 8
            || !input.evaluatorVersion().matches(
                "evaluator-set:[0-9a-f]{64}"
            )) {
            return Mono.error(new IllegalArgumentException(
                "Exact shared evaluator identity is required"
            ));
        }
        Map<String, EvaluatorBinding> bindings = new LinkedHashMap<>();
        required.bindings().stream()
            .filter(binding -> binding.taskType()
                == CONFIGURABLE_EVALUATOR_EXECUTE)
            .forEach(binding -> bindings.put(
                binding.evaluatorCode(),
                binding
            ));
        List<ConfigurableEvaluatorTaskInput> singles = input.items().stream()
            .sorted(Comparator.comparing(item -> item.ruleCode().name()))
            .map(item -> singleInput(input, item, bindings))
            .toList();
        return resolveMaterials(projectId, required, singles)
            .map(this::sharedPrompt)
            .flatMap(shared -> shared.instruction().versionBinding().equals(
                    input.evaluatorVersion()
                ) && Objects.equals(
                    input.promptSelectionDigest(),
                    shared.setDigest()
                )
                ? Mono.just(shared.instruction())
                : Mono.error(new IllegalStateException(
                    "Shared evaluator prompt identity changed"
                )));
    }

    SharedPromptMaterial sharedPrompt(
        List<ResolvedEvaluatorMaterial> evaluatorMaterials
    ) {
        List<ResolvedEvaluatorMaterial> materials = List.copyOf(
            Objects.requireNonNull(
                evaluatorMaterials,
                "evaluatorMaterials"
            )
        ).stream()
            .sorted(Comparator.comparing(value -> value.input().items()
                .getFirst().ruleCode().name()))
            .toList();
        if (materials.size() < 2 || materials.size() > 8) {
            throw new IllegalArgumentException(
                "A shared evaluator call requires two to eight evaluators"
            );
        }
        ResolvedEvaluatorMaterial first = materials.getFirst();
        ProfileTaskInstruction instruction = first.instruction();
        ConfigurableEvaluatorTaskInput input = first.input();
        List<?> referenceSelection = input.items().getFirst()
            .referenceMaterials();
        boolean compatible = materials.stream().allMatch(value ->
            value.instruction().rawInstruction().equals(
                instruction.rawInstruction()
            )
                && value.instruction().promptDigest().equals(
                instruction.promptDigest()
            )
                && value.instruction().modelConfiguration().equals(
                instruction.modelConfiguration()
            )
                && value.input().runtimeConfiguration().equals(
                input.runtimeConfiguration()
            )
                && value.input().evaluatorGroup().equals(
                input.evaluatorGroup()
            )
                && value.input().runtimeConfiguration().output().numeric()
                == input.runtimeConfiguration().output().numeric()
                && Objects.equals(
                value.input().promptSelectionDigest(),
                input.promptSelectionDigest()
            )
                && value.input().items().getFirst().referenceMaterials()
                .equals(referenceSelection));
        if (!compatible) {
            throw new IllegalStateException(
                "Evaluator prompt materials are not share-compatible"
            );
        }
        String setDigest = sharedSetDigest(materials);
        return new SharedPromptMaterial(
            setDigest,
            new ProfileTaskInstruction(
                CONFIGURABLE_EVALUATOR_EXECUTE,
                "evaluator-set:" + setDigest,
                instruction.rawInstruction(),
                null,
                instruction.promptDigest(),
                instruction.modelConfiguration()
            )
        );
    }

    private Mono<Compiled> compiledMaterial(
        UUID projectId,
        PushEvaluatorExecutionMaterial material
    ) {
        return Mono.defer(() -> {
            if (!Objects.requireNonNull(projectId, "projectId").equals(material.projectId())) {
                return Mono.error(new IllegalStateException("Evaluator execution material project changed"));
            }
            if (!material.promptLineage().semanticMaterialRequired()) {
                return Mono.error(new IllegalStateException("Evaluator prompt lineage is unavailable"));
            }
            // Use the complete immutable material, including each prompt binding,
            // not just a profile ID or a digest that omits prompt coordinates.
            return compiledMaterials.asMap().computeIfAbsent(material,
                ignored -> compile(projectId, material.bindings())
                    .switchIfEmpty(Mono.error(new IllegalStateException(
                        "Evaluator prompt lineage is unavailable")))
                    .doOnNext(compiled -> assertLineage(material.promptLineage(), compiled))
                    .doOnError(error -> compiledMaterials.invalidate(material))
                    .cache());
        });
    }

    private static void assertLineage(
        EvaluatorPromptLineage expected,
        Compiled compiled
    ) {
        if (!expected.equals(compiled.lineage())) {
            throw new IllegalStateException(
                "Evaluator prompt lineage changed"
            );
        }
    }

    private static ResolvedEvaluatorMaterial exactMaterial(
        ConfigurableEvaluatorTaskInput input,
        Map<String, ResolvedBinding> resolvedByCode
    ) {
        String code = input.items().getFirst().ruleCode().name();
        ResolvedBinding resolved = resolvedByCode.get(code);
        if (resolved == null) {
            throw new IllegalStateException(
                "Exact evaluator prompt is unavailable"
            );
        }
        EvaluatorBinding binding = resolved.binding();
        ResolvedEvaluatorPrompt prompt = resolved.prompt();
        String versionBinding = evaluatorVersionBinding(binding);
        if (!versionBinding.equals(input.evaluatorVersion())
            || !binding.familyCode().equals(input.evaluatorGroup().name())
            || !binding.executionConfiguration().equals(
                input.runtimeConfiguration()
            )
        ) {
            throw new IllegalStateException("Exact evaluator execution binding changed");
        }
        assertPromptBinding(binding, prompt);
        ConfigurableEvaluatorItem source = input.items().getFirst();
        ConfigurableEvaluatorItem exactInput = new ConfigurableEvaluatorItem(
            source.itemRef(),
            source.contentHash(),
            source.ruleCode(),
            source.content(),
            source.evidenceWindows(),
            source.referenceMaterials(),
            prompt.exactDecisionBoundaries()
        );
        ConfigurableEvaluatorTaskInput materializedInput =
            new ConfigurableEvaluatorTaskInput(
                input.evaluatorGroup(),
                input.evaluatorVersion(),
                List.of(exactInput),
                input.promptSelectionDigest(),
                input.runtimeConfiguration()
            );
        return new ResolvedEvaluatorMaterial(
            materializedInput,
            binding,
            prompt.instruction()
        );
    }

    private static void assertPromptBinding(EvaluatorBinding binding, ResolvedEvaluatorPrompt prompt) {
        if (!PushGlobalEvaluatorBindingConfiguration
                .matchesPublishedBinding(
                    prompt.runtimeConfiguration(),
                    binding.executionConfiguration()
                )
            || !binding.hasPromptLineage()
            || !binding.promptVersion().equals(
                prompt.instruction().versionBinding()
            )
            || !binding.promptDigest().equals(prompt.promptDigest())
            || !prompt.promptDigest().equals(
                prompt.instruction().promptDigest()
            )
            || !prompt.modelConfiguration().equals(
                prompt.instruction().modelConfiguration()
            )) {
            throw new IllegalStateException(
                "Exact evaluator execution binding changed"
            );
        }
    }

    private static ConfigurableEvaluatorTaskInput singleInput(
        ConfigurableEvaluatorTaskInput shared,
        ConfigurableEvaluatorItem item,
        Map<String, EvaluatorBinding> bindings
    ) {
        EvaluatorBinding binding = bindings.get(item.ruleCode().name());
        if (binding == null) {
            throw new IllegalStateException(
                "Exact evaluator publication binding is unavailable"
            );
        }
        return new ConfigurableEvaluatorTaskInput(
            shared.evaluatorGroup(),
            evaluatorVersionBinding(binding),
            List.of(item),
            null,
            shared.runtimeConfiguration()
        );
    }

    private static String evaluatorVersionBinding(
        EvaluatorBinding binding
    ) {
        return "evaluator-version:" + binding.evaluatorVersionId()
            + ":" + binding.evaluatorVersion();
    }

    private static String sharedSetDigest(
        List<ResolvedEvaluatorMaterial> materials
    ) {
        ResolvedEvaluatorMaterial first = materials.getFirst();
        ModelConfiguration model = first.instruction()
            .modelConfiguration();
        EvaluatorPromptLineage runtimeIdentity =
            EvaluatorPromptLineage.materialized(
                materials.stream()
                    .map(ResolvedEvaluatorMaterial::binding)
                    .toList(),
                first.instruction().promptDigest()
            );
        StringBuilder canonical = new StringBuilder(512)
            .append(SHARED_CALL_IDENTITY_VERSION).append('\n')
            .append("promptDigest=")
            .append(first.instruction().promptDigest()).append('\n')
            .append("model.temperature=")
            .append(normalized(model.temperature())).append('\n')
            .append("model.maxOutputTokens=")
            .append(model.maxOutputTokens()).append('\n')
            .append("runtimeBindingDigest=")
            .append(runtimeIdentity.evaluatorBindingDigest()).append('\n')
            .append("evaluatorGroup=")
            .append(first.input().evaluatorGroup().name()).append('\n')
            .append("outputKind=")
            .append(first.input().runtimeConfiguration().output().numeric()
                ? "NUMERIC" : "CATEGORICAL")
            .append('\n');
        for (ResolvedEvaluatorMaterial material : materials) {
            EvaluatorBinding binding = material.binding();
            canonical.append("binding=")
                .append(material.input().items().getFirst().ruleCode().name())
                .append('|').append(evaluatorVersionBinding(binding))
                .append('|').append(binding.definitionDigest())
                .append('|').append(binding.promptVersion())
                .append('|').append(binding.promptDigest())
                .append('\n');
        }
        return PushSemanticPromptEnvelopeFactory.rawSha256(
            canonical.toString()
        );
    }

    private static String normalized(BigDecimal value) {
        BigDecimal normalized = value.stripTrailingZeros();
        return normalized.scale() < 0
            ? normalized.setScale(0).toPlainString()
            : normalized.toPlainString();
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
                    binding.evaluatorCode(),
                    binding.evaluatorVersionId()
                )
                .switchIfEmpty(Mono.error(new IllegalStateException(
                    "Exact evaluator prompt is unavailable")))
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

    public record ResolvedEvaluatorMaterial(
        ConfigurableEvaluatorTaskInput input,
        EvaluatorBinding binding,
        ProfileTaskInstruction instruction
    ) {
        public ResolvedEvaluatorMaterial {
            Objects.requireNonNull(input, "input");
            Objects.requireNonNull(binding, "binding");
            Objects.requireNonNull(instruction, "instruction");
        }
    }

    record SharedPromptMaterial(
        String setDigest,
        ProfileTaskInstruction instruction
    ) {
        SharedPromptMaterial {
            if (setDigest == null || !setDigest.matches("[0-9a-f]{64}")) {
                throw new IllegalArgumentException(
                    "Shared evaluator set digest is invalid"
                );
            }
            Objects.requireNonNull(instruction, "instruction");
        }
    }

}
