package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.iam.security.PermissionDecisionService;
import com.svedentsov.qa.pushquality.domain.PushDecisionPolicyRuntimeContracts
    .PolicyScenarioResult;
import com.svedentsov.qa.pushquality.domain.PushDecisionPolicyRuntimeContracts
    .ScenarioEvaluatorCell;
import com.svedentsov.qa.pushquality.domain.PushDecisionPolicyRuntimeContracts
    .ScenarioSignals;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorResultContracts
    .EvaluatorResultEnvelope;
import com.svedentsov.qa.pushquality.domain.PushNumericScoringContracts
    .FormulaPreviewEvaluator;
import com.svedentsov.qa.pushquality.domain.PushNumericScoringContracts
    .FormulaPreviewGroup;
import com.svedentsov.qa.pushquality.domain.PushNumericScoringContracts
    .ScoreDecisionPolicy;
import com.svedentsov.qa.pushquality.domain.PushNumericScoringContracts
    .ScoreDecisionPolicySnapshot;
import com.svedentsov.qa.pushquality.domain.PushNumericScoringContracts
    .ScoreFormulaDefinition;
import com.svedentsov.qa.pushquality.domain.PushNumericScoringContracts
    .ScoreFormulaPreview;
import com.svedentsov.qa.pushquality.domain.PushNumericScoringContracts
    .ScoreFormulaSnapshot;
import com.svedentsov.qa.pushquality.domain.PushNumericScoringContracts
    .ScoreGroup;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

import static com.svedentsov.qa.iam.domain.IamPermissionCatalog
    .PUSH_QUALITY_PROFILE_EDIT;
import static com.svedentsov.qa.pushquality.domain
    .PushNumericScoringContracts.DECISION_POLICY_PREVIEW_VERSION;
import static com.svedentsov.qa.pushquality.domain
    .PushNumericScoringContracts.FORMULA_PREVIEW_VERSION;

/**
 * Authorized server-side preview for the profile formula editor.
 */
@Service
public final class PushScoreFormulaPreviewService {

    private final PushProjectScopeAuthorizer projectAuthorizer;
    private final PermissionDecisionService permissions;
    private final PushProfilePublicationCompiler compiler;
    private final PushDecisionPolicyScenarioEvaluator scenarioEvaluator;

    public PushScoreFormulaPreviewService(
        PushProjectScopeAuthorizer projectAuthorizer,
        PermissionDecisionService permissions,
        PushProfilePublicationCompiler compiler,
        PushDecisionPolicyScenarioEvaluator scenarioEvaluator
    ) {
        this.projectAuthorizer = Objects.requireNonNull(
            projectAuthorizer,
            "projectAuthorizer"
        );
        this.permissions = Objects.requireNonNull(
            permissions,
            "permissions"
        );
        this.compiler = Objects.requireNonNull(compiler, "compiler");
        this.scenarioEvaluator = Objects.requireNonNull(
            scenarioEvaluator,
            "scenarioEvaluator"
        );
    }

    public Mono<ScoreFormulaPreview> preview(
        UUID projectId,
        ScoreFormulaDefinition definition,
        Map<String, BigDecimal> evaluatorScores
    ) {
        Objects.requireNonNull(projectId, "projectId");
        Objects.requireNonNull(definition, "definition");
        Objects.requireNonNull(evaluatorScores, "evaluatorScores");
        return projectAuthorizer.requireProjectAccess(projectId)
            .flatMap(ignored -> permissions.require(
                PUSH_QUALITY_PROFILE_EDIT
            ))
            .then(Mono.fromSupplier(() -> calculate(
                definition,
                evaluatorScores
            )));
    }

