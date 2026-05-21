package com.svedentsov.qa.agentops.application.service;

import com.svedentsov.qa.agentops.api.dto.response.ScoringSimulationResponse;
import com.svedentsov.qa.agentops.domain.lineage.entity.AgentOpsEvidenceArtifact;
import com.svedentsov.qa.agentops.domain.lineage.entity.AgentOpsEvidenceLink;
import com.svedentsov.qa.agentops.domain.lineage.entity.AgentOpsRunLineageEvent;
import com.svedentsov.qa.agentops.domain.lineage.repository.AgentOpsEvidenceArtifactRepository;
import com.svedentsov.qa.agentops.domain.lineage.repository.AgentOpsEvidenceLinkRepository;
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
    private final AgentOpsEvidenceLinkRepository evidenceLinkRepository;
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
                .flatMap(artifact -> {
                    AgentOpsRunLineageEvent event = buildEvent(scorecard, score, provenance, eventTime, artifact.map(AgentOpsEvidenceArtifact::getId).orElse(null));
                    Mono<Void> linkPersistence = artifact
                            .map(savedArtifact -> upsertEvidenceLink(scorecard, score, provenance, savedArtifact).then())
                            .orElseGet(Mono::empty);
                    return lineageEventRepository.save(event)
                            .delayUntil(ignored -> linkPersistence);
                });
    }

    private Mono<AgentOpsEvidenceLink> upsertEvidenceLink(
            AgentOpsScorecard scorecard,
            ScoringSimulationResponse.MetricScoreDto score,
            CollectedMetricValue provenance,
            AgentOpsEvidenceArtifact artifact
    ) {
        Map<String, Object> metadata = provenance == null || provenance.provenance() == null
                ? new LinkedHashMap<>()
                : new LinkedHashMap<>(provenance.provenance());
        String objectRef = firstText(metadata, "targetRef", "objectRef", "sourceObjectId", "objectId", null, artifact.getUri());
        String objectType = firstText(metadata, "targetType", "objectType", "sourceObjectType", "artifactType", "sourceType", artifact.getArtifactType());
        String relationType = firstText(metadata, "relationType", "linkType", "evidenceRelation", "supports");
        String signalCode = firstText(metadata, "signalCode", "rawSignalCode", "derivedSignalCode", null);
        BigDecimal coverage = coveragePercent(metadata, score);
        String relationStatus = relationStatus(metadata, score, coverage);
        OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
        metadata.putIfAbsent("sourceRef", firstNonBlank(artifact.getUri(), artifact.getName(), artifact.getId() == null ? null : artifact.getId().toString()));
        metadata.putIfAbsent("sourceType", artifact.getArtifactType());
        metadata.putIfAbsent("targetRef", objectRef);
        metadata.putIfAbsent("targetType", objectType);
        metadata.putIfAbsent("metricName", score.metricName());
        metadata.putIfAbsent("groupCode", score.groupCode());
        metadata.putIfAbsent("persistenceSource", "run_lineage_persistence");

        return evidenceLinkRepository.findByRunIdAndMetricCodeAndObjectRef(scorecard.getRunId(), score.metricCode(), objectRef)
                .next()
                .switchIfEmpty(Mono.fromSupplier(() -> AgentOpsEvidenceLink.builder()
                        .runId(scorecard.getRunId())
                        .scorecardId(scorecard.getId())
                        .metricCode(score.metricCode())
                        .objectRef(objectRef)
                        .createdAt(now)
                        .build()))
                .map(existing -> mergeEvidenceLink(existing, scorecard, score, artifact, metadata, objectType, relationType, relationStatus, signalCode, coverage, now))
                .flatMap(evidenceLinkRepository::save);
    }

    private AgentOpsEvidenceLink mergeEvidenceLink(
            AgentOpsEvidenceLink link,
            AgentOpsScorecard scorecard,
            ScoringSimulationResponse.MetricScoreDto score,
            AgentOpsEvidenceArtifact artifact,
            Map<String, Object> metadata,
            String objectType,
            String relationType,
            String relationStatus,
            String signalCode,
            BigDecimal coverage,
            OffsetDateTime now
    ) {
        boolean reviewed = link.isVerified() || hasText(link.getReviewerId()) || hasText(link.getReviewerNote());
        link.setRunId(scorecard.getRunId());
        link.setScorecardId(scorecard.getId());
        link.setEvidenceArtifactId(artifact.getId());
        link.setMetricCode(score.metricCode());
        link.setSignalCode(signalCode);
        link.setObjectType(objectType);
        link.setRelationType(relationType);
        if (!reviewed) {
            link.setRelationStatus(relationStatus);
            link.setCoveragePercent(coverage);
            link.setVerified(false);
        }
        link.setRequired(true);
        link.setMetadata(jsonService.toJson(metadata));
        if (link.getCreatedAt() == null) {
            link.setCreatedAt(firstNonNull(scorecard.getCalculatedAt(), now));
        }
        link.setUpdatedAt(now);
        return link;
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

    private BigDecimal coveragePercent(Map<String, Object> metadata, ScoringSimulationResponse.MetricScoreDto score) {
        BigDecimal explicit = decimal(firstObject(metadata, "coveragePercent", "coverage_percent", "evidenceCoverage", "coverage"));
        if (explicit != null) {
            BigDecimal normalized = explicit.compareTo(BigDecimal.ONE) <= 0
                    ? explicit.multiply(BigDecimal.valueOf(100))
                    : explicit;
            return clampPercent(normalized);
        }
        BigDecimal scorePercent = score == null ? null : firstNonNull(score.normalizedScore(), score.rawValue());
        if (scorePercent != null) {
            BigDecimal normalized = scorePercent.compareTo(BigDecimal.ONE) <= 0
                    ? scorePercent.multiply(BigDecimal.valueOf(100))
                    : scorePercent;
            return clampPercent(normalized);
        }
        String status = normalizedStatus(score == null ? null : score.status());
        if (status.contains("pass") || status.contains("success")) {
            return BigDecimal.valueOf(100).setScale(2, RoundingMode.HALF_UP);
        }
        if (status.contains("warn") || status.contains("partial")) {
            return BigDecimal.valueOf(60).setScale(2, RoundingMode.HALF_UP);
        }
        if (status.contains("fail") || status.contains("missing") || status.contains("no_data")) {
            return BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
        }
        return BigDecimal.valueOf(50).setScale(2, RoundingMode.HALF_UP);
    }

    private String relationStatus(Map<String, Object> metadata, ScoringSimulationResponse.MetricScoreDto score, BigDecimal coverage) {
        String explicit = firstText(metadata, "relationStatus", "linkStatus", "evidenceStatus", null);
        if (hasText(explicit)) {
            return normalizeRelationStatus(explicit);
        }
        if (coverage != null && coverage.compareTo(BigDecimal.ZERO) <= 0) {
            return "missing";
        }
        if (coverage != null && coverage.compareTo(BigDecimal.valueOf(100)) < 0) {
            return "partial";
        }
        String status = normalizedStatus(score == null ? null : score.status());
        if (status.contains("fail") || status.contains("missing") || status.contains("no_data")) {
            return "missing";
        }
        if (status.contains("warn") || status.contains("partial")) {
            return "partial";
        }
        return "supports";
    }

    private String normalizeRelationStatus(String status) {
        String normalized = normalizedStatus(status);
        if (normalized.contains("support") || normalized.contains("pass") || normalized.contains("success") || normalized.contains("verified")) {
            return "supports";
        }
        if (normalized.contains("partial")) {
            return "partial";
        }
        if (normalized.contains("missing") || normalized.contains("absent") || normalized.contains("no_data")) {
            return "missing";
        }
        if (normalized.contains("ambiguous") || normalized.contains("unclear")) {
            return "ambiguous";
        }
        if (normalized.contains("irrelevant") || normalized.contains("exclude")) {
            return "irrelevant";
        }
        return "unverified";
    }

    private BigDecimal clampPercent(BigDecimal value) {
        if (value == null) {
            return null;
        }
        if (value.compareTo(BigDecimal.ZERO) < 0) {
            return BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
        }
        if (value.compareTo(BigDecimal.valueOf(100)) > 0) {
            return BigDecimal.valueOf(100).setScale(2, RoundingMode.HALF_UP);
        }
        return value.setScale(2, RoundingMode.HALF_UP);
    }

    private BigDecimal decimal(Object value) {
        if (value == null) {
            return null;
        }
        if (value instanceof BigDecimal decimal) {
            return decimal;
        }
        if (value instanceof Number number) {
            return BigDecimal.valueOf(number.doubleValue());
        }
        try {
            return new BigDecimal(String.valueOf(value).trim());
        } catch (RuntimeException ignored) {
            return null;
        }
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

    private boolean hasText(String value) {
        return value != null && !value.trim().isEmpty();
    }

    private String firstNonBlank(String... values) {
        if (values == null) {
            return null;
        }
        for (String value : values) {
            if (hasText(value)) {
                return value.trim();
            }
        }
        return null;
    }

    @SafeVarargs
    private <T> T firstNonNull(T... values) {
        if (values == null) {
            return null;
        }
        for (T value : values) {
            if (value != null) {
                return value;
            }
        }
        return null;
    }

    private BigDecimal valueOrZero(BigDecimal value) {
        return value == null ? BigDecimal.ZERO : value;
    }
}
