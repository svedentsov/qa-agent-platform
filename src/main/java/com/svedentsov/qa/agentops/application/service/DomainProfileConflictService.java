package com.svedentsov.qa.agentops.application.service;

import com.svedentsov.qa.agentops.api.dto.response.DomainProfilesWorkspaceResponse;
import com.svedentsov.qa.agentops.api.dto.response.EvaluationModelGroupRuleResponse;
import com.svedentsov.qa.agentops.api.dto.response.EvaluationModelRuleResponse;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

@Service
public class DomainProfileConflictService {

    private static final BigDecimal ONE_HUNDRED = BigDecimal.valueOf(100);

    public List<DomainProfilesWorkspaceResponse.ConflictDto> detect(
            List<DomainProfilesWorkspaceResponse.GroupRowDto> groups,
            List<String> supportedAgentTypes,
            String profileDomainCode
    ) {
        List<DomainProfilesWorkspaceResponse.ConflictDto> conflicts = new ArrayList<>();

        BigDecimal groupWeight = groups.stream()
                .map(DomainProfilesWorkspaceResponse.GroupRowDto::rule)
                .filter(EvaluationModelGroupRuleResponse::included)
                .map(EvaluationModelGroupRuleResponse::weightPercent)
                .map(this::valueOrZero)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        if (groupWeight.compareTo(ONE_HUNDRED) != 0) {
            conflicts.add(conflict(
                    "GROUP_WEIGHT_SUM",
                    "high",
                    "Сумма весов включенных групп должна быть 100%, сейчас " + groupWeight.stripTrailingZeros().toPlainString() + "%.",
                    "group",
                    null
            ));
        }

        if (supportedAgentTypes == null || supportedAgentTypes.isEmpty()) {
            conflicts.add(conflict(
                    "NO_SUPPORTED_AGENT_TYPES",
                    "medium",
                    "У профиля не выбраны поддерживаемые типы агентов.",
                    "profile",
                    null
            ));
        }

        groups.stream()
                .flatMap(group -> group.metrics().stream())
                .forEach(metric -> validateMetric(metric, profileDomainCode, conflicts));

        return conflicts;
    }

    private void validateMetric(
            DomainProfilesWorkspaceResponse.MetricRowDto metric,
            String profileDomainCode,
            List<DomainProfilesWorkspaceResponse.ConflictDto> conflicts
    ) {
        EvaluationModelRuleResponse rule = metric.rule();
        if (rule == null) {
            return;
        }
        String direction = rule.metricDirection() == null ? "" : rule.metricDirection().toLowerCase(java.util.Locale.ROOT);
        BigDecimal warn = rule.warnThreshold();
        BigDecimal fail = rule.failThreshold();
        if (warn != null && fail != null) {
            boolean lowerIsBetter = direction.contains("lower");
            boolean invalid = lowerIsBetter ? warn.compareTo(fail) > 0 : warn.compareTo(fail) < 0;
            if (invalid) {
                conflicts.add(conflict(
                        "THRESHOLD_ORDER",
                        "high",
                        "У метрики " + displayMetric(rule) + " нарушен порядок порогов предупреждения и провала.",
                        "metric",
                        rule.id()
                ));
            }
        }

        boolean escalates = "escalate".equalsIgnoreCase(rule.hardGateAction())
                || "warning".equalsIgnoreCase(rule.gateMode());
        if (rule.hardGate() && escalates && isBlank(metric.escalationTarget())) {
            conflicts.add(conflict(
                    "ESCALATION_TARGET_MISSING",
                    "medium",
                    "Метрика " + displayMetric(rule) + " эскалируется по жесткому порогу, но цель эскалации не задана.",
                    "metric",
                    rule.id()
            ));
        }

        if (metricDomainMismatch(metric, profileDomainCode)) {
            conflicts.add(conflict(
                    "METRIC_DOMAIN_MISMATCH",
                    "medium",
                    "Метрика " + displayMetric(rule) + " включена в профиль домена "
                            + profileDomainCode + ", но в каталоге метрик не отмечена для этого домена"
                            + catalogDomainSuffix(metric.catalogDomains()) + ".",
                    "metric",
                    rule.id()
            ));
        }
    }

    private boolean metricDomainMismatch(DomainProfilesWorkspaceResponse.MetricRowDto metric, String profileDomainCode) {
        EvaluationModelRuleResponse rule = metric.rule();
        String normalizedProfileDomain = normalizeDomain(profileDomainCode);
        if (rule == null
                || !rule.included()
                || normalizedProfileDomain.isBlank()
                || "universal".equals(normalizedProfileDomain)) {
            return false;
        }
        List<DomainProfilesWorkspaceResponse.MetricDomainDto> domains = metric.catalogDomains();
        if (domains == null || domains.isEmpty()) {
            return true;
        }
        return domains.stream()
                .noneMatch(domain -> normalizedProfileDomain.equals(normalizeDomain(domain.code()))
                        || normalizedProfileDomain.equals(normalizeDomain(domain.name())));
    }

    private String catalogDomainSuffix(List<DomainProfilesWorkspaceResponse.MetricDomainDto> domains) {
        if (domains == null || domains.isEmpty()) {
            return ": домены каталога не заданы";
        }
        String labels = domains.stream()
                .map(domain -> {
                    if (domain.name() != null && !domain.name().isBlank()) {
                        return domain.name();
                    }
                    return domain.code();
                })
                .filter(value -> value != null && !value.isBlank())
                .distinct()
                .reduce((left, right) -> left + ", " + right)
                .orElse("не заданы");
        return ": домены каталога — " + labels;
    }

    private String normalizeDomain(String value) {
        if (value == null) {
            return "";
        }
        return value.trim()
                .toLowerCase(Locale.ROOT)
                .replace('_', '-');
    }

    private DomainProfilesWorkspaceResponse.ConflictDto conflict(
            String code,
            String severity,
            String message,
            String ruleKind,
            java.util.UUID ruleId
    ) {
        return DomainProfilesWorkspaceResponse.ConflictDto.builder()
                .code(code)
                .severity(severity)
                .message(message)
                .ruleKind(ruleKind)
                .ruleId(ruleId)
                .build();
    }

    private String displayMetric(EvaluationModelRuleResponse rule) {
        if (rule.metricCode() != null && !rule.metricCode().isBlank()) {
            return rule.metricCode();
        }
        return String.valueOf(rule.metricId());
    }

    private BigDecimal valueOrZero(BigDecimal value) {
        return value == null ? BigDecimal.ZERO : value;
    }

    private boolean isBlank(String value) {
        return value == null || value.isBlank();
    }
}
