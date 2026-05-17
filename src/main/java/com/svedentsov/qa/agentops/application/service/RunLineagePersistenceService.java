package com.svedentsov.qa.agentops.application.service;

import com.svedentsov.qa.agentops.api.dto.response.ScoringSimulationResponse;
import com.svedentsov.qa.agentops.domain.lineage.entity.AgentOpsEvidenceArtifact;
import com.svedentsov.qa.agentops.domain.lineage.entity.AgentOpsRunLineageEvent;
import com.svedentsov.qa.agentops.domain.lineage.repository.AgentOpsEvidenceArtifactRepository;
import com.svedentsov.qa.agentops.domain.lineage.repository.AgentOpsRunLineageEventRepository;
import com.svedentsov.qa.agentops.domain.scoring.entity.AgentOpsScorecard;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

@Service
@RequiredArgsConstructor
public class RunLineagePersistenceService {

    private final AgentOpsRunLineageEventRepository lineageEventRepository;
    private final AgentOpsEvidenceArtifactRepository evidenceArtifactRepository;
    private final AgentOpsJsonService jsonService;

    public Mono<Void> persistScorecardLineage(
            AgentOpsScorecard scorecard,
            List<ScoringSimulationResponse.MetricScoreDto> metricScores,
            Map<String, CollectedMetricValue> provenanceByMetric
    ) {
        if (scorecard == null || scorecard.getRunId() == null || metricScores == null || metricScores.isEmpty()) {
            return Mono.empty();
        }
        OffsetDateTime baseTime = scorecard.getCalculatedAt() == null
                ? OffsetDateTime.now(ZoneOffset.UTC)
                : scorecard.getCalculatedAt();
        return Flux.fromIterable(metricScores)
                .index()
                .concatMap(tuple -> persistMetricLineage(
                        scorecard,
                        tuple.getT2(),
                        provenanceByMetric == null ? null : provenanceByMetric.get(tuple.getT2().metricCode()),
                        baseTime.plusNanos(tuple.getT1())
                ))
                .then();
    }

    private Mono<AgentOpsRunLineageEvent> persistMetricLineage(
            AgentOpsScorecard scorecard,
            ScoringSimulationResponse.MetricScoreDto score,
            CollectedMetricValue provenance,
            OffsetDateTime eventTime
    ) {
        return persistEvidenceArtifact(scorecard, score, provenance)
                .map(artifact -> buildEvent(scorecard, score, provenance, eventTime, artifact.map(AgentOpsEvidenceArtifact::getId).orElse(null)))
                .flatMap(lineageEventRepository::save);
    }

    private Mono<Optional<AgentOpsEvidenceArtifact>> persistEvidenceArtifact(
            AgentOpsScorecard scorecard,
            ScoringSimulationResponse.MetricScoreDto score,
            CollectedMetricValue provenance
    ) {
        if (provenance == null || provenance.provenance() == null || provenance.provenance().isEmpty()) {
            return Mono.just(Optional.empty());
        }
        Map<String, Object> metadata = new LinkedHashMap<>(provenance.provenance());
        metadata.put("metricCode", score.metricCode());
        metadata.put("collectorType", provenance.collectorType());
        metadata.put("sourceConfidence", provenance.sourceConfidence());

        AgentOpsEvidenceArtifact artifact = AgentOpsEvidenceArtifact.builder()
                .runId(scorecard.getRunId())
                .artifactType(firstText(metadata, "sourceObjectType", "artifactType", "sourceType", "collectorType", "source", "provenance"))
                .name("Provenance: " + safeCode(score.metricCode()))
                .uri(evidenceUri(score, metadata))
                .contentHash(Integer.toHexString(metadata.toString().hashCode()))
                .metadata(jsonService.toJson(metadata))
                .createdAt(scorecard.getCalculatedAt() == null ? OffsetDateTime.now(ZoneOffset.UTC) : scorecard.getCalculatedAt())
                .build();
        return evidenceArtifactRepository.save(artifact).map(Optional::of);
    }

