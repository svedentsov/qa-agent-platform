package com.svedentsov.qa.agentops.application.service;

import com.svedentsov.qa.agentops.api.dto.response.EvaluationModelGroupRuleResponse;
import com.svedentsov.qa.agentops.api.dto.response.EvaluationModelRuleResponse;
import com.svedentsov.qa.agentops.api.dto.response.EvaluationModelVersionCompareResponse;
import com.svedentsov.qa.agentops.domain.evaluation.entity.AgentOpsEvaluationModelVersion;
import com.svedentsov.qa.agentops.domain.evaluation.repository.AgentOpsEvaluationModelVersionRepository;
import com.svedentsov.qa.agentops.domain.scoring.model.ScoreVerdictThresholds;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class EvaluationModelVersionCompareService {

    private final AgentOpsEvaluationModelVersionRepository versionRepository;
    private final EvaluationModelQueryService queryService;
    private final ScoreVerdictThresholdService verdictThresholdService;
    private final ScoringSettingsResolver scoringSettingsResolver;

    public Mono<EvaluationModelVersionCompareResponse> compare(UUID leftVersionId, UUID rightVersionId) {
        if (leftVersionId == null || rightVersionId == null) {
            return Mono.error(new IllegalArgumentException("Both version ids are required"));
        }
        Mono<AgentOpsEvaluationModelVersion> leftVersionMono = versionRepository.findById(leftVersionId)
                .switchIfEmpty(Mono.error(new IllegalArgumentException("Left evaluation model version not found: " + leftVersionId)));
        Mono<AgentOpsEvaluationModelVersion> rightVersionMono = versionRepository.findById(rightVersionId)
                .switchIfEmpty(Mono.error(new IllegalArgumentException("Right evaluation model version not found: " + rightVersionId)));

        return Mono.zip(
                leftVersionMono,
                rightVersionMono,
                queryService.getRules(leftVersionId).collectList(),
                queryService.getRules(rightVersionId).collectList(),
                queryService.getGroupRules(leftVersionId).collectList(),
                queryService.getGroupRules(rightVersionId).collectList()
        ).map(tuple -> buildResponse(tuple.getT1(), tuple.getT2(), tuple.getT3(), tuple.getT4(), tuple.getT5(), tuple.getT6()));
    }

    private EvaluationModelVersionCompareResponse buildResponse(
            AgentOpsEvaluationModelVersion leftVersion,
            AgentOpsEvaluationModelVersion rightVersion,
            List<EvaluationModelRuleResponse> leftRules,
            List<EvaluationModelRuleResponse> rightRules,
            List<EvaluationModelGroupRuleResponse> leftGroups,
            List<EvaluationModelGroupRuleResponse> rightGroups
    ) {
        List<EvaluationModelVersionCompareResponse.DiffItemDto> diffs = new ArrayList<>();
        compareVersion(leftVersion, rightVersion, diffs);
        compareGroups(leftGroups, rightGroups, diffs);
        compareRules(leftRules, rightRules, diffs);

        long added = diffs.stream().filter(diff -> diff.leftValue() == null).count();
        long removed = diffs.stream().filter(diff -> diff.rightValue() == null).count();
        long changed = diffs.size() - added - removed;
        BigDecimal weightDelta = diffs.stream()
                .filter(diff -> "weightPercent".equals(diff.field()))
                .map(diff -> diff.delta() == null ? BigDecimal.ZERO : diff.delta())
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        boolean thresholdsChanged = diffs.stream().anyMatch(diff -> "verdict_threshold".equals(diff.scope()));
        boolean scoringSettingsChanged = diffs.stream().anyMatch(diff -> "scoring_settings".equals(diff.scope()));

        return EvaluationModelVersionCompareResponse.builder()
                .leftVersionId(leftVersion.getId())
                .rightVersionId(rightVersion.getId())
                .leftVersion(leftVersion.getVersion())
                .rightVersion(rightVersion.getVersion())
                .summary(EvaluationModelVersionCompareResponse.SummaryDto.builder()
                        .added((int) added)
                        .removed((int) removed)
                        .changed((int) changed)
                        .weightDelta(weightDelta)
                        .thresholdsChanged(thresholdsChanged)
                        .scoringSettingsChanged(scoringSettingsChanged)
                        .build())
                .diffs(List.copyOf(diffs))
                .build();
    }

    private void compareVersion(
            AgentOpsEvaluationModelVersion left,
            AgentOpsEvaluationModelVersion right,
            List<EvaluationModelVersionCompareResponse.DiffItemDto> diffs
    ) {
        ScoreVerdictThresholds leftThresholds = verdictThresholdService.resolve(left.getVerdictThresholds());
        ScoreVerdictThresholds rightThresholds = verdictThresholdService.resolve(right.getVerdictThresholds());
        compare("verdict_threshold", null, "pass", "Pass threshold", "pass", leftThresholds.passThreshold(), rightThresholds.passThreshold(), "high", diffs);
        compare("verdict_threshold", null, "warn", "Warn threshold", "warn", leftThresholds.warnThreshold(), rightThresholds.warnThreshold(), "medium", diffs);
        compare("verdict_threshold", null, "fail", "Fail threshold", "fail", leftThresholds.failThreshold(), rightThresholds.failThreshold(), "medium", diffs);

        Map<String, Object> leftSettings = scoringSettingsResolver.toMap(scoringSettingsResolver.resolve(left.getNormalizationConfig()));
        Map<String, Object> rightSettings = scoringSettingsResolver.toMap(scoringSettingsResolver.resolve(right.getNormalizationConfig()));
        leftSettings.keySet().stream()
                .sorted()
                .forEach(key -> compareText(
                        "scoring_settings",
                        null,
                        key,
                        key,
                        key,
                        stringify(leftSettings.get(key)),
                        stringify(rightSettings.get(key)),
                        "medium",
                        diffs
                ));
    }

    private void compareGroups(
            List<EvaluationModelGroupRuleResponse> leftGroups,
            List<EvaluationModelGroupRuleResponse> rightGroups,
            List<EvaluationModelVersionCompareResponse.DiffItemDto> diffs
    ) {
        Map<UUID, EvaluationModelGroupRuleResponse> leftById = leftGroups.stream()
                .collect(Collectors.toMap(EvaluationModelGroupRuleResponse::groupId, Function.identity(), (left, right) -> left, LinkedHashMap::new));
        Map<UUID, EvaluationModelGroupRuleResponse> rightById = rightGroups.stream()
                .collect(Collectors.toMap(EvaluationModelGroupRuleResponse::groupId, Function.identity(), (left, right) -> left, LinkedHashMap::new));
        List<UUID> ids = union(leftById, rightById);
        for (UUID id : ids) {
            EvaluationModelGroupRuleResponse left = leftById.get(id);
            EvaluationModelGroupRuleResponse right = rightById.get(id);
            String code = firstNonNull(left == null ? null : left.groupCode(), right == null ? null : right.groupCode(), String.valueOf(id));
            String name = firstNonNull(left == null ? null : left.groupName(), right == null ? null : right.groupName(), code);
            if (left == null || right == null) {
                diffs.add(diff("group_rule", id, code, name, "presence", left == null ? null : "present", right == null ? null : "present", null, "high"));
                continue;
            }
            compare("group_rule", id, code, name, "weightPercent", left.weightPercent(), right.weightPercent(), "high", diffs);
            compare("group_rule", id, code, name, "targetValue", left.targetValue(), right.targetValue(), "medium", diffs);
            compare("group_rule", id, code, name, "warnThreshold", left.warnThreshold(), right.warnThreshold(), "medium", diffs);
            compare("group_rule", id, code, name, "failThreshold", left.failThreshold(), right.failThreshold(), "high", diffs);
            compareText("group_rule", id, code, name, "hardGateAction", left.hardGateAction(), right.hardGateAction(), "high", diffs);
            compareText("group_rule", id, code, name, "severity", left.severity(), right.severity(), "medium", diffs);
            compareText("group_rule", id, code, name, "impactMode", left.impactMode(), right.impactMode(), "medium", diffs);
        }
    }

    private void compareRules(
            List<EvaluationModelRuleResponse> leftRules,
            List<EvaluationModelRuleResponse> rightRules,
            List<EvaluationModelVersionCompareResponse.DiffItemDto> diffs
    ) {
        Map<UUID, EvaluationModelRuleResponse> leftById = leftRules.stream()
                .collect(Collectors.toMap(EvaluationModelRuleResponse::metricId, Function.identity(), (left, right) -> left, LinkedHashMap::new));
        Map<UUID, EvaluationModelRuleResponse> rightById = rightRules.stream()
                .collect(Collectors.toMap(EvaluationModelRuleResponse::metricId, Function.identity(), (left, right) -> left, LinkedHashMap::new));
        List<UUID> ids = union(leftById, rightById);
        for (UUID id : ids) {
            EvaluationModelRuleResponse left = leftById.get(id);
            EvaluationModelRuleResponse right = rightById.get(id);
            String code = firstNonNull(left == null ? null : left.metricCode(), right == null ? null : right.metricCode(), String.valueOf(id));
            String name = firstNonNull(left == null ? null : left.metricName(), right == null ? null : right.metricName(), code);
            if (left == null || right == null) {
                diffs.add(diff("metric_rule", id, code, name, "presence", left == null ? null : "present", right == null ? null : "present", null, "high"));
                continue;
            }
            compare("metric_rule", id, code, name, "weightPercent", left.weightPercent(), right.weightPercent(), "high", diffs);
            compare("metric_rule", id, code, name, "targetValue", left.targetValue(), right.targetValue(), "medium", diffs);
            compare("metric_rule", id, code, name, "warnThreshold", left.warnThreshold(), right.warnThreshold(), "medium", diffs);
            compare("metric_rule", id, code, name, "failThreshold", left.failThreshold(), right.failThreshold(), "high", diffs);
            compareText("metric_rule", id, code, name, "hardGate", String.valueOf(left.hardGate()), String.valueOf(right.hardGate()), "high", diffs);
            compareText("metric_rule", id, code, name, "hardGateAction", left.hardGateAction(), right.hardGateAction(), "high", diffs);
            compareText("metric_rule", id, code, name, "severity", left.severity(), right.severity(), "medium", diffs);
            compareText("metric_rule", id, code, name, "impactMode", left.impactMode(), right.impactMode(), "medium", diffs);
            compareText("metric_rule", id, code, name, "included", String.valueOf(left.included()), String.valueOf(right.included()), "medium", diffs);
        }
    }

    private void compare(
            String scope,
            UUID entityId,
            String entityCode,
            String entityName,
            String field,
            BigDecimal left,
            BigDecimal right,
            String severity,
            List<EvaluationModelVersionCompareResponse.DiffItemDto> diffs
    ) {
        if (Objects.equals(left, right)) {
            return;
        }
        BigDecimal delta = left == null || right == null ? null : right.subtract(left);
        diffs.add(diff(scope, entityId, entityCode, entityName, field, stringify(left), stringify(right), delta, severity));
    }

    private void compareText(
            String scope,
            UUID entityId,
            String entityCode,
            String entityName,
            String field,
            String left,
            String right,
            String severity,
            List<EvaluationModelVersionCompareResponse.DiffItemDto> diffs
    ) {
        if (Objects.equals(left, right)) {
            return;
        }
        diffs.add(diff(scope, entityId, entityCode, entityName, field, left, right, null, severity));
    }

    private EvaluationModelVersionCompareResponse.DiffItemDto diff(
            String scope,
            UUID entityId,
            String entityCode,
            String entityName,
            String field,
            String leftValue,
            String rightValue,
            BigDecimal delta,
            String severity
    ) {
        return EvaluationModelVersionCompareResponse.DiffItemDto.builder()
                .scope(scope)
                .entityId(entityId)
                .entityCode(entityCode)
                .entityName(entityName)
                .field(field)
                .leftValue(leftValue)
                .rightValue(rightValue)
                .delta(delta)
                .severity(severity)
                .build();
    }

    private <T> List<UUID> union(Map<UUID, T> left, Map<UUID, T> right) {
        List<UUID> ids = new ArrayList<>(left.keySet());
        right.keySet().stream()
                .filter(id -> !left.containsKey(id))
                .forEach(ids::add);
        return ids;
    }

    private String stringify(Object value) {
        return value == null ? null : String.valueOf(value);
    }

    @SafeVarargs
    private final <T> T firstNonNull(T... values) {
        for (T value : values) {
            if (value != null) {
                return value;
            }
        }
        return null;
    }
}
