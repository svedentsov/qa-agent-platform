package com.svedentsov.qa.agentops.application.service;

import com.svedentsov.qa.agentops.api.dto.response.SignalQualityCheckResponse;
import com.svedentsov.qa.agentops.api.dto.response.SignalQualityHistoryResponse;
import com.svedentsov.qa.agentops.api.dto.response.SignalQualityReferenceResponse;
import com.svedentsov.qa.agentops.api.dto.response.SignalQualityRuleResponse;
import com.svedentsov.qa.agentops.api.dto.response.SignalQualityViolationResponse;
import com.svedentsov.qa.agentops.domain.signalquality.entity.AgentOpsSignalQualityCheck;
import com.svedentsov.qa.agentops.domain.signalquality.entity.AgentOpsSignalQualityProfile;
import com.svedentsov.qa.agentops.domain.signalquality.entity.AgentOpsSignalQualityRule;
import com.svedentsov.qa.agentops.domain.signalquality.entity.AgentOpsSignalQualityRuleGroup;
import com.svedentsov.qa.agentops.domain.signalquality.entity.AgentOpsSignalQualityViolation;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;
import java.util.UUID;

@Component
@RequiredArgsConstructor
public class SignalQualityResponseMapper {

    private final AgentOpsJsonService jsonService;

    public SignalQualityRuleResponse mapRule(
            AgentOpsSignalQualityRule rule,
            AgentOpsSignalQualityRuleGroup group
    ) {
        return SignalQualityRuleResponse.builder()
                .id(rule.getId())
                .code(rule.getCode())
                .name(rule.getName())
                .description(rule.getDescription())
                .signalCode(rule.getSignalCode())
                .conditionType(rule.getConditionType())
                .conditionConfig(jsonService.toMap(rule.getConditionConfig()))
                .severity(rule.getSeverity())
                .action(rule.getAction())
                .domain(rule.getDomain())
                .groupId(rule.getGroupId())
                .groupCode(group == null ? null : group.getCode())
                .groupName(group == null ? null : group.getName())
                .metricCodes(jsonService.toStringList(rule.getMetricCodes()))
                .enabled(rule.isEnabled())
                .lastTriggeredAt(rule.getLastTriggeredAt())
                .createdAt(rule.getCreatedAt())
                .updatedAt(rule.getUpdatedAt())
                .changedBy(rule.getChangedBy())
                .build();
    }

    public SignalQualityReferenceResponse.GroupDto mapGroup(AgentOpsSignalQualityRuleGroup group) {
        return SignalQualityReferenceResponse.GroupDto.builder()
                .id(group.getId())
                .code(group.getCode())
                .name(group.getName())
                .description(group.getDescription())
                .sortOrder(group.getSortOrder())
                .enabled(group.isEnabled())
                .createdAt(group.getCreatedAt())
                .updatedAt(group.getUpdatedAt())
                .build();
    }

    public SignalQualityReferenceResponse.ProfileDto mapProfile(AgentOpsSignalQualityProfile profile) {
        return SignalQualityReferenceResponse.ProfileDto.builder()
                .id(profile.getId())
                .code(profile.getCode())
                .name(profile.getName())
                .description(profile.getDescription())
                .ruleCodes(jsonService.toStringList(profile.getRuleCodes()))
                .enabled(profile.isEnabled())
                .createdAt(profile.getCreatedAt())
                .updatedAt(profile.getUpdatedAt())
                .build();
    }

    public SignalQualityCheckResponse mapCheck(
            AgentOpsSignalQualityCheck check,
            List<AgentOpsSignalQualityViolation> violations
    ) {
        Map<String, Object> context = jsonService.toMap(check.getContext());
        SignalQualityCheckResponse.SeverityCountsDto counts = severityCounts(jsonService.toMap(check.getSeverityCounts()));
        return SignalQualityCheckResponse.builder()
                .id(check.getId())
                .runId(check.getRunId())
                .scorecardId(check.getScorecardId())
                .status(check.getStatus())
                .agentName(stringValue(context.get("agentName")))
                .scenario(stringValue(context.get("scenario")))
                .domain(stringValue(context.get("domain")))
                .profileCode(check.getProfileCode())
                .startedAt(check.getStartedAt())
                .completedAt(check.getCompletedAt())
                .severityCounts(counts)
                .metricCalculationStatus(check.getMetricCalculationStatus())
                .context(context)
                .violations(violations == null ? List.of() : violations.stream().map(this::mapViolation).toList())
                .build();
    }

    public SignalQualityViolationResponse mapViolation(AgentOpsSignalQualityViolation violation) {
        return SignalQualityViolationResponse.builder()
                .id(violation.getId())
                .checkId(violation.getCheckId())
                .ruleId(violation.getRuleId())
                .ruleCode(violation.getRuleCode())
                .ruleName(violation.getRuleName())
                .signalCode(violation.getSignalCode())
                .severity(violation.getSeverity())
                .action(violation.getAction())
                .actualValue(jsonValue(violation.getActualValue()))
                .expectedValue(jsonValue(violation.getExpectedValue()))
                .message(violation.getMessage())
                .metricCodes(jsonService.toStringList(violation.getMetricCodes()))
                .createdAt(violation.getCreatedAt())
                .build();
    }

    public SignalQualityHistoryResponse mapHistory(AgentOpsSignalQualityCheck check) {
        SignalQualityCheckResponse.SeverityCountsDto counts = severityCounts(jsonService.toMap(check.getSeverityCounts()));
        return SignalQualityHistoryResponse.builder()
                .checkId(check.getId())
                .runId(check.getRunId())
                .profileCode(check.getProfileCode())
                .status(check.getStatus())
                .metricCalculationStatus(check.getMetricCalculationStatus())
                .critical(counts.critical())
                .medium(counts.medium())
                .low(counts.low())
                .completedAt(check.getCompletedAt())
                .build();
    }

    private SignalQualityCheckResponse.SeverityCountsDto severityCounts(Map<String, Object> values) {
        return SignalQualityCheckResponse.SeverityCountsDto.builder()
                .critical(intValue(values.get("critical")))
                .medium(intValue(values.get("medium")))
                .low(intValue(values.get("low")))
                .build();
    }

    private Object jsonValue(io.r2dbc.postgresql.codec.Json json) {
        if (json == null) {
            return null;
        }
        try {
            String text = json.asString();
            if ("null".equals(text)) {
                return null;
            }
            if (text.startsWith("{")) {
                return jsonService.toMap(json);
            }
            if (text.startsWith("[")) {
                return jsonService.toStringList(json);
            }
            return text.replaceAll("^\"|\"$", "");
        } catch (RuntimeException ignored) {
            return null;
        }
    }

    private int intValue(Object value) {
        if (value instanceof Number number) {
            return number.intValue();
        }
        if (value == null) {
            return 0;
        }
        try {
            return Integer.parseInt(value.toString());
        } catch (NumberFormatException ignored) {
            return 0;
        }
    }

    private String stringValue(Object value) {
        return value == null ? null : value.toString();
    }
}
