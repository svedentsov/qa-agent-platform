package com.svedentsov.qa.pushquality.api;

import com.svedentsov.qa.pushquality.application.PushScoreFormulaPreviewService;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.svedentsov.qa.pushquality.domain.PushDecisionPolicyRuntimeContracts
    .ScenarioEvaluatorCell;
import com.svedentsov.qa.pushquality.domain.PushDecisionPolicyRuntimeContracts
    .ScenarioExecutionState;
import com.svedentsov.qa.pushquality.domain.PushDecisionPolicyRuntimeContracts
    .ScenarioSignals;
import com.svedentsov.qa.pushquality.domain.PushDeterministicRuleContracts
    .Severity;
import com.svedentsov.qa.pushquality.domain.numeric.PushScoreFormulaContracts.EvaluatorWeight;
import com.svedentsov.qa.pushquality.domain.numeric.PushScoreDecisionPolicyContracts.ScoreDecisionPolicy;
import com.svedentsov.qa.pushquality.domain.numeric.PushScoreFormulaContracts.ScoreFormulaDefinition;
import com.svedentsov.qa.pushquality.domain.numeric.PushScoreSnapshotContracts.ScoreFormulaPreview;
import com.svedentsov.qa.pushquality.domain.StrictJsonInput;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Mono;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * Calculates formula examples through the same backend authority as audits.
 */
@RestController
@RequestMapping("/api/v1/projects/{projectId}")
@Tag(name = "Push Quality Profile Builder")
public final class PushScoreFormulaPreviewController {

    private final PushScoreFormulaPreviewService service;

    public PushScoreFormulaPreviewController(
        PushScoreFormulaPreviewService service
    ) {
        this.service = Objects.requireNonNull(service, "service");
    }

    @Operation(operationId = "previewPushProfileScoreFormula")
    @PostMapping(
        value = "/push-evaluation-profile-score-formula/preview",
        consumes = MediaType.APPLICATION_JSON_VALUE,
        produces = MediaType.APPLICATION_JSON_VALUE
    )
    public Mono<ResponseEntity<ScoreFormulaPreview>> preview(
        @PathVariable UUID projectId,
        @Valid @RequestBody PreviewScoreFormulaRequest request
    ) {
        return service.preview(
                projectId,
                request.formula(),
                request.evaluatorScores(),
                request.decisionPolicy(),
                scenarioCells(request),
                request.scenario() == null
                    ? null
                    : request.scenario().signals().runtimeSignals()
            )
            .map(value -> ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(value));
    }

    public record PreviewScoreFormulaRequest(
        @NotNull ScoreFormulaDefinition formula,
        @JsonInclude(JsonInclude.Include.NON_NULL)
        Map<String, BigDecimal> evaluatorScores,
        @JsonInclude(JsonInclude.Include.NON_NULL)
        ScoreDecisionPolicy decisionPolicy,
        @JsonInclude(JsonInclude.Include.NON_NULL)
        PreviewScoreScenario scenario
    ) implements StrictJsonInput {

        public PreviewScoreFormulaRequest(
            ScoreFormulaDefinition formula,
            Map<String, BigDecimal> evaluatorScores
        ) {
            this(formula, evaluatorScores, null, null);
        }

        public PreviewScoreFormulaRequest {
            Objects.requireNonNull(formula, "formula");
            evaluatorScores = evaluatorScores == null
                ? null
                : Map.copyOf(evaluatorScores);
            if ((evaluatorScores == null) == (scenario == null)) {
                throw new IllegalArgumentException(
                    "exactly one of evaluatorScores or scenario is required"
                );
            }
            if (scenario != null && decisionPolicy == null) {
                throw new IllegalArgumentException(
                    "scenario preview requires decisionPolicy"
                );
            }
            if (evaluatorScores != null && decisionPolicy != null) {
                throw new IllegalArgumentException(
                    "decisionPolicy requires typed scenario inputs"
                );
            }
        }
    }

