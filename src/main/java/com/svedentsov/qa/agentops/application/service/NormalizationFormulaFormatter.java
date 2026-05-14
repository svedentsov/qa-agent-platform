package com.svedentsov.qa.agentops.application.service;

import com.svedentsov.qa.agentops.api.dto.response.EvaluationModelRuleResponse;
import org.springframework.stereotype.Component;

import java.util.Locale;

@Component
public class NormalizationFormulaFormatter {

    public String strategy(EvaluationModelRuleResponse rule) {
        if (hasText(rule.normalizationOverride())) {
            return normalize(rule.normalizationOverride());
        }
        if (hasText(rule.normalization())) {
            return normalize(rule.normalization());
        }
        String direction = normalize(rule.metricDirection());
        if ("lower_is_better".equals(direction)) {
            return "min_max_inverse";
        }
        if ("target_range".equals(direction)) {
            return "target_range";
        }
        if ("boolean_pass".equals(direction)) {
            return "boolean_pass";
        }
        return "min_max";
    }

    public String label(String strategy) {
        return switch (normalize(strategy)) {
            case "min_max_inverse" -> "Линейная (обратная)";
            case "log" -> "Логарифмическая";
            case "log_inverse" -> "Логарифмическая (обратная)";
            case "target_range" -> "Целевой диапазон";
            case "boolean_pass" -> "Булев проход";
            default -> "Линейная";
        };
    }

    public String directionLabel(String direction) {
        return switch (normalize(direction)) {
            case "lower_is_better" -> "Ниже - лучше";
            case "target_range" -> "Целевой диапазон";
            case "boolean_pass" -> "Да/нет";
            default -> "Выше - лучше";
        };
    }

    public String displayFormula(EvaluationModelRuleResponse rule) {
        return switch (strategy(rule)) {
            case "min_max_inverse" -> "100 - ((x - цель) / (провал - цель)) * 100";
            case "log" -> "log1p(x - мин.) / log1p(цель - мин.) * 100";
            case "log_inverse" -> "log1p(провал - x) / log1p(провал - цель) * 100";
            case "target_range" -> "100 - расстояние(x, целевой_диапазон) / допустимое_отклонение * 100";
            case "boolean_pass" -> "x > 0 ? 100 : 0";
            default -> "(x - нижняя_граница) / (цель - нижняя_граница) * 100";
        };
    }

    public boolean invertEnabled(EvaluationModelRuleResponse rule) {
        String strategy = strategy(rule);
        return "min_max_inverse".equals(strategy) || "log_inverse".equals(strategy)
                || "lower_is_better".equals(normalize(rule.metricDirection()));
    }

    public boolean clampEnabled() {
        return true;
    }

    private String normalize(String value) {
        if (!hasText(value)) {
            return "";
        }
        return value.trim().toLowerCase(Locale.ROOT).replace('-', '_');
    }

    private boolean hasText(String value) {
        return value != null && !value.isBlank();
    }
}
