package com.svedentsov.qa.agentops.application.service;

import com.svedentsov.qa.agentops.api.dto.response.DomainProfilesWorkspaceResponse;
import com.svedentsov.qa.agentops.api.dto.response.EvaluationModelRuleResponse;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Service
public class DomainProfilePreviewService {
    private static final Map<String, String> GATE_ACTION_LABELS = Map.of(
            "block", "Блокировать",
            "escalate", "Эскалировать",
            "warning", "Предупредить"
    );

    public Map<String, Object> build(
            DomainProfilesWorkspaceResponse.ProfileDto profile,
            DomainProfilesWorkspaceResponse.ProfileMatrixDto matrix,
            String environment
    ) {
        Map<String, Object> root = new LinkedHashMap<>();
        if (profile == null || matrix == null) {
            root.put("профиль", null);
            root.put("среда", displayEnvironment(environment));
            root.put("группы", List.of());
            return root;
        }

        root.put("профиль", profile.name());
        root.put("код_профиля", profile.profileCode());
        root.put("домен", profile.domainCode());
        root.put("наследуется_от", profile.inheritsFromName());
        root.put("среда", displayEnvironment(environment));
        root.put("версия", matrix.version());
        root.put("статус", statusLabel(matrix.status()));
        root.put("логика_жестких_порогов", "любой_провал");
        root.put("конфликты", matrix.conflicts().stream().map(DomainProfilesWorkspaceResponse.ConflictDto::message).toList());
        root.put("группы", matrix.groups().stream().map(this::groupPreview).toList());
        return root;
    }

    private Map<String, Object> groupPreview(DomainProfilesWorkspaceResponse.GroupRowDto group) {
        Map<String, Object> preview = new LinkedHashMap<>();
        preview.put("название", groupName(group));
        preview.put("код", group.rule().groupCode());
        preview.put("вес", group.rule().weightPercent());
        preview.put("происхождение", originLabel(group.origin()));
        preview.put("метрики", group.metrics().stream().map(this::metricPreview).toList());
        return preview;
    }

    private Map<String, Object> metricPreview(DomainProfilesWorkspaceResponse.MetricRowDto row) {
        EvaluationModelRuleResponse rule = row.rule();
        Map<String, Object> preview = new LinkedHashMap<>();
        preview.put("название", metricName(rule));
        preview.put("код", rule.metricCode());
        preview.put("вес", rule.weightPercent());
        preview.put("проход", rule.targetValue());
        preview.put("предупреждение", rule.warnThreshold());
        preview.put("провал", rule.failThreshold());
        preview.put("жесткий_порог", rule.hardGate());
        preview.put("действие_порога", gateActionLabel(rule.hardGateAction()));
        preview.put("происхождение", originLabel(row.origin()));
        if (row.environmentOverride() != null) {
            List<String> fields = new ArrayList<>();
            if (row.environmentOverride().weightPercent() != null) {
                fields.add("вес");
            }
            if (row.environmentOverride().warnThreshold() != null || row.environmentOverride().failThreshold() != null) {
                fields.add("пороги");
            }
            if (row.environmentOverride().hardGate() != null || row.environmentOverride().hardGateAction() != null) {
                fields.add("жесткий_порог");
            }
            preview.put("переопределение_среды", fields);
        }
        return preview;
    }

    private String groupName(DomainProfilesWorkspaceResponse.GroupRowDto group) {
        String code = group.rule().groupCode();
        return group.rule().groupName() == null ? code : group.rule().groupName();
    }

    private String metricName(EvaluationModelRuleResponse rule) {
        String code = rule.metricCode();
        return rule.metricName() == null ? code : rule.metricName();
    }

    private String displayEnvironment(String environment) {
        if (environment == null || environment.isBlank()) {
            return null;
        }
        return environment;
    }

    private String statusLabel(String status) {
        if (status == null || status.isBlank()) {
            return null;
        }
        return switch (status.toLowerCase(java.util.Locale.ROOT)) {
            case "active" -> "Активен";
            case "draft" -> "Черновик";
            case "published" -> "Опубликован";
            case "archived" -> "В архиве";
            default -> status;
        };
    }

    private String originLabel(String origin) {
        if (origin == null || origin.isBlank()) {
            return "Локально";
        }
        return switch (origin.toLowerCase(java.util.Locale.ROOT)) {
            case "inherited" -> "Наследуется";
            case "overridden" -> "Переопределено";
            default -> "Локально";
        };
    }

    private String gateActionLabel(String action) {
        if (action == null || action.isBlank()) {
            return null;
        }
        return GATE_ACTION_LABELS.getOrDefault(action, action);
    }
}
