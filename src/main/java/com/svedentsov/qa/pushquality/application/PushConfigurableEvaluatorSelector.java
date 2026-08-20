package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.domain.PushEvaluatorProfileContracts.EvaluatorBinding;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorProfileContracts.Publication;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.ExecutionMechanism;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.ApplicabilityCondition;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.ApplicabilityOperator;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.InputSource;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.InputVariable;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.RuntimeConfiguration;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts.EvidenceSpan;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts.EvaluatorRuleCode;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts.EvaluatorRuleGroup;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts.ConfigurableEvaluatorItem;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts.ConfigurableEvaluatorTaskInput;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts.EvaluatorReferenceMaterial;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts.EvaluatorReferenceContentState;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts.SemanticContentItem;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorScoringContracts.EvaluationApplicability;
import com.svedentsov.qa.pushquality.domain.PushCampaignContextContracts;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Collectors;

import static com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts.SemanticTaskType.CONFIGURABLE_EVALUATOR_EXECUTE;

/**
 * Builds one independent model call for every exact evaluator version frozen
 * in a profile publication. Categories, codes, prompt settings and inputs are
 * data from that publication; this class has no built-in check families.
 */
@Component
public final class PushConfigurableEvaluatorSelector {

    public Selection select(
        Publication publication,
        SemanticContentItem content
    ) {
        return select(
            publication,
            content,
            PushEvaluatorProjectReferenceResolver.ResolvedReferences
                .empty()
        );
    }

    public Selection select(
        Publication publication,
        SemanticContentItem content,
        PushEvaluatorProjectReferenceResolver.ResolvedReferences
            resolvedReferences
    ) {
        Publication exactPublication = Objects.requireNonNull(
            publication,
            "publication"
        );
        SemanticContentItem item = Objects.requireNonNull(content, "content");
        PushEvaluatorProjectReferenceResolver.ResolvedReferences references =
            Objects.requireNonNull(
                resolvedReferences,
                "resolvedReferences"
            );
        List<EvaluatorBinding> bindings = exactPublication.bindings().stream()
            .filter(binding -> binding.taskType()
                == CONFIGURABLE_EVALUATOR_EXECUTE)
            .sorted(Comparator.comparing(EvaluatorBinding::evaluatorCode))
            .toList();
        Set<String> enabledCodes = bindings.stream()
            .map(EvaluatorBinding::evaluatorCode)
            .collect(Collectors.toUnmodifiableSet());
        Map<String, EvaluationApplicability> ruleApplicability =
            new TreeMap<>();
        bindings.forEach(binding -> ruleApplicability.put(
            binding.evaluatorCode(),
            isApplicable(
                binding.executionConfiguration(),
                item,
                references
            ) ? EvaluationApplicability.APPLICABLE
                : EvaluationApplicability.NOT_APPLICABLE
        ));
        List<EvidenceSpan> windows = PushSemanticEvidenceIndex
            .configurableEvaluatorWindows(item);
        Map<EvaluatorRuleGroup, List<SelectedEvaluator>> grouped =
            new TreeMap<>();
        bindings.stream().filter(binding -> ruleApplicability.get(
            binding.evaluatorCode()
        ) == EvaluationApplicability.APPLICABLE).forEach(binding -> {
            EvaluatorRuleGroup group = EvaluatorRuleGroup.valueOf(
                binding.familyCode()
            );
            EvaluatorRuleCode code = EvaluatorRuleCode.of(
                binding.evaluatorCode(),
                group
            );
            grouped.computeIfAbsent(group, ignored -> new ArrayList<>())
                .add(new SelectedEvaluator(binding, code));
        });

        List<FamilyExpectation> expectations = new ArrayList<>();
        List<ConfigurableEvaluatorTaskInput> calls = new ArrayList<>();
        grouped.forEach((group, selectedEvaluators) -> {
            List<EvaluatorRuleCode> codes = selectedEvaluators.stream()
                .map(SelectedEvaluator::code)
                .distinct()
                .sorted()
                .toList();
            boolean callable = !codes.isEmpty() && !windows.isEmpty();
            expectations.add(new FamilyExpectation(group, codes, callable));
            if (!callable) {
                return;
            }
            selectedEvaluators.forEach(selected -> {
                EvaluatorBinding binding = selected.binding();
                calls.add(new ConfigurableEvaluatorTaskInput(
                    group,
                    "evaluator-version:" + binding.evaluatorVersionId()
                        + ":" + binding.evaluatorVersion(),
                    List.of(item(
                        item,
                        selected.code(),
                        windows,
                        references.forConfiguration(
                            binding.executionConfiguration()
                        )
                    )),
                    null,
                    binding.executionConfiguration()
                ));
            });
        });
        return new Selection(
            ruleApplicability.values().stream().noneMatch(value -> value
                == EvaluationApplicability.APPLICABLE)
                ? EvaluationApplicability.NOT_APPLICABLE
                : EvaluationApplicability.APPLICABLE,
            enabledCodes,
            expectations,
            calls,
            ruleApplicability
        );
    }