    public Mono<ScoreFormulaPreview> preview(
        UUID projectId,
        ScoreFormulaDefinition definition,
        Map<String, BigDecimal> evaluatorScores,
        ScoreDecisionPolicy decisionPolicy,
        List<ScenarioEvaluatorCell> scenarioCells,
        ScenarioSignals signals
    ) {
        Objects.requireNonNull(projectId, "projectId");
        Objects.requireNonNull(definition, "definition");
        boolean legacyScores = evaluatorScores != null;
        boolean scenario = scenarioCells != null;
        if (legacyScores == scenario) {
            throw new IllegalArgumentException(
                "exactly one preview input path is required"
            );
        }
        if (scenario && decisionPolicy == null) {
            throw new IllegalArgumentException(
                "scenario preview requires a decision policy"
            );
        }
        if (legacyScores && decisionPolicy != null) {
            throw new IllegalArgumentException(
                "decision policy preview requires typed scenario inputs"
            );
        }
        return projectAuthorizer.requireProjectAccess(projectId)
            .flatMap(ignored -> permissions.require(
                PUSH_QUALITY_PROFILE_EDIT
            ))
            .then(Mono.fromSupplier(() -> {
                if (legacyScores) {
                    return calculate(
                        definition,
                        Objects.requireNonNull(
                            evaluatorScores,
                            "evaluatorScores"
                        )
                    );
                }
                ScoreFormulaSnapshot formula = compiler
                    .compileScoreFormula(definition);
                ScoreDecisionPolicySnapshot policy = compiler
                    .compileDecisionPolicy(decisionPolicy);
                List<ScenarioEvaluatorCell> cells = validateScenario(
                    definition,
                    scenarioCells
                );
                decisionPolicy.validateAgainst(
                    definition,
                    cells.stream().map(
                        ScenarioEvaluatorCell::evaluatorCode
                    ).collect(java.util.stream.Collectors.toUnmodifiableSet())
                );
                return policyPreview(
                    definition,
                    decisionPolicy,
                    scenarioEvaluator.evaluate(
                        formula,
                        policy,
                        cells,
                        signals == null ? ScenarioSignals.none() : signals
                    ),
                    signals == null ? ScenarioSignals.none() : signals
                );
            }));
    }

    private ScoreFormulaPreview calculate(
        ScoreFormulaDefinition definition,
        Map<String, BigDecimal> evaluatorScores
    ) {
        ScoreFormulaSnapshot formula = compiler.compileScoreFormula(
            definition
        );
        var result = PushNumericScoreFormulaEngine.calculatePreview(
            formula,
            evaluatorScores
        );
        Map<String, ScoreGroup> groups = definition.groups().stream()
            .collect(java.util.stream.Collectors.toMap(
                ScoreGroup::groupId,
                group -> group
            ));
        return new ScoreFormulaPreview(
            FORMULA_PREVIEW_VERSION,
            result.engineVersion(),
            result.formulaDigest(),
            result.score(),
            result.displayScore(),
            result.bandCode(),
            result.groups().stream().map(group -> {
                ScoreGroup definitionGroup = groups.get(group.groupId());
                BigDecimal contribution = group.score().multiply(
                    BigDecimal.valueOf(definitionGroup.weight())
                ).movePointLeft(2).stripTrailingZeros();
                BigDecimal display = group.score()
                    .multiply(BigDecimal.valueOf(100))
                    .setScale(
                        definition.roundingPolicy().displayScale(),
                        definition.roundingPolicy().javaMode()
                    );
                return new FormulaPreviewGroup(
                    group.groupId(),
                    definitionGroup.label(),
                    group.configuredWeight(),
                    group.score(),
                    display,
                    contribution
                );
            }).toList(),
            result.evaluatorContributions().stream().map(contribution ->
                new FormulaPreviewEvaluator(
                    contribution.evaluatorCode(),
                    contribution.evaluatorVersionId(),
                    contribution.groupId(),
                    contribution.rawScore(),
                    contribution.effectiveWeight(),
                    contribution.weightedContribution()
                )
            ).toList()
        );
    }

    private static List<ScenarioEvaluatorCell> validateScenario(
        ScoreFormulaDefinition definition,
        List<ScenarioEvaluatorCell> cells
    ) {
        List<ScenarioEvaluatorCell> exact = List.copyOf(
            Objects.requireNonNull(cells, "scenarioCells")
        );
        Map<String, com.svedentsov.qa.pushquality.domain
            .PushNumericScoringContracts.EvaluatorWeight> formulaByCode =
            definition.evaluatorWeights().stream().collect(
                java.util.stream.Collectors.toMap(
                    value -> value.evaluatorCode(),
                    value -> value
                )
            );
        Map<String, ScenarioEvaluatorCell> unique = new LinkedHashMap<>();
        for (ScenarioEvaluatorCell cell : exact) {
            if (unique.put(cell.evaluatorCode(), cell) != null) {
                throw new IllegalArgumentException(
                    "scenario evaluator codes must be unique"
                );
            }
            var formulaWeight = formulaByCode.get(cell.evaluatorCode());
            if (formulaWeight != null
                && !formulaWeight.evaluatorVersionId().equals(
                    cell.evaluatorVersionId()
                )) {
                throw new IllegalArgumentException(
                    "scenario evaluator version must match the formula"
                );
            }
        }
        if (!unique.keySet().containsAll(formulaByCode.keySet())) {
            throw new IllegalArgumentException(
                "scenario must represent every formula evaluator"
            );
        }
        return exact;
    }

