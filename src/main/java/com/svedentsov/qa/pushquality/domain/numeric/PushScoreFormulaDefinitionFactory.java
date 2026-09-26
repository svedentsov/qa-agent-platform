package com.svedentsov.qa.pushquality.domain.numeric;

import com.svedentsov.qa.pushquality.domain.PushProfileCatalogContracts;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorResultContracts
    .EvaluatorApplicability;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorResultContracts
    .EvaluatorExecutionStatus;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Set;

import static com.svedentsov.qa.pushquality.domain.numeric.PushScoreFormulaContracts.*;

/** Pure construction and normalization for scoring formula definitions. */
public final class PushScoreFormulaDefinitionFactory {
    private PushScoreFormulaDefinitionFactory() {
    }

    /** Retired identifier prefix used only when reading drafts created by the old UI. */
    private static final String RETIRED_SINGLETON_GROUP_ID_PREFIX = "SINGLETON_";

    /**
     * Adds selected evaluators that are not explicitly excluded from the score
     * formula as standalone top-level participants. Their weight is a
     * percentage of the final score; it is not the weight of an artificial
     * group. Existing top-level contributors are reduced from the heaviest one
     * first to reserve one percentage point for each newly selected evaluator.
     */
    public static ScoreFormulaDefinition assignUnassignedEvaluators(
        ScoreFormulaDefinition definition,
        List<PushProfileCatalogContracts.EvaluatorSelection> selectedBindings,
        Set<String> excludedEvaluatorCodes
    ) {
        ScoreFormulaDefinition required = Objects.requireNonNull(
            definition,
            "definition"
        );
        Set<String> excluded = Set.copyOf(Objects.requireNonNull(
            excludedEvaluatorCodes,
            "excludedEvaluatorCodes"
        ));
        List<PushProfileCatalogContracts.EvaluatorSelection> selected =
            List.copyOf(Objects.requireNonNull(
                selectedBindings,
                "selectedBindings"
            )).stream().filter(binding -> !excluded.contains(
                binding.evaluatorCode()
            )).filter(binding -> !FORMULA_SCHEMA_VERSION.equals(
                required.schemaVersion()
            ) || Boolean.TRUE.equals(binding.enabled())).toList();
        ScoreFormulaDefinition normalized = normalizeRetiredSingletonGroups(
            required
        );
        Set<String> formulaCodes = normalized.evaluatorWeights().stream()
            .map(EvaluatorWeight::evaluatorCode)
            .collect(java.util.stream.Collectors.toUnmodifiableSet());
        List<PushProfileCatalogContracts.EvaluatorSelection> unassigned =
            selected.stream()
                .filter(binding -> !formulaCodes.contains(
                    binding.evaluatorCode()
                ))
                .toList();
        if (unassigned.isEmpty()) {
            return normalized;
        }
        if (normalized.evaluatorWeights().size() + unassigned.size()
            > MAX_SCORE_EVALUATORS) {
            throw new IllegalArgumentException(
                "selected evaluators cannot fit into the score evaluator limit"
            );
        }

        List<ScoreGroup> groups = new ArrayList<>(normalized.groups());
        List<EvaluatorWeight> evaluatorWeights = new ArrayList<>(
            normalized.evaluatorWeights()
        );
        for (PushProfileCatalogContracts.EvaluatorSelection binding :
            unassigned) {
            TopLevelContributor source = heaviestReducibleContributor(
                normalized,
                groups,
                evaluatorWeights
            );
            if (source == null) {
                throw new IllegalArgumentException(
                    "formula cannot reserve weight for a standalone evaluator"
                );
            }
            if (source.groupIndex() >= 0) {
                ScoreGroup group = groups.get(source.groupIndex());
                groups.set(source.groupIndex(), new ScoreGroup(
                    group.groupId(),
                    group.label(),
                    group.weight() - 1,
                    group.order(),
                    group.aggregation(),
                    group.participatesInCalculation(),
                    group.enabled()
                ));
            } else {
                int evaluatorIndex = source.evaluatorIndex();
                EvaluatorWeight evaluator = evaluatorWeights.get(
                    evaluatorIndex
                );
                evaluatorWeights.set(evaluatorIndex, new EvaluatorWeight(
                    evaluator.evaluatorCode(),
                    evaluator.evaluatorVersionId(),
                    null,
                    evaluator.weight() - 1,
                    evaluator.aggregation(),
                    evaluator.participatesInCalculation(),
                    evaluator.enabled()
                ));
            }
            evaluatorWeights.add(new EvaluatorWeight(
                binding.evaluatorCode(),
                binding.evaluatorVersionId(),
                null,
                1,
                EvaluatorAggregation.AVERAGE,
                true,
                normalized.schemaVersion().equals(FORMULA_SCHEMA_VERSION)
                    ? binding.enabled() : null
            ));
        }
        return new ScoreFormulaDefinition(
            normalized.schemaVersion(),
            normalized.reducer(),
            groups,
            evaluatorWeights,
            normalized.missingResultPolicy(),
            normalized.minimumCoverage(),
            normalized.displayBands(),
            normalized.roundingPolicy(),
            normalized.scoreBandOverrides()
        );
    }