    private static boolean isApplicable(
        RuntimeConfiguration configuration,
        SemanticContentItem content,
        PushEvaluatorProjectReferenceResolver.ResolvedReferences references
    ) {
        boolean requiredReferenceUnavailable = configuration.inputs().stream()
            .filter(input -> input.required()
                && input.source() == InputSource.PROJECT_REFERENCE)
            .map(input -> references.materials().get(
                PushEvaluatorProjectReferenceResolver.ReferenceKey.from(
                    input
                )
            ))
            .anyMatch(material -> material == null
                || material.contentState()
                != EvaluatorReferenceContentState.AVAILABLE);
        if (requiredReferenceUnavailable) {
            return false;
        }
        boolean requiredInputUnavailable = configuration.inputs().stream()
            .filter(input -> input.required()
                && input.source() != InputSource.PROJECT_REFERENCE)
            .anyMatch(input -> !requiredInputAvailable(input, content));
        if (requiredInputUnavailable) {
            return false;
        }
        if (configuration.applicabilityPolicy() == null) {
            return true;
        }
        Map<String, InputVariable> inputs = configuration.inputs().stream()
            .collect(Collectors.toUnmodifiableMap(
                InputVariable::name,
                input -> input
            ));
        return configuration.applicabilityPolicy().conditions().stream()
            .allMatch(condition -> matches(
                inputs.get(condition.inputName()),
                condition,
                content,
                references
            ));
    }

    private static boolean requiredInputAvailable(
        InputVariable input,
        SemanticContentItem content
    ) {
        String value = switch (input.source()) {
            case TITLE -> content.title();
            case DESCRIPTION -> content.description();
            case INSIGHT_TITLE -> content.insightTitle();
            case INSIGHT_DESCRIPTION -> content.insightDescription();
            case CAMPAIGN_CONTEXT -> content.campaignContext();
            case PROJECT_REFERENCE -> throw new IllegalStateException(
                "Project reference availability is handled separately"
            );
        };
        if (value == null || value.isBlank()) {
            return false;
        }
        if (input.source() != InputSource.CAMPAIGN_CONTEXT) {
            return true;
        }
        // A required free-form campaign context cannot prove that the exact
        // evaluator inputs exist. Fail closed before creating a provider call.
        return input.inputSchemaVersion() != null
            && PushCampaignContextContracts.valid(
                input.inputSchemaVersion(),
                input.requiredJsonPointers(),
                value
            );
    }

    private static boolean matches(
        InputVariable input,
        ApplicabilityCondition condition,
        SemanticContentItem content,
        PushEvaluatorProjectReferenceResolver.ResolvedReferences references
    ) {
        if (input.source() == InputSource.PROJECT_REFERENCE) {
            EvaluatorReferenceMaterial material = references.materials().get(
                PushEvaluatorProjectReferenceResolver.ReferenceKey.from(
                    input
                )
            );
            return material != null
                && material.contentState()
                == EvaluatorReferenceContentState.AVAILABLE
                && switch (condition.operator()) {
                    case PRESENT -> true;
                    case MATCHED -> condition.referenceMatchProjection()
                        == null
                        ? material.matchPresent()
                        : references.applicabilityMatchPresent(
                            PushEvaluatorProjectReferenceResolver
                                .ApplicabilityMatchKey.from(
                                    input,
                                    condition
                                )
                        );
                    case EQUALS, ONE_OF -> false;
                };
        }
        String value = switch (input.source()) {
            case TITLE -> content.title();
            case DESCRIPTION -> content.description();
            case INSIGHT_TITLE -> content.insightTitle();
            case INSIGHT_DESCRIPTION -> content.insightDescription();
            case CAMPAIGN_CONTEXT -> content.campaignContext();
            case PROJECT_REFERENCE -> throw new IllegalStateException(
                "Project reference applicability handled separately"
            );
        };
        return switch (condition.operator()) {
            case PRESENT -> value != null && !value.isBlank();
            case MATCHED -> false;
            case EQUALS -> Objects.equals(
                value,
                condition.values().getFirst()
            );
            case ONE_OF -> value != null
                && condition.values().contains(value);
        };
    }

    private static ConfigurableEvaluatorItem item(
        SemanticContentItem content,
        EvaluatorRuleCode code,
        List<EvidenceSpan> windows,
        List<EvaluatorReferenceMaterial> references
    ) {
        return new ConfigurableEvaluatorItem(
            "evaluator:" + content.contentHash().substring(0, 16)
                + ":" + code.name().toLowerCase(Locale.ROOT),
            content.contentHash(),
            code,
            content,
            windows,
            references
        );
    }