    private static ScoreFormulaPreview policyPreview(
        ScoreFormulaDefinition definition,
        ScoreDecisionPolicy decisionPolicy,
        PolicyScenarioResult result,
        ScenarioSignals signals
    ) {
        var score = result.scoreSnapshot();
        Map<String, ScoreGroup> groups = definition.groups().stream()
            .collect(java.util.stream.Collectors.toMap(
                ScoreGroup::groupId,
                group -> group
            ));
        Map<String, EvaluatorResultEnvelope> resultByCode =
            result.evaluatorResults().stream().collect(
                java.util.stream.Collectors.toMap(
                    EvaluatorResultEnvelope::evaluatorCode,
                    value -> value
                )
            );
        List<FormulaPreviewGroup> previewGroups = score.groups().stream()
            .map(group -> {
                ScoreGroup configured = groups.get(group.groupId());
                BigDecimal contribution = group.score() == null
                    ? null
                    : group.score().multiply(
                        BigDecimal.valueOf(configured.weight())
                    ).movePointLeft(2).stripTrailingZeros();
                BigDecimal display = group.score() == null
                    ? null
                    : group.score().multiply(BigDecimal.valueOf(100))
                        .setScale(
                            definition.roundingPolicy().displayScale(),
                            definition.roundingPolicy().javaMode()
                        );
                return new FormulaPreviewGroup(
                    group.groupId(),
                    configured.label(),
                    group.configuredWeight(),
                    group.score(),
                    display,
                    contribution,
                    group.coverage(),
                    group.applicableWeight(),
                    group.completedWeight(),
                    group.failedWeight(),
                    group.notApplicableWeight()
                );
            }).toList();
        Map<String, FormulaPreviewEvaluator> contributions =
            new LinkedHashMap<>();
        score.evaluatorContributions().forEach(contribution -> {
            EvaluatorResultEnvelope envelope = resultByCode.get(
                contribution.evaluatorCode()
            );
            contributions.put(
                contribution.evaluatorCode(),
                new FormulaPreviewEvaluator(
                    contribution.evaluatorCode(),
                    contribution.evaluatorVersionId(),
                    contribution.groupId(),
                    contribution.rawScore(),
                    contribution.effectiveWeight(),
                    contribution.weightedContribution(),
                    contribution.applicability().name(),
                    contribution.executionStatus().name(),
                    envelope == null ? null : envelope.safeSummaryCode()
                )
            );
        });
        result.evaluatorResults().forEach(envelope ->
            contributions.computeIfAbsent(
                envelope.evaluatorCode(),
                ignored -> new FormulaPreviewEvaluator(
                    envelope.evaluatorCode(),
                    envelope.evaluatorVersionId(),
                    "ADVISORY",
                    envelope.rawScore(),
                    null,
                    null,
                    envelope.applicability().name(),
                    envelope.executionStatus().name(),
                    envelope.safeSummaryCode()
                )
            )
        );
        LinkedHashSet<String> reasons = new LinkedHashSet<>();
        if (score.state() != com.svedentsov.qa.pushquality.domain
            .PushNumericScoringContracts.ScoreState.COMPLETE) {
            reasons.add("SCORE_" + score.state().name());
        }
        result.evaluatorResults().stream()
            .filter(value -> value.executionStatus()
                != com.svedentsov.qa.pushquality.domain
                .PushEvaluatorResultContracts.EvaluatorExecutionStatus
                .COMPLETED)
            .map(EvaluatorResultEnvelope::safeSummaryCode)
            .filter(Objects::nonNull)
            .forEach(reasons::add);
        result.rowDecision().provenance().firedFloors().forEach(floor ->
            reasons.add(
                "FLOOR_" + floor.state().name() + '_'
                    + floor.scope().name() + '_' + floor.target()
            )
        );
        if (signals.semanticIncomplete()) {
            reasons.add("SEMANTIC_INCOMPLETE");
        }
        if (signals.requiresHumanReview()) {
            reasons.add("HUMAN_REVIEW_REQUIRED");
        }
        if (signals.maximumSeverity() != null) {
            reasons.add("FINDING_" + signals.maximumSeverity().name());
        }
        if (signals.deterministicCriticalHardGate()) {
            reasons.add("DETERMINISTIC_CRITICAL_HARD_GATE");
        }
        if (reasons.isEmpty()) {
            reasons.add("POLICY_BAND_"
                + result.rowDecision().provenance().policyVerdict().name());
        }
        return new ScoreFormulaPreview(
            DECISION_POLICY_PREVIEW_VERSION,
            score.engineVersion(),
            score.formulaDigest(),
            score.score(),
            score.displayScore(),
            score.bandCode(),
            previewGroups,
            List.copyOf(contributions.values()),
            score.state(),
            score.coverage(),
            result.rowDecision().decision().verdict(),
            result.rowDecision().provenance(),
            List.copyOf(reasons),
            decisionPolicy.schemaVersion(),
            result.rowDecision().provenance().policyDigest()
        );
    }
}