    private static TopLevelContributor heaviestReducibleContributor(
        ScoreFormulaDefinition formula,
        List<ScoreGroup> groups,
        List<EvaluatorWeight> evaluators
    ) {
        TopLevelContributor best = null;
        for (int index = 0; index < groups.size(); index++) {
            ScoreGroup candidate = groups.get(index);
            if (FORMULA_SCHEMA_VERSION.equals(formula.schemaVersion())
                && (!formula.isEnabled(candidate)
                    || !Boolean.TRUE.equals(
                        candidate.participatesInCalculation()
                    ))) {
                continue;
            }
            if (candidate.weight() <= 1 || best != null
                && candidate.weight() <= best.weight()) {
                continue;
            }
            best = new TopLevelContributor(index, -1, candidate.weight());
        }
        for (int index = 0; index < evaluators.size(); index++) {
            EvaluatorWeight candidate = evaluators.get(index);
            if (FORMULA_SCHEMA_VERSION.equals(formula.schemaVersion())
                && (!formula.isEnabled(candidate)
                    || !Boolean.TRUE.equals(
                        candidate.participatesInCalculation()
                    ))) {
                continue;
            }
            if (candidate.groupId() != null || candidate.weight() <= 1
                || best != null && candidate.weight() <= best.weight()) {
                continue;
            }
            // Explicit groups win ties so adding a standalone evaluator does
            // not unexpectedly alter an already independent participant.
            if (best == null) {
                best = new TopLevelContributor(-1, index, candidate.weight());
            }
        }
        return best;
    }

    private static ScoreFormulaDefinition normalizeRetiredSingletonGroups(
        ScoreFormulaDefinition definition
    ) {
        if (FORMULA_SCHEMA_VERSION.equals(definition.schemaVersion())) {
            return definition;
        }
        List<ScoreGroup> retired = definition.groups().stream()
            .filter(group -> group.groupId().startsWith(
                RETIRED_SINGLETON_GROUP_ID_PREFIX
            ))
            .toList();
        if (retired.isEmpty()) {
            return definition;
        }
        Set<String> retiredIds = retired.stream()
            .map(ScoreGroup::groupId)
            .collect(java.util.stream.Collectors.toSet());
        List<ScoreGroup> groups = definition.groups().stream()
            .filter(group -> !retiredIds.contains(group.groupId()))
            .toList();
        List<EvaluatorWeight> weights = new ArrayList<>();
        for (EvaluatorWeight weight : definition.evaluatorWeights()) {
            ScoreGroup retiredGroup = retired.stream()
                .filter(group -> group.groupId().equals(weight.groupId()))
                .findFirst()
                .orElse(null);
            if (retiredGroup == null) {
                weights.add(weight);
                continue;
            }
            long memberCount = definition.evaluatorWeights().stream()
                .filter(candidate -> retiredGroup.groupId().equals(
                    candidate.groupId()
                ))
                .count();
            if (memberCount != 1) {
                throw new IllegalArgumentException(
                    "retired singleton group must contain exactly one evaluator"
                );
            }
            weights.add(new EvaluatorWeight(
                weight.evaluatorCode(),
                weight.evaluatorVersionId(),
                null,
                retiredGroup.weight(),
                weight.aggregation(),
                Boolean.TRUE.equals(weight.participatesInCalculation())
                    && Boolean.TRUE.equals(
                        retiredGroup.participatesInCalculation()
                    ),
                weight.enabled()
            ));
        }
        return new ScoreFormulaDefinition(
            definition.schemaVersion(),
            definition.reducer(),
            groups,
            weights,
            definition.missingResultPolicy(),
            definition.minimumCoverage(),
            definition.displayBands(),
            definition.roundingPolicy(),
            definition.scoreBandOverrides()
        );
    }

    /** Converts a frozen v2 definition only when creating a new mutable draft. */
    public static ScoreFormulaDefinition forNewDraft(
        ScoreFormulaDefinition source
    ) {
        if (source == null || FORMULA_SCHEMA_VERSION.equals(
            source.schemaVersion()
        )) {
            return source;
        }
        return new ScoreFormulaDefinition(
            FORMULA_SCHEMA_VERSION,
            source.reducer(),
            source.groups().stream().map(group -> new ScoreGroup(
                group.groupId(), group.label(), group.weight(),
                group.order(), group.aggregation(),
                group.participatesInCalculation(), true
            )).toList(),
            source.evaluatorWeights().stream().map(weight ->
                new EvaluatorWeight(
                    weight.evaluatorCode(), weight.evaluatorVersionId(),
                    weight.groupId(), weight.weight(),
                    weight.aggregation(),
                    weight.participatesInCalculation(), true
                )
            ).toList(),
            source.missingResultPolicy(),
            source.minimumCoverage(),
            source.displayBands(),
            source.roundingPolicy(),
            source.scoreBandOverrides()
        );
    }

    private record TopLevelContributor(
        int groupIndex,
        int evaluatorIndex,
        int weight
    ) {
    }
}
