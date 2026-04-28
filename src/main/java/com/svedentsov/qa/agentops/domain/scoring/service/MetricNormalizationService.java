package com.svedentsov.qa.agentops.domain.scoring.service;

import com.svedentsov.qa.agentops.domain.scoring.model.MetricDirection;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.util.Locale;

@Service
public class MetricNormalizationService {

    private static final MathContext MATH_CONTEXT = MathContext.DECIMAL64;
    private static final BigDecimal ZERO = BigDecimal.ZERO;
    private static final BigDecimal ONE = BigDecimal.ONE;

    public BigDecimal normalize(
            BigDecimal rawValue,
            BigDecimal minValue,
            BigDecimal targetValue,
            BigDecimal failThreshold,
            MetricDirection direction
    ) {
        if (rawValue == null) {
            return null;
        }
        return normalizeByDirection(rawValue, minValue, targetValue, failThreshold, direction);
    }

    public BigDecimal normalize(
            BigDecimal rawValue,
            BigDecimal minValue,
            BigDecimal targetValue,
            BigDecimal failThreshold,
            MetricDirection direction,
            String normalization
    ) {
        if (rawValue == null) {
            return null;
        }
        String strategy = normalizeStrategy(normalization);
        if (strategy == null) {
            return normalizeByDirection(rawValue, minValue, targetValue, failThreshold, direction);
        }
        return switch (strategy) {
            case "min_max" -> normalizeMinMax(rawValue, minValue, targetValue, failThreshold);
            case "min_max_inverse" -> normalizeMinMaxInverse(rawValue, targetValue, failThreshold);
            case "log" -> normalizeLog(rawValue, minValue, targetValue, failThreshold);
            case "log_inverse" -> normalizeLogInverse(rawValue, targetValue, failThreshold);
            case "target_range" -> normalizeTargetRange(rawValue, minValue, targetValue, failThreshold);
            case "boolean_pass" -> rawValue.compareTo(ZERO) > 0 ? ONE : ZERO;
            default -> normalizeByDirection(rawValue, minValue, targetValue, failThreshold, direction);
        };
    }

    private BigDecimal normalizeByDirection(
            BigDecimal rawValue,
            BigDecimal minValue,
            BigDecimal targetValue,
            BigDecimal failThreshold,
            MetricDirection direction
    ) {
        return switch (direction) {
            case HIGHER_IS_BETTER -> normalizeHigherIsBetter(rawValue, targetValue, failThreshold);
            case LOWER_IS_BETTER -> normalizeLowerIsBetter(rawValue, targetValue, failThreshold);
            case BOOLEAN_PASS -> rawValue.compareTo(ZERO) > 0 ? ONE : ZERO;
            case TARGET_RANGE -> normalizeTargetRange(rawValue, minValue, targetValue, failThreshold);
        };
    }

    private BigDecimal normalizeMinMax(BigDecimal rawValue, BigDecimal minValue, BigDecimal targetValue, BigDecimal failThreshold) {
        BigDecimal lowerBound = minValue == null ? failThreshold : minValue;
        requireRange(lowerBound, targetValue, "Metric min/fail and target thresholds must be present and ordered for min_max normalization");
        if (rawValue.compareTo(targetValue) >= 0) {
            return ONE;
        }
        if (rawValue.compareTo(lowerBound) <= 0) {
            return ZERO;
        }
        return clamp(rawValue.subtract(lowerBound)
                .divide(targetValue.subtract(lowerBound), MATH_CONTEXT));
    }

    private BigDecimal normalizeMinMaxInverse(BigDecimal rawValue, BigDecimal targetValue, BigDecimal failThreshold) {
        return normalizeLowerIsBetter(rawValue, targetValue, failThreshold);
    }

