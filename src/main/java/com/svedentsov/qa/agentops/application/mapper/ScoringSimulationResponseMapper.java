package com.svedentsov.qa.agentops.application.mapper;

import com.svedentsov.qa.agentops.api.dto.response.ScoringSimulationResponse;
import com.svedentsov.qa.agentops.domain.evaluation.entity.AgentOpsEvaluationModelVersion;
import com.svedentsov.qa.agentops.domain.scoring.model.GroupScore;
import com.svedentsov.qa.agentops.domain.scoring.model.HardGateResult;
import com.svedentsov.qa.agentops.domain.scoring.model.MetricScore;
import com.svedentsov.qa.agentops.domain.scoring.model.MetricScoreStatus;
import com.svedentsov.qa.agentops.domain.scoring.model.ScoringResult;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;

@Component
public class ScoringSimulationResponseMapper {

    private static final BigDecimal ONE_HUNDRED = BigDecimal.valueOf(100);

    public ScoringSimulationResponse map(AgentOpsEvaluationModelVersion version, ScoringResult result) {
        return map(version, result, null);
    }

    public ScoringSimulationResponse map(AgentOpsEvaluationModelVersion version, ScoringResult result, UUID sourceRunId) {
        return ScoringSimulationResponse.builder()
                .modelVersionId(result.modelVersionId())
                .modelVersion(version.getVersion())
                .sourceRunId(sourceRunId)
                .totalScore(result.totalScore())
                .totalScoreRatio(toRatio(result.totalScore()))
                .scoreScale("percent_and_ratio")
                .verdict(result.verdict().code())
                .groupScores(safeGroupScores(result).stream().map(this::mapGroupScore).toList())
                .metricScores(result.metricScores().stream().map(this::mapMetricScore).toList())
                .hardGateResults(result.hardGateResults().stream().map(this::mapHardGateResult).toList())
                .summary(buildSummary(result))
                .build();
    }

    private ScoringSimulationResponse.MetricScoreDto mapMetricScore(MetricScore score) {
        return ScoringSimulationResponse.MetricScoreDto.builder()
                .metricId(score.metricId())
                .metricCode(score.metricCode())
                .metricName(score.metricName())
                .groupCode(score.groupCode())
                .groupName(score.groupName())
                .rawValue(score.rawValue())
                .normalizedScore(score.normalizedScore())
                .weightPercent(score.weightPercent())
                .effectiveWeightPercent(score.effectiveWeightPercent())
                .contribution(score.contribution())
                .status(score.status().name().toLowerCase())
                .impactMode(score.impactMode())
                .scenarioTypes(score.scenarioTypes())
                .normalizationApplied(score.normalizationApplied())
                .hardGate(score.hardGate())
                .reason(score.reason())
                .build();
    }

    private ScoringSimulationResponse.GroupScoreDto mapGroupScore(GroupScore score) {
        return ScoringSimulationResponse.GroupScoreDto.builder()
                .groupId(score.groupId())
                .groupCode(score.groupCode())
                .groupName(score.groupName())
                .rawValue(score.rawValue())
                .normalizedScore(score.normalizedScore())
                .weightPercent(score.weightPercent())
                .effectiveWeightPercent(score.effectiveWeightPercent())
                .contribution(score.contribution())
                .status(score.status().name().toLowerCase())
                .impactMode(score.impactMode())
                .scenarioTypes(score.scenarioTypes())
                .normalizationApplied(score.normalizationApplied())
                .hardGate(score.hardGate())
                .reason(score.reason())
                .build();
    }

    private ScoringSimulationResponse.HardGateResultDto mapHardGateResult(HardGateResult result) {
        return ScoringSimulationResponse.HardGateResultDto.builder()
                .metricId(result.metricId())
                .metricCode(result.metricCode())
                .metricName(result.metricName())
                .groupId(result.groupId())
                .groupCode(result.groupCode())
                .groupName(result.groupName())
                .scope(result.scope())
                .rawValue(result.rawValue())
                .failThreshold(result.failThreshold())
                .passed(result.passed())
                .gateMode(result.gateMode())
                .hardGateAction(result.hardGateAction())
                .operator(result.operator())
                .thresholdLabel(result.thresholdLabel())
                .actualValue(result.actualValue())
                .status(result.status())
                .statusLabel(result.statusLabel())
                .reason(result.reason())
                .build();
    }

    private ScoringSimulationResponse.SimulationSummaryDto buildSummary(ScoringResult result) {
        List<MetricScore> metricScores = result.metricScores();
        List<GroupScore> groupScores = safeGroupScores(result);
        int hardGatesTotal = result.hardGateResults().size();
        int hardGatesPassed = (int) result.hardGateResults().stream()
                .filter(HardGateResult::passed)
                .count();
        int metricsBelowFail = (int) metricScores.stream()
                .filter(score -> score.status() == MetricScoreStatus.FAIL)
                .count();
        int metricsBelowWarn = (int) metricScores.stream()
                .filter(score -> score.status() == MetricScoreStatus.WARN || score.status() == MetricScoreStatus.FAIL)
                .count();
        int observabilityOnlyMetrics = (int) metricScores.stream()
                .filter(score -> "OBSERVABILITY_ONLY".equalsIgnoreCase(score.impactMode()))
                .count();
        int partialImpactMetrics = (int) metricScores.stream()
                .filter(score -> "PARTIAL".equalsIgnoreCase(score.impactMode()))
                .count();

        return ScoringSimulationResponse.SimulationSummaryDto.builder()
                .hardGatesPassed(hardGatesPassed)
                .hardGatesTotal(hardGatesTotal)
                .metricsBelowWarn(metricsBelowWarn)
                .metricsBelowFail(metricsBelowFail)
                .observabilityOnlyMetrics(observabilityOnlyMetrics)
                .partialImpactMetrics(partialImpactMetrics)
                .topNegativeContributors(topNegativeContributors(metricScores))
                .topPositiveContributors(topPositiveContributors(metricScores))
                .groupBreakdown(groupScores.isEmpty() ? groupBreakdown(metricScores) : groupBreakdownFromGroups(groupScores))
                .build();
    }

