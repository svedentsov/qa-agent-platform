package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.application
    .PushConfigurableEvaluatorExecutionContext.EvaluationCommand;
import com.svedentsov.qa.pushquality.application
    .PushEvaluatorPromptLineageCompiler.ResolvedEvaluatorMaterial;
import com.svedentsov.qa.pushquality.application
    .PushEvaluatorPromptLineageCompiler.SharedPromptMaterial;
import com.svedentsov.qa.pushquality.application
    .PushSemanticResolvedInferenceManifest.Manifest;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorProfileContracts
    .Publication;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts
    .ModelConfiguration;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts
    .RuntimeConfiguration;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
    .ConfigurableEvaluatorOutput;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
    .ConfigurableEvaluatorResult;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
    .ConfigurableEvaluatorScoreOutput;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
    .ConfigurableEvaluatorScoreResult;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
    .ConfigurableEvaluatorTaskOutput;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
    .EvaluatorRuleCode;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
    .EvaluatorRuleGroup;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts
    .ConfigurableEvaluatorItem;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts
    .ConfigurableEvaluatorTaskInput;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts
    .EvaluatorReferenceMaterial;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Plans an opt-in shared provider call for exactly compatible immutable
 * evaluator versions. It never accepts allocation fractions from a caller.
 */
@Component
public final class PushConfigurableEvaluatorSharedCallPlanner {

    static final int MAX_EVALUATORS_PER_SHARED_CALL = 8;

    private final PushEvaluatorPromptLineageCompiler promptLineage;
    private final boolean enabled;

    public PushConfigurableEvaluatorSharedCallPlanner(
        PushEvaluatorPromptLineageCompiler promptLineage,
        @Value("${app.pushquality.shared-configurable-evaluator-calls.enabled:false}")
        boolean enabled
    ) {
        this.promptLineage = Objects.requireNonNull(
            promptLineage,
            "promptLineage"
        );
        this.enabled = enabled;
    }

    public Mono<SharedCallPlan> plan(
        EvaluationCommand command,
        List<ConfigurableEvaluatorTaskInput> independentCalls
    ) {
        EvaluationCommand evaluation = Objects.requireNonNull(
            command,
            "command"
        );
        List<ConfigurableEvaluatorTaskInput> calls = List.copyOf(
            Objects.requireNonNull(independentCalls, "independentCalls")
        );
        if (calls.isEmpty()) {
            return Mono.just(new SharedCallPlan(
                List.of(),
                List.of(),
                Map.of()
            ));
        }
        PushEvaluatorExecutionMaterial savedVersion = evaluation.savedVersionMaterial();
        if (savedVersion != null) {
            // A standalone debug command never falls back to generic model
            // defaults or a made-up publication when its exact material fails.
            return promptLineage.resolveMaterials(evaluation.projectId(), savedVersion, calls)
                .map(materials -> resolvedIndependent(
                    materials,
                    frozenInference(evaluation, materials)
                ));
        }
        Publication publication = evaluation.evaluatorPublication();
        if (publication == null
            || !publication.projectId().equals(evaluation.projectId())
            || !publication.executionPlanDigest().equals(
                evaluation.executionPlan().digest()
            )) {
            return Mono.error(new IllegalArgumentException(
                "Exact evaluator publication material is unavailable"
            ));
        }
        return promptLineage.resolveEvaluatorMaterials(
                evaluation.projectId(),
                publication,
                calls
            )
            .map(resolved -> {
                Map<String, Manifest> frozen = java.util.Optional.ofNullable(
                    evaluation.frozenInferenceManifests()
                ).orElse(Map.of());
                return enabled && calls.size() >= 2
                    ? groupCompatible(resolved, frozen)
                    : resolvedIndependent(resolved, frozen);
            });
    }

    private static SharedCallPlan resolvedIndependent(
        List<ResolvedEvaluatorMaterial> materials,
        Map<String, Manifest> frozenInference
    ) {
        List<ConfigurableEvaluatorTaskInput> calls = materials.stream()
            .map(ResolvedEvaluatorMaterial::input).toList();
        Map<String, Manifest> inference = validateFrozenInference(
            materials,
            frozenInference
        );
        return new SharedCallPlan(calls, calls, inference);
    }