    private BigDecimal normalizeLog(BigDecimal rawValue, BigDecimal minValue, BigDecimal targetValue, BigDecimal failThreshold) {
        BigDecimal lowerBound = minValue == null ? (failThreshold == null ? ZERO : failThreshold) : minValue;
        requireRange(lowerBound, targetValue, "Metric min/fail and target thresholds must be present and ordered for log normalization");
        if (rawValue.compareTo(targetValue) >= 0) {
            return ONE;
        }
        if (rawValue.compareTo(lowerBound) <= 0) {
            return ZERO;
        }
        double numerator = Math.log1p(rawValue.subtract(lowerBound).doubleValue());
        double denominator = Math.log1p(targetValue.subtract(lowerBound).doubleValue());
        return clamp(BigDecimal.valueOf(numerator / denominator));
    }

    private BigDecimal normalizeLogInverse(BigDecimal rawValue, BigDecimal targetValue, BigDecimal failThreshold) {
        requireRange(targetValue, failThreshold, "Metric target and fail thresholds must be present and ordered for log_inverse normalization");
        if (rawValue.compareTo(targetValue) <= 0) {
            return ONE;
        }
        if (rawValue.compareTo(failThreshold) >= 0) {
            return ZERO;
        }
        double numerator = Math.log1p(failThreshold.subtract(rawValue).doubleValue());
        double denominator = Math.log1p(failThreshold.subtract(targetValue).doubleValue());
        return clamp(BigDecimal.valueOf(numerator / denominator));
    }

    private BigDecimal normalizeHigherIsBetter(BigDecimal rawValue, BigDecimal targetValue, BigDecimal failThreshold) {
        requireThresholds(targetValue, failThreshold);
        if (rawValue.compareTo(targetValue) >= 0) {
            return ONE;
        }
        if (rawValue.compareTo(failThreshold) <= 0) {
            return ZERO;
        }
        return clamp(rawValue.subtract(failThreshold)
                .divide(targetValue.subtract(failThreshold), MATH_CONTEXT));
    }

    private BigDecimal normalizeLowerIsBetter(BigDecimal rawValue, BigDecimal targetValue, BigDecimal failThreshold) {
        requireThresholds(targetValue, failThreshold);
        if (rawValue.compareTo(targetValue) <= 0) {
            return ONE;
        }
        if (rawValue.compareTo(failThreshold) >= 0) {
            return ZERO;
        }
        return clamp(failThreshold.subtract(rawValue)
                .divide(failThreshold.subtract(targetValue), MATH_CONTEXT));
    }

    private BigDecimal normalizeTargetRange(BigDecimal rawValue, BigDecimal minValue, BigDecimal targetValue, BigDecimal failThreshold) {
        requireThresholds(targetValue, failThreshold);
        BigDecimal lowerBound = minValue == null ? targetValue : minValue;
        if (rawValue.compareTo(lowerBound) >= 0 && rawValue.compareTo(targetValue) <= 0) {
            return ONE;
        }
        BigDecimal distance = rawValue.compareTo(lowerBound) < 0
                ? lowerBound.subtract(rawValue)
                : rawValue.subtract(targetValue);
        BigDecimal allowedDistance = failThreshold.subtract(targetValue).abs();
        if (allowedDistance.compareTo(ZERO) == 0) {
            return ZERO;
        }
        return clamp(ONE.subtract(distance.divide(allowedDistance, MATH_CONTEXT)));
    }

    private String normalizeStrategy(String normalization) {
        if (normalization == null || normalization.isBlank()) {
            return null;
        }
        return normalization.trim()
                .toLowerCase(Locale.ROOT)
                .replace('-', '_');
    }

    private void requireThresholds(BigDecimal targetValue, BigDecimal failThreshold) {
        if (targetValue == null || failThreshold == null || targetValue.compareTo(failThreshold) == 0) {
            throw new IllegalArgumentException("Metric target and fail thresholds must be present and different");
        }
    }

    private void requireRange(BigDecimal lowerBound, BigDecimal upperBound, String message) {
        if (lowerBound == null || upperBound == null || upperBound.compareTo(lowerBound) <= 0) {
            throw new IllegalArgumentException(message);
        }
    }

    private BigDecimal clamp(BigDecimal value) {
        if (value.compareTo(ZERO) < 0) {
            return ZERO;
        }
        if (value.compareTo(ONE) > 0) {
            return ONE;
        }
        return value.setScale(4, RoundingMode.HALF_UP);
    }
}
