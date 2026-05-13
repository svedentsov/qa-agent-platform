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
                    "Сумма весов групп",
                    "Сумма весов включенных групп должна быть 100%, сейчас " + groupWeight.stripTrailingZeros().toPlainString() + "%.",
                    "group",
                    null,
                    null,
                    "Скорректируйте веса включенных групп так, чтобы сумма была 100%."
            ));
        }

        if (supportedAgentTypes == null || supportedAgentTypes.isEmpty()) {
            conflicts.add(conflict(
                    "NO_SUPPORTED_AGENT_TYPES",
                    "medium",
                    "Нет поддерживаемых типов агентов",
                    "У профиля не выбраны поддерживаемые типы агентов.",
                    "profile",
                    null,
                    "Профиль",
                    "Выберите хотя бы один поддерживаемый тип агента для профиля."
            ));
        }

        groups.forEach(group -> validateGroup(group, conflicts));
        groups.stream()
                .flatMap(group -> group.metrics().stream())
                .forEach(metric -> validateMetric(metric, profileDomainCode, conflicts));

        return conflicts;
    }

    private void validateGroup(
            DomainProfilesWorkspaceResponse.GroupRowDto group,
            List<DomainProfilesWorkspaceResponse.ConflictDto> conflicts
    ) {
        EvaluationModelGroupRuleResponse rule = group.rule();
        if (rule == null) {
            return;
        }
        if (rule.hardGate() && rule.failThreshold() == null) {
            String affectedEntityName = displayGroup(rule);
            conflicts.add(conflict(
                    "HARD_GATE_THRESHOLD_MISSING",
                    "high",
                    "Порог жесткого условия не задан",
                    "Группа " + affectedEntityName + " настроена как жесткое условие, но порог отказа не задан.",
                    "group",
                    rule.id(),
                    affectedEntityName,
                    "Задайте порог отказа для группового жесткого условия или отключите жесткое условие."
            ));
        }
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
        if (rule.hardGate() && fail == null) {
            String affectedEntityName = displayMetric(rule);
            conflicts.add(conflict(
                    "HARD_GATE_THRESHOLD_MISSING",
                    "high",
                    "Порог жесткого условия не задан",
                    "Метрика " + affectedEntityName + " настроена как жесткое условие, но порог отказа не задан.",
                    "metric",
                    rule.id(),
                    affectedEntityName,
                    "Задайте порог отказа для метрики с жестким условием или отключите жесткое условие."
            ));
        }
        if (warn != null && fail != null) {
            boolean lowerIsBetter = direction.contains("lower");
            boolean invalid = lowerIsBetter ? warn.compareTo(fail) > 0 : warn.compareTo(fail) < 0;
            if (invalid) {
                String affectedEntityName = displayMetric(rule);
                conflicts.add(conflict(
                        "THRESHOLD_ORDER",
                        "high",
                        "Порядок порогов",
                        "У метрики " + affectedEntityName + " нарушен порядок порогов предупреждения и отказа.",
                        "metric",
                        rule.id(),
                        affectedEntityName,
                        "Проверьте, что пороги предупреждения и отказа соответствуют направлению метрики."
                ));
            }
        }

        boolean escalates = "escalate".equalsIgnoreCase(rule.hardGateAction())
                || "warning".equalsIgnoreCase(rule.gateMode());
        if (rule.hardGate() && escalates && isBlank(metric.escalationTarget())) {
            String affectedEntityName = displayMetric(rule);
            conflicts.add(conflict(
                    "ESCALATION_TARGET_MISSING",
                    "medium",
                    "Не задана цель эскалации",
                    "Метрика " + affectedEntityName + " эскалируется по жесткому порогу, но цель эскалации не задана.",
                    "metric",
                    rule.id(),
                    affectedEntityName,
                    "Укажите цель эскалации для правила или смените действие жесткого условия."
            ));
        }

        if (metricDomainMismatch(metric, profileDomainCode)) {
            String affectedEntityName = displayMetric(rule);
            conflicts.add(conflict(
                    "METRIC_DOMAIN_MISMATCH",
                    "medium",
                    "Несовпадение домена метрики",
                    "Метрика " + affectedEntityName + " включена в профиль домена "
                            + profileDomainCode + ", но в каталоге метрик не отмечена для этого домена"
                            + catalogDomainSuffix(metric.catalogDomains()) + ".",
                    "metric",
                    rule.id(),
                    affectedEntityName,
                    "Свяжите метрику с доменом в каталоге или исключите ее из профиля."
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
            String title,
            String message,
            String ruleKind,
            java.util.UUID ruleId,
            String affectedEntityName,
            String suggestedFix
    ) {
        return DomainProfilesWorkspaceResponse.ConflictDto.builder()
                .code(code)
                .severity(severity)
                .title(title)
                .message(message)
                .ruleKind(ruleKind)
                .ruleId(ruleId)
                .affectedEntityName(affectedEntityName)
                .suggestedFix(suggestedFix)
                .build();
    }

    private String displayMetric(EvaluationModelRuleResponse rule) {
        if (rule.metricCode() != null && !rule.metricCode().isBlank()) {
            return rule.metricCode();
        }
        return String.valueOf(rule.metricId());
    }

    private String displayGroup(EvaluationModelGroupRuleResponse rule) {
        if (rule.groupCode() != null && !rule.groupCode().isBlank()) {
            return rule.groupCode();
        }
        return String.valueOf(rule.groupId());
    }

    private BigDecimal valueOrZero(BigDecimal value) {
        return value == null ? BigDecimal.ZERO : value;
    }

    private boolean isBlank(String value) {
        return value == null || value.isBlank();
    }
}
