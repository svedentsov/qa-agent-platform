package com.svedentsov.qa.agentops.domain.scoring.service;

import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

@Service
public class MetricAggregationService {

    private static final MathContext MATH_CONTEXT = MathContext.DECIMAL64;

    public BigDecimal aggregate(List<BigDecimal> rawValues, String aggregation) {
        if (rawValues == null || rawValues.isEmpty()) {
            return null;
        }

        List<BigDecimal> values = rawValues.stream()
                .filter(Objects::nonNull)
                .toList();
        if (values.isEmpty()) {
            return null;
        }

        return switch (normalizeAggregation(aggregation)) {
            case "min" -> values.stream().min(Comparator.naturalOrder()).orElse(null);
            case "max" -> values.stream().max(Comparator.naturalOrder()).orElse(null);
            case "sum" -> values.stream().reduce(BigDecimal.ZERO, BigDecimal::add);
            case "p50", "median" -> percentile(values, 0.50);
            case "p95" -> percentile(values, 0.95);
            case "p99" -> percentile(values, 0.99);
            case "average", "avg", "mean" -> average(values);
            default -> average(values);
        };
    }

    private BigDecimal average(List<BigDecimal> values) {
        BigDecimal sum = values.stream().reduce(BigDecimal.ZERO, BigDecimal::add);
        return sum.divide(BigDecimal.valueOf(values.size()), MATH_CONTEXT)
                .setScale(4, RoundingMode.HALF_UP);
    }

    private BigDecimal percentile(List<BigDecimal> values, double percentile) {
        List<BigDecimal> sorted = values.stream()
                .sorted()
                .toList();
        int nearestRank = (int) Math.ceil(percentile * sorted.size());
        int index = Math.max(0, Math.min(sorted.size() - 1, nearestRank - 1));
        return sorted.get(index);
    }

    private String normalizeAggregation(String aggregation) {
        if (aggregation == null || aggregation.isBlank()) {
            return "average";
        }
        return aggregation.trim()
                .toLowerCase(Locale.ROOT)
                .replace('-', '_');
    }
}