    public record PreviewScoreScenario(
        @NotNull List<PreviewScenarioEvaluatorCell> evaluatorResults,
        @NotNull PreviewScenarioSignals signals
    ) implements StrictJsonInput {

        public PreviewScoreScenario {
            evaluatorResults = List.copyOf(Objects.requireNonNull(
                evaluatorResults,
                "evaluatorResults"
            ));
            Objects.requireNonNull(signals, "signals");
            if (evaluatorResults.isEmpty() || evaluatorResults.size() > 120
                || evaluatorResults.stream().map(
                    PreviewScenarioEvaluatorCell::evaluatorCode
                ).distinct().count() != evaluatorResults.size()) {
                throw new IllegalArgumentException(
                    "scenario evaluator results must be unique and bounded"
                );
            }
        }
    }

    public record PreviewScenarioEvaluatorCell(
        String evaluatorCode,
        @JsonInclude(JsonInclude.Include.NON_NULL)
        UUID evaluatorVersionId,
        ScenarioExecutionState executionState,
        @JsonInclude(JsonInclude.Include.NON_NULL)
        BigDecimal rawScore
    ) implements StrictJsonInput {

        public PreviewScenarioEvaluatorCell {
            evaluatorCode = Objects.requireNonNull(
                evaluatorCode,
                "evaluatorCode"
            ).trim().toUpperCase(java.util.Locale.ROOT);
            if (!evaluatorCode.matches("[A-Z][A-Z0-9_]{0,119}")) {
                throw new IllegalArgumentException(
                    "evaluatorCode is invalid"
                );
            }
            Objects.requireNonNull(executionState, "executionState");
            if ((executionState == ScenarioExecutionState.COMPLETED)
                != (rawScore != null)
                || rawScore != null && (
                    rawScore.compareTo(BigDecimal.ZERO) < 0
                        || rawScore.compareTo(BigDecimal.ONE) > 0
                        || rawScore.stripTrailingZeros().scale() > 4
                )) {
                throw new IllegalArgumentException(
                    "scenario score does not match executionState"
                );
            }
        }
    }

    public record PreviewScenarioSignals(
        boolean semanticIncomplete,
        boolean requiresHumanReview,
        @JsonInclude(JsonInclude.Include.NON_NULL)
        Severity maximumSeverity,
        boolean deterministicCriticalHardGate,
        boolean evidencePresent
    ) implements StrictJsonInput {

        public PreviewScenarioSignals {
            if (deterministicCriticalHardGate && !evidencePresent) {
                throw new IllegalArgumentException(
                    "deterministic hard gate requires evidencePresent"
                );
            }
            new ScenarioSignals(
                semanticIncomplete,
                requiresHumanReview,
                maximumSeverity,
                deterministicCriticalHardGate
            );
        }

        private ScenarioSignals runtimeSignals() {
            return new ScenarioSignals(
                semanticIncomplete,
                requiresHumanReview,
                maximumSeverity,
                deterministicCriticalHardGate
            );
        }
    }

    private static List<ScenarioEvaluatorCell> scenarioCells(
        PreviewScoreFormulaRequest request
    ) {
        if (request.scenario() == null) {
            return null;
        }
        Map<String, UUID> formulaVersions = request.formula()
            .evaluatorWeights().stream().collect(
                java.util.stream.Collectors.toMap(
                    EvaluatorWeight::evaluatorCode,
                    EvaluatorWeight::evaluatorVersionId
                )
            );
        return request.scenario().evaluatorResults().stream().map(cell -> {
            UUID formulaVersion = formulaVersions.get(cell.evaluatorCode());
            UUID exactVersion = cell.evaluatorVersionId() == null
                ? formulaVersion
                : cell.evaluatorVersionId();
            if (exactVersion == null) {
                throw new IllegalArgumentException(
                    "advisory scenario evaluatorVersionId is required"
                );
            }
            return new ScenarioEvaluatorCell(
                cell.evaluatorCode(),
                exactVersion,
                cell.executionState(),
                cell.rawScore()
            );
        }).toList();
    }
}
