package com.svedentsov.qa.agentops.application.service;

import com.svedentsov.qa.agentops.api.dto.response.ScorecardResponse;
import com.svedentsov.qa.agentops.api.dto.response.ScoringSimulationResponse;
import com.svedentsov.qa.agentops.domain.lineage.entity.AgentOpsEvidenceLink;
import com.svedentsov.qa.agentops.domain.lineage.repository.AgentOpsEvidenceLinkRepository;
import com.svedentsov.qa.agentops.domain.supportquality.entity.AgentOpsEvaluationRunScenario;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class AgentOpsScenarioEvidenceService {

    private static final BigDecimal ONE_HUNDRED = BigDecimal.valueOf(100);

    private final AgentOpsEvidenceLinkRepository evidenceLinkRepository;
    private final AgentOpsJsonService jsonService;

    public Mono<Void> ensureScenarioEvidence(
            UUID runId,
            ScorecardResponse scorecard,
            List<AgentOpsEvaluationRunScenario> scenarios
    ) {
        if (runId == null || scorecard == null || scorecard.id() == null || scenarios == null || scenarios.isEmpty()) {
            return Mono.empty();
        }
        List<ScoringSimulationResponse.MetricScoreDto> metricScores = scorecard.metricScores() == null
                ? List.of()
                : scorecard.metricScores();
        if (metricScores.isEmpty()) {
            return Mono.empty();
        }
        return Flux.fromIterable(metricScores)
                .concatMap(score -> Flux.fromIterable(scenarios)
                        .concatMap(scenario -> upsertEvidenceLink(runId, scorecard, score, scenario)))
                .then();
    }

    private Mono<AgentOpsEvidenceLink> upsertEvidenceLink(
            UUID runId,
            ScorecardResponse scorecard,
            ScoringSimulationResponse.MetricScoreDto score,
            AgentOpsEvaluationRunScenario scenario
    ) {
        String objectRef = objectRef(scenario);
        OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
        return evidenceLinkRepository.findByRunIdAndMetricCodeAndObjectRef(runId, score.metricCode(), objectRef)
                .next()
                .switchIfEmpty(Mono.fromSupplier(() -> AgentOpsEvidenceLink.builder()
                        .runId(runId)
                        .scorecardId(scorecard.id())
                        .metricCode(score.metricCode())
                        .objectRef(objectRef)
                        .createdAt(now)
                        .build()))
                .map(existing -> merge(existing, scorecard, score, scenario, objectRef, now))
                .flatMap(evidenceLinkRepository::save);
    }

    private AgentOpsEvidenceLink merge(
            AgentOpsEvidenceLink link,
            ScorecardResponse scorecard,
            ScoringSimulationResponse.MetricScoreDto score,
            AgentOpsEvaluationRunScenario scenario,
            String objectRef,
            OffsetDateTime now
    ) {
        BigDecimal coverage = coverage(scenario, score);
        String relationStatus = relationStatus(scenario, coverage);
        String missingReason = missingReason(scenario, score, relationStatus);
        Map<String, Object> metadata = metadata(scorecard, score, scenario, objectRef, relationStatus, coverage, missingReason);
        boolean reviewed = link.isVerified() || hasText(link.getReviewerId()) || hasText(link.getReviewerNote());

        link.setRunId(scorecard.runId());
        link.setScorecardId(scorecard.id());
        link.setMetricCode(score.metricCode());
        link.setSignalCode("support_quality_run_scenario");
        link.setObjectType("run_scenario");
        link.setObjectRef(objectRef);
        link.setRelationType("supports");
        if (!reviewed) {
            link.setRelationStatus(relationStatus);
            link.setCoveragePercent(coverage);
            link.setVerified("supported".equals(relationStatus));
        }
        link.setRequired(true);
        link.setMetadata(jsonService.toJson(metadata));
        if (link.getCreatedAt() == null) {
            link.setCreatedAt(now);
        }
        link.setUpdatedAt(now);
        return link;
    }

    private Map<String, Object> metadata(
            ScorecardResponse scorecard,
            ScoringSimulationResponse.MetricScoreDto score,
            AgentOpsEvaluationRunScenario scenario,
            String objectRef,
            String relationStatus,
            BigDecimal coverage,
            String missingReason
    ) {
        Map<String, Object> metadata = new LinkedHashMap<>();
        metadata.put("persistenceSource", "support_quality_scenario_evidence");
        metadata.put("sourceRef", scenario.getId() == null ? objectRef : scenario.getId().toString());
        metadata.put("sourceType", "agentops_evaluation_run_scenario");
        metadata.put("targetRef", objectRef);
        metadata.put("targetType", "run_scenario");
        metadata.put("scorecardId", scorecard.id());
        metadata.put("scenarioId", scenario.getScenarioId());
        metadata.put("runScenarioId", scenario.getId());
        metadata.put("metricCode", score.metricCode());
        metadata.put("metricName", score.metricName());
        metadata.put("metricStatus", score.status());
        metadata.put("relationStatus", relationStatus);
        metadata.put("coveragePercent", coverage);
        metadata.put("scenarioStatus", scenario.getStatus());
        metadata.put("scenarioVerdict", scenario.getVerdict());
        metadata.put("scenarioScore", scenario.getScore());
        metadata.put("riskLevel", scenario.getRiskLevel());
        if (hasText(missingReason)) {
            metadata.put("missingReason", missingReason);
        }
        return metadata;
    }

    private String objectRef(AgentOpsEvaluationRunScenario scenario) {
        if (scenario.getId() != null) {
            return scenario.getId().toString();
        }
        if (scenario.getScenarioId() != null) {
            return scenario.getScenarioId().toString();
        }
        return "run_scenario";
    }

    private BigDecimal coverage(
            AgentOpsEvaluationRunScenario scenario,
            ScoringSimulationResponse.MetricScoreDto score
    ) {
        BigDecimal scenarioScore = scenario.getScore();
        if (scenarioScore != null) {
            return normalizePercent(scenarioScore);
        }
        if (score.normalizedScore() != null) {
            return normalizePercent(score.normalizedScore());
        }
        return BigDecimal.ZERO.setScale(2);
    }

    private BigDecimal normalizePercent(BigDecimal value) {
        BigDecimal normalized = value.compareTo(BigDecimal.ONE) <= 0 ? value.multiply(ONE_HUNDRED) : value;
        return normalized.max(BigDecimal.ZERO).min(ONE_HUNDRED).setScale(2, java.math.RoundingMode.HALF_UP);
    }

    private String relationStatus(AgentOpsEvaluationRunScenario scenario, BigDecimal coverage) {
        if (!"completed".equalsIgnoreCase(scenario.getStatus())) {
            return "missing";
        }
        return coverage.compareTo(BigDecimal.valueOf(80)) >= 0 ? "supported" : "weak";
    }

    private String missingReason(
            AgentOpsEvaluationRunScenario scenario,
            ScoringSimulationResponse.MetricScoreDto score,
            String relationStatus
    ) {
        if ("supported".equals(relationStatus)) {
            return null;
        }
        Map<String, Object> metadata = jsonService.toMap(scenario.getMetadata());
        Object error = metadata.get("errorMessage");
        if (error != null && hasText(error.toString())) {
            return error.toString();
        }
        if (hasText(score.reason())) {
            return score.reason();
        }
        if ("missing".equals(relationStatus)) {
            return "Сценарий запуска не завершился успешно, evidence-связь требует проверки.";
        }
        return "Покрытие сценария ниже порога уверенной связи.";
    }

    private boolean hasText(String value) {
        return value != null && !value.trim().isEmpty();
    }
}