    private static Map<String, Manifest> validateFrozenInference(
        List<ResolvedEvaluatorMaterial> materials,
        Map<String, Manifest> frozenInference
    ) {
        Map<String, Manifest> frozen = Map.copyOf(frozenInference);
        if (!frozen.keySet().containsAll(materials.stream()
            .map(material -> material.input().evaluatorVersion())
            .collect(java.util.stream.Collectors.toSet()))) {
            throw new IllegalArgumentException(
                "Frozen evaluator inference does not cover exact material"
            );
        }
        Map<String, Manifest> inference = new LinkedHashMap<>();
        for (ResolvedEvaluatorMaterial material : materials) {
            Manifest manifest = frozen.get(
                material.input().evaluatorVersion()
            );
            int expectedOutput = PushSemanticTaskRuntimePolicy.outputTokens(
                material.input().taskType(),
                material.instruction().modelConfiguration()
            );
            if (manifest == null
                || manifest.taskType() != material.input().taskType()
                || manifest.maxOutputTokens() != expectedOutput) {
                throw new IllegalArgumentException(
                    "Frozen evaluator inference changed execution limits"
                );
            }
            inference.put(material.input().evaluatorVersion(), manifest);
        }
        // The command already verifies full publication coverage. Applicability
        // may remove calls for this row, but must never re-resolve their settings.
        return Map.copyOf(inference);
    }

    private static Map<String, Manifest> frozenInference(
        EvaluationCommand evaluation,
        List<ResolvedEvaluatorMaterial> materials
    ) {
        var versions = evaluation.taskVersions().get(
            com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts
                .SemanticTaskType.CONFIGURABLE_EVALUATOR_EXECUTE
        );
        Manifest frozen = versions == null
            ? null : versions.resolvedInferenceManifest();
        if (frozen == null) {
            throw new IllegalArgumentException(
                "Frozen evaluator inference is unavailable for saved version"
            );
        }
        if (materials.size() != 1
            || frozen.taskType() != com.svedentsov.qa.pushquality.domain
                .PushSemanticRubricContracts.SemanticTaskType
                .CONFIGURABLE_EVALUATOR_EXECUTE) {
            throw new IllegalArgumentException(
                "One frozen evaluator inference requires one saved version"
            );
        }
        ResolvedEvaluatorMaterial material = materials.getFirst();
        int expectedOutput = PushSemanticTaskRuntimePolicy.outputTokens(
            material.input().taskType(),
            material.instruction().modelConfiguration()
        );
        if (frozen.maxOutputTokens() != expectedOutput) {
            throw new IllegalArgumentException(
                "Frozen evaluator inference output limit changed"
            );
        }
        return Map.of(material.input().evaluatorVersion(), frozen);
    }

    private SharedCallPlan groupCompatible(
        List<ResolvedEvaluatorMaterial> resolved,
        Map<String, Manifest> frozenInference
    ) {
        List<ResolvedEvaluatorMaterial> materials = List.copyOf(resolved)
            .stream()
            .sorted(Comparator.comparing(value -> value.input().items()
            .getFirst().ruleCode().name()))
            .toList();
        Map<String, Manifest> exactInference = validateFrozenInference(
            materials,
            frozenInference
        );
        Map<CompatibilityKey, List<ResolvedEvaluatorMaterial>> groups =
            new LinkedHashMap<>();
        for (ResolvedEvaluatorMaterial material : materials) {
            groups.computeIfAbsent(
                CompatibilityKey.from(
                    material,
                    exactInference.get(material.input().evaluatorVersion())
                ),
                ignored -> new ArrayList<>()
            ).add(material);
        }

        List<ConfigurableEvaluatorTaskInput> planned = new ArrayList<>();
        Map<String, Manifest> inference = new LinkedHashMap<>();
        for (List<ResolvedEvaluatorMaterial> group : groups.values()) {
            for (int start = 0; start < group.size();
                 start += MAX_EVALUATORS_PER_SHARED_CALL) {
                int end = Math.min(
                    start + MAX_EVALUATORS_PER_SHARED_CALL,
                    group.size()
                );
                List<ResolvedEvaluatorMaterial> chunk = List.copyOf(
                    group.subList(start, end)
                );
                ConfigurableEvaluatorTaskInput call = chunk.size() == 1
                    ? chunk.getFirst().input()
                    : sharedInput(chunk);
                planned.add(call);
                // Compatibility includes the exact model configuration. One
                // physical shared request has one limit, not N member limits.
                inference.put(
                    call.evaluatorVersion(),
                    exactInference.get(
                        chunk.getFirst().input().evaluatorVersion()
                    )
                );
            }
        }
        return new SharedCallPlan(
            planned,
            materials.stream()
                .map(ResolvedEvaluatorMaterial::input)
                .toList(),
            inference
        );
    }

