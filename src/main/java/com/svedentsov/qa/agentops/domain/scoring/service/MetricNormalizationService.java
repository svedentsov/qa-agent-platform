package com.svedentsov.qa.agentops.domain.scoring.service;

import com.svedentsov.qa.agentops.domain.scoring.model.MetricDirection;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;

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
        return switch (direction) {
            case HIGHER_IS_BETTER -> normalizeHigherIsBetter(rawValue, targetValue, failThreshold);
            case LOWER_IS_BETTER -> normalizeLowerIsBetter(rawValue, targetValue, failThreshold);
            case BOOLEAN_PASS -> rawValue.compareTo(ZERO) > 0 ? ONE : ZERO;
            case TARGET_RANGE -> normalizeTargetRange(rawValue, minValue, targetValue, failThreshold);
        };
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

    private void requireThresholds(BigDecimal targetValue, BigDecimal failThreshold) {
        if (targetValue == null || failThreshold == null || targetValue.compareTo(failThreshold) == 0) {
            throw new IllegalArgumentException("Metric target and fail thresholds must be present and different");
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