    public record FamilyExpectation(
        EvaluatorRuleGroup family,
        List<EvaluatorRuleCode> ruleCodes,
        boolean callable
    ) {

        public FamilyExpectation {
            family = Objects.requireNonNull(family, "family");
            EvaluatorRuleGroup expectedFamily = family;
            ruleCodes = List.copyOf(ruleCodes);
            if (ruleCodes.isEmpty()
                || ruleCodes.size() != Set.copyOf(ruleCodes).size()
                || ruleCodes.stream().anyMatch(rule -> rule == null
                || !rule.family().equals(EvaluatorRuleGroup.GENERAL)
                && !rule.family().equals(expectedFamily))) {
                throw new IllegalArgumentException(
                    "Configurable evaluator group expectation is invalid"
                );
            }
        }
    }

    public record Selection(
        EvaluationApplicability applicability,
        Set<String> enabledRuleCodes,
        List<FamilyExpectation> expectations,
        List<ConfigurableEvaluatorTaskInput> calls,
        Map<String, EvaluationApplicability> ruleApplicability
    ) {

        public Selection(
            EvaluationApplicability applicability,
            Set<String> enabledRuleCodes,
            List<FamilyExpectation> expectations,
            List<ConfigurableEvaluatorTaskInput> calls
        ) {
            this(
                applicability,
                enabledRuleCodes,
                expectations,
                calls,
                enabledRuleCodes.stream().collect(Collectors.toMap(
                    code -> code,
                    ignored -> applicability
                ))
            );
        }

        public Selection {
            applicability = Objects.requireNonNull(
                applicability,
                "applicability"
            );
            enabledRuleCodes = Set.copyOf(enabledRuleCodes);
            expectations = List.copyOf(expectations);
            calls = List.copyOf(calls);
            ruleApplicability = Map.copyOf(Objects.requireNonNull(
                ruleApplicability,
                "ruleApplicability"
            ));
            if (!ruleApplicability.keySet().equals(enabledRuleCodes)
                || ruleApplicability.values().stream()
                .anyMatch(Objects::isNull)) {
                throw new IllegalArgumentException(
                    "Evaluator applicability must cover every selected check"
                );
            }
            Set<String> applicableCodes = ruleApplicability.entrySet()
                .stream()
                .filter(entry -> entry.getValue()
                    == EvaluationApplicability.APPLICABLE)
                .map(Map.Entry::getKey)
                .collect(Collectors.toSet());
            EvaluationApplicability expectedOverall = applicableCodes.isEmpty()
                ? EvaluationApplicability.NOT_APPLICABLE
                : EvaluationApplicability.APPLICABLE;
            if (applicability != expectedOverall) {
                throw new IllegalArgumentException(
                    "Overall evaluator applicability is inconsistent"
                );
            }
            if (expectations.stream().map(FamilyExpectation::family)
                .distinct().count() != expectations.size()) {
                throw new IllegalArgumentException(
                    "Configurable evaluator groups are not unique"
                );
            }
            if (calls.stream().anyMatch(call -> call.items().size() != 1)) {
                throw new IllegalArgumentException(
                    "One evaluator call must contain exactly one check"
                );
            }
            Set<EvaluatorRuleCode> callable = expectations.stream()
                .filter(FamilyExpectation::callable)
                .flatMap(expectation -> expectation.ruleCodes().stream())
                .collect(Collectors.toSet());
            Set<String> expectedCodes = expectations.stream()
                .flatMap(expectation -> expectation.ruleCodes().stream())
                .map(EvaluatorRuleCode::name)
                .collect(Collectors.toSet());
            if (!expectedCodes.equals(applicableCodes)) {
                throw new IllegalArgumentException(
                    "Evaluator expectations do not match applicability"
                );
            }
            Set<EvaluatorRuleCode> called = calls.stream()
                .map(call -> call.items().getFirst().ruleCode())
                .collect(Collectors.toSet());
            if (!callable.equals(called)) {
                throw new IllegalArgumentException(
                    "Evaluator calls do not match expectations"
                );
            }
            if (calls.stream()
                .map(call -> call.items().getFirst().ruleCode())
                .distinct().count() != calls.size()) {
                throw new IllegalArgumentException(
                    "Evaluator calls must be unique per check"
                );
            }
        }

        public EvaluationApplicability applicabilityFor(String evaluatorCode) {
            EvaluationApplicability result = ruleApplicability.get(
                Objects.requireNonNull(evaluatorCode, "evaluatorCode")
            );
            if (result == null) {
                throw new IllegalArgumentException(
                    "Evaluator was not selected"
                );
            }
            return result;
        }
    }

    private record SelectedEvaluator(
        EvaluatorBinding binding,
        EvaluatorRuleCode code
    ) {

        private SelectedEvaluator {
            Objects.requireNonNull(binding, "binding");
            Objects.requireNonNull(code, "code");
        }
    }
}
