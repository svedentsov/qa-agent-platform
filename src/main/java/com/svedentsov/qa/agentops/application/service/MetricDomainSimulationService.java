package com.svedentsov.qa.agentops.application.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.svedentsov.qa.agentops.api.dto.request.ScoringSimulationRequest;
import com.svedentsov.qa.agentops.api.dto.response.ScoringSimulationResponse;
import com.svedentsov.qa.agentops.domain.evaluation.entity.AgentOpsEvaluationModel;
import com.svedentsov.qa.agentops.domain.evaluation.repository.AgentOpsEvaluationModelRepository;
import com.svedentsov.qa.agentops.domain.scoring.entity.AgentOpsScorecard;
import com.svedentsov.qa.agentops.domain.scoring.repository.AgentOpsScorecardRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class MetricDomainSimulationService {

    private static final TypeReference<List<ScoringSimulationResponse.MetricScoreDto>> METRIC_SCORE_LIST =
            new TypeReference<>() {
            };

    private final AgentOpsEvaluationModelRepository modelRepository;
    private final AgentOpsScorecardRepository scorecardRepository;
    private final ScoringSimulationService scoringSimulationService;
    private final AgentOpsJsonService jsonService;

    public Mono<ScoringSimulationResponse> simulate(String domainCode, ScoringSimulationRequest request) {
        if (domainCode == null || domainCode.isBlank()) {
            return Mono.error(new IllegalArgumentException("Код домена обязателен"));
        }
        ScoringSimulationRequest sourceRequest = request == null
                ? ScoringSimulationRequest.builder().build()
                : request;
        return resolveModelVersionId(domainCode.trim(), sourceRequest.projectId())
                .flatMap(modelVersionId -> resolveSimulationRequest(modelVersionId, sourceRequest)
                        .flatMap(resolvedRequest -> scoringSimulationService.simulate(modelVersionId, resolvedRequest)));
    }

    private Mono<UUID> resolveModelVersionId(String domainCode, UUID projectId) {
        return modelRepository.findDomainProfiles(projectId, domainCode)
                .filter(this::isRunnableModel)
                .collectList()
                .flatMap(models -> {
                    UUID publishedVersionId = models.stream()
                            .map(AgentOpsEvaluationModel::getPublishedVersionId)
                            .filter(id -> id != null)
                            .findFirst()
                            .orElse(null);
                    if (publishedVersionId != null) {
                        return Mono.just(publishedVersionId);
                    }
                    return models.stream()
                            .map(AgentOpsEvaluationModel::getDraftVersionId)
                            .filter(id -> id != null)
                            .findFirst()
                            .map(Mono::just)
                            .orElseGet(() -> Mono.error(new IllegalArgumentException(
                                    "Для домена " + domainCode + " нет профиля с опубликованной или черновой версией модели"
                            )));
                });
    }

    private boolean isRunnableModel(AgentOpsEvaluationModel model) {
        if (model == null || model.getArchivedAt() != null) {
            return false;
        }
        String status = model.getStatus();
        return status == null
                || status.isBlank()
                || "active".equalsIgnoreCase(status)
                || "draft".equalsIgnoreCase(status)
                || "published".equalsIgnoreCase(status);
    }

    private Mono<ScoringSimulationRequest> resolveSimulationRequest(UUID modelVersionId, ScoringSimulationRequest request) {
        if ((request.metricValues() != null && !request.metricValues().isEmpty()) || request.runId() != null) {
            return Mono.just(request);
        }
        return scorecardRepository.findLatestForAgentLevel(
                        modelVersionId,
                        request.projectId(),
                        blankToNull(request.agentName()),
                        blankToNull(request.agentLevel()),
                        null,
                        null
                )
                .switchIfEmpty(Mono.error(new IllegalArgumentException(
                        "Для домена нет сохраненных scorecard-значений. Передайте runId или metricValues."
                )))
                .map(scorecard -> requestFromScorecard(request, scorecard));
    }

    private ScoringSimulationRequest requestFromScorecard(ScoringSimulationRequest request, AgentOpsScorecard scorecard) {
        Map<String, BigDecimal> metricValues = metricValues(scorecard);
        if (metricValues.isEmpty() && scorecard.getRunId() == null) {
            throw new IllegalArgumentException("Последний scorecard не содержит значений метрик для симуляции");
        }
        return ScoringSimulationRequest.builder()
                .projectId(request.projectId() == null ? scorecard.getProjectId() : request.projectId())
                .agentName(firstNonBlank(request.agentName(), scorecard.getAgentName()))
                .agentLevel(firstNonBlank(request.agentLevel(), scorecard.getAgentLevel()))
                .runId(request.runId() == null && metricValues.isEmpty() ? scorecard.getRunId() : request.runId())
                .metricValues(metricValues.isEmpty() ? request.metricValues() : metricValues)
                .groupRules(request.groupRules())
                .rules(request.rules())
                .verdictPassThreshold(request.verdictPassThreshold())
                .verdictWarnThreshold(request.verdictWarnThreshold())
                .verdictFailThreshold(request.verdictFailThreshold())
                .normalizationConfig(request.normalizationConfig())
                .collectMissingValues(request.collectMissingValues())
                .includeDecisionSummary(request.includeDecisionSummary())
                .includeMetricSensitivity(request.includeMetricSensitivity())
                .metricSensitivityPercent(request.metricSensitivityPercent())
                .includeFormulaExplanation(request.includeFormulaExplanation())
                .createdBy(request.createdBy())
                .build();
    }

    private Map<String, BigDecimal> metricValues(AgentOpsScorecard scorecard) {
        if (scorecard == null || scorecard.getMetricScores() == null) {
            return Map.of();
        }
        Map<String, BigDecimal> values = new LinkedHashMap<>();
        jsonService.read(scorecard.getMetricScores(), METRIC_SCORE_LIST, List.of()).stream()
                .filter(metric -> metric.metricCode() != null && metric.rawValue() != null)
                .forEach(metric -> values.put(metric.metricCode(), metric.rawValue()));
        return values;
    }

    private String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    private String firstNonBlank(String requested, String fallback) {
        return requested == null || requested.isBlank() ? fallback : requested.trim();
    }
}
