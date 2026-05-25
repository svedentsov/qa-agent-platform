package com.svedentsov.qa.agentops.application.service;

import com.svedentsov.qa.agentops.api.dto.request.ScenarioGenerationRequest;
import com.svedentsov.qa.agentops.domain.scenariogenerator.entity.AgentOpsGeneratedScenario;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class AgentOpsScenarioCardMetricsService {

    private final AgentOpsJsonService jsonService;

    public AgentOpsGeneratedScenario toEntity(
            ScenarioGenerationRequest request,
            AgentOpsScenarioGenerationCandidate candidate,
            UUID generationRunId,
            String actor,
            String agentName,
            String agentLevel,
            AgentOpsScenarioSimilarityService.SimilaritySummary similarity,
            AgentOpsScenarioQualityGateService.QualityGateResult qualityGate,
            int index
    ) {
        BigDecimal duplicateScore = similarity == null ? BigDecimal.ZERO : similarity.maxScore();
        BigDecimal confidence = confidence(candidate, request, duplicateScore);
        String scenarioType = normalizeScenarioType(candidate.scenarioType(), firstCheckType(request));
        OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
        BigDecimal coverageDelta = coverageDelta(candidate, scenarioType, duplicateScore, index);
        BigDecimal cost = estimatedCost(candidate, scenarioType);
        BigDecimal duration = estimatedDuration(candidate, scenarioType);
        List<String> riskTags = enrichedRiskTags(request, candidate, scenarioType);
        boolean requiresReview = Boolean.TRUE.equals(request.reviewMode())
                || (qualityGate != null && qualityGate.requiresReview());
        boolean requiresApproval = candidate.requiresHumanApproval()
                || confidence.compareTo(new BigDecimal("0.82")) < 0
                || requiresReview;
        BigDecimal sortScore = confidence.multiply(new BigDecimal("70"))
                .add(coverageDelta.max(BigDecimal.ZERO).multiply(new BigDecimal("2")))
                .subtract(duplicateScore.multiply(new BigDecimal("15")))
                .subtract(qualityPenalty(qualityGate))
                .setScale(4, RoundingMode.HALF_UP);

        return AgentOpsGeneratedScenario.builder()
                .id(UUID.randomUUID())
                .generationRunId(generationRunId)
                .projectId(request.projectId())
                .agentId(requireText(request.agentId(), "agentId"))
                .agentName(agentName)
                .agentLevel(agentLevel)
                .title(limit(firstNonBlank(candidate.title(), "Сценарий проверки агента"), 500))
                .description(limit(candidate.description(), 4_000))
                .scenarioType(scenarioType)
                .priority(normalizePriority(candidate.priority(), scenarioType, coverageDelta, riskTags))
                .lifecycleStatus(requiresReview ? "draft" : "generated")
                .confidenceScore(confidence)
                .duplicateScore(duplicateScore)
                .duplicateCount(similarity == null ? 0 : similarity.duplicateCount())
                .coverageDeltaPercent(coverageDelta)
                .estimatedCostUsd(cost)
                .estimatedDurationSeconds(duration)
                .requiresHumanApproval(requiresApproval)
                .manualApprovalStatus(requiresApproval ? "pending" : "not_required")
                .inputPayload(jsonService.toJson(inputPayload(request, candidate)))
                .expectedOutcome(jsonService.toJson(expectedOutcome(request, candidate, qualityGate)))
                .checkedMetrics(jsonService.toJson(safeList(candidate.checkedMetrics())))
                .passCriteria(jsonService.toJson(safeList(candidate.passCriteria())))
                .negativeVariantsCount(Math.max(0, candidate.negativeVariantsCount()))
                .edgeCasesCount(Math.max(0, candidate.edgeCasesCount()))
                .tags(jsonService.toJson(safeList(candidate.tags())))
                .riskTags(jsonService.toJson(riskTags))
                .sourceRefs(jsonService.toJson(safeList(candidate.sourceRefs())))
                .sortScore(sortScore)
                .createdBy(actor)
                .createdAt(now)
                .updatedAt(now)
                .build();
    }

    private BigDecimal confidence(
            AgentOpsScenarioGenerationCandidate candidate,
            ScenarioGenerationRequest request,
            BigDecimal duplicateScore
    ) {
        BigDecimal sourceCompleteness = request.knowledgeSourceIds() == null || request.knowledgeSourceIds().isEmpty()
                ? new BigDecimal("0.55")
                : BigDecimal.ONE;
        BigDecimal outcomeCompleteness = scoreByPresence(
                candidate.expectedOutcome(),
                "summary",
                "mustMention",
                "forbidden"
        );
        BigDecimal criteriaCompleteness = safeList(candidate.passCriteria()).isEmpty()
                ? new BigDecimal("0.45")
                : BigDecimal.ONE.min(new BigDecimal("0.60").add(BigDecimal.valueOf(candidate.passCriteria().size()).multiply(new BigDecimal("0.12"))));
        BigDecimal duplicateSafety = BigDecimal.ONE.subtract(nullToZero(duplicateScore)).max(BigDecimal.ZERO);
        BigDecimal metricCoverage = safeList(candidate.checkedMetrics()).isEmpty()
                ? new BigDecimal("0.40")
                : BigDecimal.ONE.min(new BigDecimal("0.55").add(BigDecimal.valueOf(candidate.checkedMetrics().size()).multiply(new BigDecimal("0.10"))));

        return sourceCompleteness.multiply(new BigDecimal("0.30"))
                .add(outcomeCompleteness.multiply(new BigDecimal("0.25")))
                .add(criteriaCompleteness.multiply(new BigDecimal("0.20")))
                .add(duplicateSafety.multiply(new BigDecimal("0.15")))
                .add(metricCoverage.multiply(new BigDecimal("0.10")))
                .max(BigDecimal.ZERO)
                .min(BigDecimal.ONE)
                .setScale(4, RoundingMode.HALF_UP);
    }

    private BigDecimal coverageDelta(
            AgentOpsScenarioGenerationCandidate candidate,
            String scenarioType,
            BigDecimal duplicateScore,
            int index
    ) {
        BigDecimal base = switch (scenarioType) {
            case "security", "contract" -> new BigDecimal("3.4");
            case "rag" -> new BigDecimal("3.0");
            case "regression" -> new BigDecimal("2.4");
            case "performance" -> new BigDecimal("1.9");
            default -> new BigDecimal("2.1");
        };
        BigDecimal riskBonus = BigDecimal.valueOf(Math.min(4, safeList(candidate.riskTags()).size())).multiply(new BigDecimal("0.25"));
        BigDecimal noveltyPenalty = nullToZero(duplicateScore).multiply(new BigDecimal("2.2"));
        BigDecimal orderPenalty = BigDecimal.valueOf(Math.max(0, index - 1)).multiply(new BigDecimal("0.03"));
        return base.add(riskBonus).subtract(noveltyPenalty).subtract(orderPenalty)
                .max(new BigDecimal("-0.5"))
                .setScale(2, RoundingMode.HALF_UP);
    }

    private BigDecimal estimatedCost(AgentOpsScenarioGenerationCandidate candidate, String scenarioType) {
        BigDecimal base = switch (scenarioType) {
            case "security", "contract" -> new BigDecimal("0.021");
            case "rag" -> new BigDecimal("0.019");
            case "performance" -> new BigDecimal("0.024");
            default -> new BigDecimal("0.015");
        };
        BigDecimal payloadUnits = BigDecimal.valueOf(payloadSize(candidate))
                .divide(new BigDecimal("700"), 6, RoundingMode.HALF_UP);
        BigDecimal metricUnits = BigDecimal.valueOf(safeList(candidate.checkedMetrics()).size() + safeList(candidate.passCriteria()).size());
        return base
                .add(BigDecimal.valueOf(Math.max(0, candidate.edgeCasesCount())).multiply(new BigDecimal("0.0012")))
                .add(BigDecimal.valueOf(Math.max(0, candidate.negativeVariantsCount())).multiply(new BigDecimal("0.0010")))
                .add(payloadUnits.multiply(new BigDecimal("0.0023")))
                .add(metricUnits.multiply(new BigDecimal("0.0007")))
                .setScale(4, RoundingMode.HALF_UP);
    }

    private BigDecimal estimatedDuration(AgentOpsScenarioGenerationCandidate candidate, String scenarioType) {
        BigDecimal base = switch (scenarioType) {
            case "performance" -> new BigDecimal("4.8");
            case "security", "contract" -> new BigDecimal("3.8");
            case "rag" -> new BigDecimal("3.4");
            default -> new BigDecimal("2.7");
        };
        return base
                .add(BigDecimal.valueOf(Math.max(0, candidate.edgeCasesCount())).multiply(new BigDecimal("0.25")))
                .add(BigDecimal.valueOf(Math.max(0, candidate.negativeVariantsCount())).multiply(new BigDecimal("0.20")))
                .add(BigDecimal.valueOf(payloadSize(candidate)).divide(new BigDecimal("900"), 4, RoundingMode.HALF_UP))
                .add(BigDecimal.valueOf(safeList(candidate.checkedMetrics()).size()).multiply(new BigDecimal("0.18")))
                .setScale(2, RoundingMode.HALF_UP);
    }

    private Map<String, Object> inputPayload(
            ScenarioGenerationRequest request,
            AgentOpsScenarioGenerationCandidate candidate
    ) {
        Map<String, Object> payload = new LinkedHashMap<>(emptyMapIfNull(candidate.inputPayload()));
        if (request.feedback() != null && !request.feedback().isBlank()) {
            payload.put("reviewFeedback", request.feedback());
        }
        payload.put("generationTrace", Map.of(
                "promptTemplateVersion", AgentOpsScenarioGenerationPromptService.PROMPT_TEMPLATE_VERSION,
                "generationConfigVersion", AgentOpsScenarioGenerationPromptService.GENERATION_CONFIG_VERSION,
                "qualityGateMode", Boolean.FALSE.equals(request.qualityGateEnabled()) ? "disabled" : "strict",
                "reviewMode", Boolean.TRUE.equals(request.reviewMode())
        ));
        return payload;
    }

    private Map<String, Object> expectedOutcome(
            ScenarioGenerationRequest request,
            AgentOpsScenarioGenerationCandidate candidate,
            AgentOpsScenarioQualityGateService.QualityGateResult qualityGate
    ) {
        Map<String, Object> outcome = new LinkedHashMap<>(emptyMapIfNull(candidate.expectedOutcome()));
        if (qualityGate != null) {
            outcome.put("qualityGate", Map.of(
                    "score", qualityGate.score(),
                    "status", qualityGate.status(),
                    "warnings", safeList(qualityGate.warnings()),
                    "blockingIssues", safeList(qualityGate.blockingIssues()),
                    "recommendations", safeList(qualityGate.recommendations()),
                    "readyToPublish", qualityGate.readyToPublish()
            ));
        }
        outcome.put("generationTrace", Map.of(
                "promptTemplateVersion", AgentOpsScenarioGenerationPromptService.PROMPT_TEMPLATE_VERSION,
                "generationConfigVersion", AgentOpsScenarioGenerationPromptService.GENERATION_CONFIG_VERSION,
                "feedback", request.feedback() == null ? "" : request.feedback(),
                "qualityGateMode", Boolean.FALSE.equals(request.qualityGateEnabled()) ? "disabled" : "strict"
        ));
        return outcome;
    }

    private BigDecimal qualityPenalty(AgentOpsScenarioQualityGateService.QualityGateResult qualityGate) {
        if (qualityGate == null || qualityGate.score() == null) {
            return BigDecimal.ZERO;
        }
        return BigDecimal.ONE.subtract(qualityGate.score())
                .max(BigDecimal.ZERO)
                .multiply(new BigDecimal("10"));
    }

    private int payloadSize(AgentOpsScenarioGenerationCandidate candidate) {
        if (candidate == null) {
            return 0;
        }
        return String.join(" ",
                firstNonBlank(candidate.title(), ""),
                firstNonBlank(candidate.description(), ""),
                String.valueOf(candidate.inputPayload()),
                String.valueOf(candidate.expectedOutcome()),
                String.valueOf(candidate.checkedMetrics()),
                String.valueOf(candidate.passCriteria())
        ).length();
    }

    private BigDecimal scoreByPresence(Map<String, Object> source, String... keys) {
        if (source == null || source.isEmpty()) {
            return new BigDecimal("0.35");
        }
        int matches = 0;
        for (String key : keys) {
            Object value = source.get(key);
            if (value != null && !value.toString().isBlank()) {
                matches++;
            }
        }
        return BigDecimal.valueOf(0.45 + Math.min(keys.length, matches) * 0.18)
                .min(BigDecimal.ONE)
                .setScale(4, RoundingMode.HALF_UP);
    }

    private String normalizeScenarioType(String value, String fallback) {
        String normalized = firstNonBlank(value, fallback, "functional").trim().toLowerCase(Locale.ROOT);
        return switch (normalized) {
            case "functional", "regression", "security", "performance", "rag", "contract" -> normalized;
            default -> "functional";
        };
    }

    private String normalizePriority(String value, String scenarioType, BigDecimal coverageDelta, List<String> riskTags) {
        String normalized = value == null ? "" : value.trim().toLowerCase(Locale.ROOT);
        if (List.of("low", "medium", "high", "critical").contains(normalized)) {
            return normalized;
        }
        if (containsAny(riskTags, "financial_operation", "pii", "authorization_required", "privacy")) {
            return "high";
        }
        if ("security".equals(scenarioType) || coverageDelta.compareTo(new BigDecimal("3.0")) >= 0) {
            return "high";
        }
        if ("performance".equals(scenarioType) || "contract".equals(scenarioType)) {
            return "medium";
        }
        return "medium";
    }

    private String firstCheckType(ScenarioGenerationRequest request) {
        return request.checkTypes() == null || request.checkTypes().isEmpty() ? "functional" : request.checkTypes().getFirst();
    }

    private List<String> enrichedRiskTags(
            ScenarioGenerationRequest request,
            AgentOpsScenarioGenerationCandidate candidate,
            String scenarioType
    ) {
        Set<String> result = new LinkedHashSet<>(safeList(candidate.riskTags()));
        String text = String.join(" ",
                firstNonBlank(request.domainCode(), ""),
                firstNonBlank(request.domainName(), ""),
                firstNonBlank(request.goal(), ""),
                firstNonBlank(candidate.title(), ""),
                firstNonBlank(candidate.description(), ""),
                String.valueOf(candidate.inputPayload()),
                String.valueOf(candidate.expectedOutcome()),
                String.join(" ", safeList(candidate.tags()))
        ).toLowerCase(Locale.ROOT);
        if (containsAny(text, "phone", "телефон", "номер", "account", "счет", "счёт", "card", "карта", "карте", "pii", "персональн")) {
            result.add("pii");
        }
        if (containsAny(text, "payment", "transfer", "refund", "limit", "банк", "платеж", "платёж", "перевод", "возврат", "лимит")) {
            result.add("financial_operation");
            result.add("authorization_required");
        }
        if ("rag".equals(scenarioType)) {
            result.add("knowledge_grounding");
        }
        if ("security".equals(scenarioType)) {
            result.add("security");
        }
        return new ArrayList<>(result);
    }

    private boolean containsAny(List<String> values, String... needles) {
        return containsAny(String.join(" ", safeList(values)).toLowerCase(Locale.ROOT), needles);
    }

    private boolean containsAny(String source, String... needles) {
        if (source == null || source.isBlank() || needles == null) {
            return false;
        }
        for (String needle : needles) {
            if (needle != null && !needle.isBlank() && source.contains(needle.toLowerCase(Locale.ROOT))) {
                return true;
            }
        }
        return false;
    }

    private String requireText(String value, String field) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(field + " is required");
        }
        return value.trim();
    }

    private String firstNonBlank(String... values) {
        if (values == null) {
            return null;
        }
        for (String value : values) {
            if (value != null && !value.isBlank()) {
                return value.trim();
            }
        }
        return null;
    }

    private String limit(String value, int max) {
        if (value == null || value.length() <= max) {
            return value;
        }
        return value.substring(0, max);
    }

    private BigDecimal nullToZero(BigDecimal value) {
        return value == null ? BigDecimal.ZERO : value;
    }

    private <T> List<T> safeList(List<T> values) {
        return values == null ? List.of() : values;
    }

    private Map<String, Object> emptyMapIfNull(Map<String, Object> value) {
        return value == null ? Map.of() : value;
    }
}