    private AgentOpsRunLineageEvent buildEvent(
            AgentOpsScorecard scorecard,
            ScoringSimulationResponse.MetricScoreDto score,
            CollectedMetricValue provenance,
            OffsetDateTime eventTime,
            java.util.UUID evidenceArtifactId
    ) {
        Map<String, Object> provenancePayload = provenance == null || provenance.provenance() == null
                ? Map.of()
                : new LinkedHashMap<>(provenance.provenance());
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("metricScore", score);
        payload.put("provenance", provenancePayload);
        if (provenance != null && provenance.collectorType() != null && !provenance.collectorType().isBlank()) {
            payload.put("collectorType", provenance.collectorType());
        }
        payload.put("sourceConfidence", provenance == null ? null : provenance.sourceConfidence());
        payload.put("missingDataReason", provenance == null ? score.reason() : provenance.missingDataReason());

        Object rawValue = firstObject(provenancePayload, "rawValue", "signalValue", "value", "sourceValue");
        if (rawValue == null) {
            rawValue = score.rawValue();
        }

        return AgentOpsRunLineageEvent.builder()
                .runId(scorecard.getRunId())
                .scorecardId(scorecard.getId())
                .eventTime(eventTime)
                .eventType(firstText(provenancePayload, "eventType", "sourceObjectType", "collectorType", provenance == null ? "metric_result" : provenance.collectorType()))
                .eventStatus(normalizedStatus(score.status()))
                .rawSignalCode(firstText(provenancePayload, "rawSignalCode", "sourceSignalCode", "signalCode", null))
                .rawValue(jsonService.toJson(rawValuePayload(rawValue)))
                .transformationRule(firstText(provenancePayload, "transformationRule", "expression", "formula", null))
                .derivedSignalCode(firstText(provenancePayload, "derivedSignalCode", "metricCode", null, score.metricCode()))
                .derivedValue(score.rawValue())
                .metricCode(score.metricCode())
                .metricImpact(score.contribution())
                .weightImpact(score.effectiveWeightPercent() == null ? score.weightPercent() : score.effectiveWeightPercent())
                .verdictImpact(verdictImpact(score))
                .evidenceArtifactId(evidenceArtifactId)
                .payload(jsonService.toJson(payload))
                .createdAt(OffsetDateTime.now(ZoneOffset.UTC))
                .build();
    }

    private BigDecimal verdictImpact(ScoringSimulationResponse.MetricScoreDto score) {
        BigDecimal contribution = valueOrZero(score.contribution());
        BigDecimal maxContribution = score.effectiveWeightPercent() == null
                ? valueOrZero(score.weightPercent())
                : score.effectiveWeightPercent();
        if (maxContribution.compareTo(BigDecimal.ONE) > 0) {
            maxContribution = maxContribution.divide(BigDecimal.valueOf(100), 6, RoundingMode.HALF_UP);
        }
        if (isRiskStatus(score.status())) {
            return contribution.subtract(maxContribution).setScale(6, RoundingMode.HALF_UP);
        }
        return contribution;
    }

    private boolean isRiskStatus(String status) {
        String normalized = normalizedStatus(status);
        return normalized.contains("fail") || normalized.contains("warn") || normalized.contains("no_data");
    }

    private Map<String, Object> rawValuePayload(Object rawValue) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("value", rawValue);
        return payload;
    }

    private String evidenceUri(ScoringSimulationResponse.MetricScoreDto score, Map<String, Object> metadata) {
        String explicit = firstText(metadata, "uri", "artifactUri", "sourceUri", null);
        if (explicit != null) {
            return explicit;
        }
        String sourceMetricResultId = firstText(metadata, "sourceMetricResultId", "sourceObjectId", "objectId", null);
        if (sourceMetricResultId != null) {
            return "agentops://evidence/" + sourceMetricResultId;
        }
        return "agentops://metrics/" + safeCode(score.metricCode()) + "/provenance";
    }

    private String firstText(Map<String, Object> values, String key1, String key2, String key3, String fallback) {
        Object value = firstObject(values, key1, key2, key3);
        if (value == null || value.toString().isBlank()) {
            return fallback;
        }
        return value.toString();
    }

    private String firstText(
            Map<String, Object> values,
            String key1,
            String key2,
            String key3,
            String key4,
            String key5,
            String fallback
    ) {
        Object value = firstObject(values, key1, key2, key3, key4, key5);
        if (value == null || value.toString().isBlank()) {
            return fallback;
        }
        return value.toString();
    }

    private Object firstObject(Map<String, Object> values, String... keys) {
        if (values == null || keys == null) {
            return null;
        }
        for (String key : keys) {
            if (key != null && values.containsKey(key) && values.get(key) != null) {
                return values.get(key);
            }
        }
        return null;
    }

    private String normalizedStatus(String status) {
        return status == null || status.isBlank() ? "info" : status.trim().toLowerCase(Locale.ROOT);
    }

    private String safeCode(String code) {
        return code == null || code.isBlank() ? "metric" : code.trim();
    }

    private BigDecimal valueOrZero(BigDecimal value) {
        return value == null ? BigDecimal.ZERO : value;
    }
}