    private ConfigurableEvaluatorTaskInput sharedInput(
        List<ResolvedEvaluatorMaterial> materials
    ) {
        SharedPromptMaterial shared = promptLineage.sharedPrompt(materials);
        ConfigurableEvaluatorTaskInput first = materials.getFirst().input();
        List<ConfigurableEvaluatorItem> items = materials.stream()
            .map(value -> value.input().items().getFirst())
            .sorted(Comparator.comparing(value ->
                value.ruleCode().name()))
            .toList();
        return new ConfigurableEvaluatorTaskInput(
            first.evaluatorGroup(),
            shared.instruction().versionBinding(),
            items,
            shared.setDigest(),
            first.runtimeConfiguration()
        );
    }

    private record CompatibilityKey(
        String rawInstruction,
        String promptDigest,
        ModelConfiguration modelConfiguration,
        RuntimeConfiguration runtimeConfiguration,
        EvaluatorRuleGroup evaluatorGroup,
        boolean numericOutput,
        String promptSelectionDigest,
        List<EvaluatorReferenceMaterial> referenceSelection,
        Manifest inference
    ) {

        private static CompatibilityKey from(
            ResolvedEvaluatorMaterial material,
            Manifest inference
        ) {
            ConfigurableEvaluatorTaskInput input = material.input();
            return new CompatibilityKey(
                material.instruction().rawInstruction(),
                material.instruction().promptDigest(),
                material.instruction().modelConfiguration(),
                input.runtimeConfiguration(),
                input.evaluatorGroup(),
                input.runtimeConfiguration().output().numeric(),
                input.promptSelectionDigest(),
                input.items().getFirst().referenceMaterials(),
                Objects.requireNonNull(inference, "inference")
            );
        }

        private CompatibilityKey {
            referenceSelection = List.copyOf(referenceSelection);
        }
    }