    private List<GroupScore> safeGroupScores(ScoringResult result) {
        return result.groupScores() == null ? List.of() : result.groupScores();
    }

    private List<ScoringSimulationResponse.ContributionDto> topNegativeContributors(List<MetricScore> metricScores) {
        return metricScores.stream()
                .filter(score -> score.status() == MetricScoreStatus.WARN
                        || score.status() == MetricScoreStatus.FAIL
                        || score.status() == MetricScoreStatus.NO_DATA)
                .sorted(Comparator
                        .comparing((MetricScore score) -> contributionLoss(score), Comparator.reverseOrder())
                        .thenComparing(MetricScore::metricCode, Comparator.nullsLast(String::compareTo)))
                .limit(5)
                .map(this::mapContribution)
                .toList();
    }

    private List<ScoringSimulationResponse.ContributionDto> topPositiveContributors(List<MetricScore> metricScores) {
        return metricScores.stream()
                .filter(score -> score.contribution() != null && score.contribution().compareTo(BigDecimal.ZERO) > 0)
                .sorted(Comparator
                        .comparing((MetricScore score) -> score.contribution(), Comparator.reverseOrder())
                        .thenComparing(MetricScore::metricCode, Comparator.nullsLast(String::compareTo)))
                .limit(5)
                .map(this::mapContribution)
                .toList();
    }

    private ScoringSimulationResponse.ContributionDto mapContribution(MetricScore score) {
        return ScoringSimulationResponse.ContributionDto.builder()
                .metricId(score.metricId())
                .metricCode(score.metricCode())
                .metricName(score.metricName())
                .groupCode(score.groupCode())
                .groupName(score.groupName())
                .contribution(valueOrZero(score.contribution()))
                .contributionLoss(contributionLoss(score))
                .status(score.status().name().toLowerCase())
                .build();
    }

    private List<ScoringSimulationResponse.GroupBreakdownDto> groupBreakdown(List<MetricScore> metricScores) {
        Map<Optional<String>, List<MetricScore>> grouped = metricScores.stream()
                .collect(Collectors.groupingBy(
                        score -> Optional.ofNullable(blankToNull(score.groupCode())),
                        LinkedHashMap::new,
                        Collectors.toList()
                ));

        return grouped.values().stream()
                .map(scores -> {
                    MetricScore first = scores.get(0);
                    BigDecimal weight = scores.stream()
                            .map(score -> valueOrZero(score.effectiveWeightPercent()))
                            .reduce(BigDecimal.ZERO, BigDecimal::add)
                            .setScale(4, RoundingMode.HALF_UP);
                    BigDecimal contribution = scores.stream()
                            .map(score -> valueOrZero(score.contribution()))
                            .reduce(BigDecimal.ZERO, BigDecimal::add)
                            .setScale(4, RoundingMode.HALF_UP);
                    BigDecimal normalizedScore = weight.compareTo(BigDecimal.ZERO) == 0
                            ? BigDecimal.ZERO
                            : contribution.divide(weight, 4, RoundingMode.HALF_UP);
                    return ScoringSimulationResponse.GroupBreakdownDto.builder()
                            .groupId(null)
                            .groupCode(first.groupCode())
                            .groupName(first.groupName())
                            .weightPercent(weight)
                            .contribution(contribution)
                            .normalizedScore(normalizedScore)
                            .status(null)
                            .build();
                })
                .toList();
    }

    private List<ScoringSimulationResponse.GroupBreakdownDto> groupBreakdownFromGroups(List<GroupScore> groupScores) {
        return groupScores.stream()
                .map(score -> ScoringSimulationResponse.GroupBreakdownDto.builder()
                        .groupId(score.groupId())
                        .groupCode(score.groupCode())
                        .groupName(score.groupName())
                        .weightPercent(valueOrZero(score.effectiveWeightPercent()))
                        .contribution(valueOrZero(score.contribution()))
                        .normalizedScore(valueOrZero(score.normalizedScore()))
                        .status(score.status().name().toLowerCase())
                        .build())
                .toList();
    }

    private BigDecimal contributionLoss(MetricScore score) {
        BigDecimal maxContribution = valueOrZero(score.weightPercent());
        if (score.effectiveWeightPercent() != null) {
            maxContribution = score.effectiveWeightPercent();
        }
        BigDecimal contribution = valueOrZero(score.contribution());
        BigDecimal loss = maxContribution.subtract(contribution);
        if (loss.compareTo(BigDecimal.ZERO) < 0) {
            return BigDecimal.ZERO;
        }
        return loss.setScale(4, RoundingMode.HALF_UP);
    }

    private BigDecimal toRatio(BigDecimal score) {
        if (score == null) {
            return null;
        }
        return score.divide(ONE_HUNDRED, 4, RoundingMode.HALF_UP);
    }

    private BigDecimal valueOrZero(BigDecimal value) {
        return value == null ? BigDecimal.ZERO : value;
    }

    private String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }
}