    /**
     * Immutable mapping from synthetic calls back to exact source versions.
     */
    public record SharedCallPlan(
        List<ConfigurableEvaluatorTaskInput> calls,
        List<ConfigurableEvaluatorTaskInput> sourceCalls,
        Map<String, Manifest> resolvedInference
    ) {

        public SharedCallPlan {
            calls = List.copyOf(Objects.requireNonNull(calls, "calls"));
            sourceCalls = List.copyOf(Objects.requireNonNull(
                sourceCalls,
                "sourceCalls"
            ));
            resolvedInference = Map.copyOf(Objects.requireNonNull(
                resolvedInference, "resolvedInference"
            ));
            if (!resolvedInference.keySet().equals(calls.stream()
                    .map(ConfigurableEvaluatorTaskInput::evaluatorVersion)
                    .collect(java.util.stream.Collectors.toSet()))
                || resolvedInference.values().stream().anyMatch(value ->
                        value.taskType() != com.svedentsov.qa.pushquality.domain
                            .PushSemanticRubricContracts.SemanticTaskType
                            .CONFIGURABLE_EVALUATOR_EXECUTE)) {
                throw new IllegalArgumentException(
                    "Resolved inference must cover the exact planned calls"
                );
            }
            Map<EvaluatorRuleCode, ConfigurableEvaluatorTaskInput> sources =
                sourceMap(sourceCalls);
            Set<EvaluatorRuleCode> plannedRules = new LinkedHashSet<>();
            for (ConfigurableEvaluatorTaskInput call : calls) {
                if (call == null) {
                    throw new IllegalArgumentException(
                        "Shared evaluator plan contains a null call"
                    );
                }
                for (ConfigurableEvaluatorItem item : call.items()) {
                    ConfigurableEvaluatorTaskInput source = sources.get(
                        item.ruleCode()
                    );
                    if (source == null
                        || !source.items().getFirst().equals(item)
                        || !plannedRules.add(item.ruleCode())) {
                        throw new IllegalArgumentException(
                            "Shared evaluator plan mapping is not exact"
                        );
                    }
                }
            }
            if (!plannedRules.equals(sources.keySet())) {
                throw new IllegalArgumentException(
                    "Shared evaluator plan does not cover every source"
                );
            }
        }

        public ConfigurableEvaluatorTaskInput sourceCall(
            EvaluatorRuleCode ruleCode
        ) {
            ConfigurableEvaluatorTaskInput source = sourceMap(sourceCalls)
                .get(Objects.requireNonNull(ruleCode, "ruleCode"));
            if (source == null) {
                throw new IllegalStateException(
                    "Exact evaluator source call is unavailable"
                );
            }
            return source;
        }

        public Map<EvaluatorRuleCode, ConfigurableEvaluatorTaskOutput> split(
            ConfigurableEvaluatorTaskInput plannedInput,
            ConfigurableEvaluatorTaskOutput output
        ) {
            ConfigurableEvaluatorTaskInput input = Objects.requireNonNull(
                plannedInput,
                "plannedInput"
            );
            ConfigurableEvaluatorTaskOutput validated = Objects.requireNonNull(
                output,
                "output"
            );
            List<EvaluatorRuleCode> actual = validated.resultRuleCodes();
            Set<EvaluatorRuleCode> expected = input.items().stream()
                .map(ConfigurableEvaluatorItem::ruleCode)
                .collect(java.util.stream.Collectors.toCollection(
                    LinkedHashSet::new
                ));
            if (!validated.evaluatorGroup().equals(input.evaluatorGroup())
                || !validated.evaluatorVersion().equals(
                    input.evaluatorVersion()
                )
                || actual.size() != expected.size()
                || Set.copyOf(actual).size() != actual.size()
                || !Set.copyOf(actual).equals(expected)) {
                throw new IllegalStateException(
                    "Shared evaluator output mapping is not exact"
                );
            }
            Map<EvaluatorRuleCode, ConfigurableEvaluatorTaskOutput> split =
                new LinkedHashMap<>();
            for (EvaluatorRuleCode rule : expected) {
                ConfigurableEvaluatorTaskInput source = sourceCall(rule);
                ConfigurableEvaluatorTaskOutput singleton = switch (validated) {
                    case ConfigurableEvaluatorOutput categorical ->
                        categorical(source, rule, categorical);
                    case ConfigurableEvaluatorScoreOutput numeric ->
                        numeric(source, rule, numeric);
                };
                if (split.put(rule, singleton) != null) {
                    throw new IllegalStateException(
                        "Shared evaluator output contains a duplicate rule"
                    );
                }
            }
            return Collections.unmodifiableMap(split);
        }

        private static ConfigurableEvaluatorOutput categorical(
            ConfigurableEvaluatorTaskInput source,
            EvaluatorRuleCode rule,
            ConfigurableEvaluatorOutput output
        ) {
            ConfigurableEvaluatorResult result = output.results().stream()
                .filter(value -> value.ruleCode().equals(rule))
                .findFirst()
                .orElseThrow(() -> new IllegalStateException(
                    "Shared categorical evaluator result is unavailable"
                ));
            return new ConfigurableEvaluatorOutput(
                output.schemaVersion(),
                source.evaluatorGroup(),
                source.evaluatorVersion(),
                List.of(result)
            );
        }

        private static ConfigurableEvaluatorScoreOutput numeric(
            ConfigurableEvaluatorTaskInput source,
            EvaluatorRuleCode rule,
            ConfigurableEvaluatorScoreOutput output
        ) {
            ConfigurableEvaluatorScoreResult result = output.results().stream()
                .filter(value -> value.ruleCode().equals(rule))
                .findFirst()
                .orElseThrow(() -> new IllegalStateException(
                    "Shared numeric evaluator result is unavailable"
                ));
            return new ConfigurableEvaluatorScoreOutput(
                output.schemaVersion(),
                source.evaluatorGroup(),
                source.evaluatorVersion(),
                List.of(result)
            );
        }

        private static Map<EvaluatorRuleCode, ConfigurableEvaluatorTaskInput>
        sourceMap(List<ConfigurableEvaluatorTaskInput> calls) {
            Map<EvaluatorRuleCode, ConfigurableEvaluatorTaskInput> result =
                new LinkedHashMap<>();
            for (ConfigurableEvaluatorTaskInput call : calls) {
                if (call == null || call.items().size() != 1
                    || result.put(
                        call.items().getFirst().ruleCode(),
                        call
                    ) != null) {
                    throw new IllegalArgumentException(
                        "Source evaluator calls must be exact and unique"
                    );
                }
            }
            return Collections.unmodifiableMap(result);
        }
    }
}
