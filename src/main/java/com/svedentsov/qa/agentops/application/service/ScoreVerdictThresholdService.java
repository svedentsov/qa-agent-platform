package com.svedentsov.qa.agentops.application.service;

import com.svedentsov.qa.agentops.domain.scoring.model.ScoreVerdictThresholds;
import io.r2dbc.postgresql.codec.Json;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.util.Map;

@Service
public class ScoreVerdictThresholdService {

    private final AgentOpsJsonService jsonService;
    private final ScoreVerdictThresholds fallbackThresholds;

    public ScoreVerdictThresholdService(
            AgentOpsJsonService jsonService,
            @Value("${agentops.scoring.default-pass-threshold:80}") BigDecimal passThreshold,
            @Value("${agentops.scoring.default-warn-threshold:60}") BigDecimal warnThreshold,
            @Value("${agentops.scoring.default-fail-threshold:40}") BigDecimal failThreshold
    ) {
        this.jsonService = jsonService;
        this.fallbackThresholds = new ScoreVerdictThresholds(passThreshold, warnThreshold, failThreshold);
    }

    public ScoreVerdictThresholds resolve(Json verdictThresholds) {
        if (verdictThresholds == null) {
            return fallbackThresholds;
        }
        try {
            Map<String, Object> payload = jsonService.toMap(verdictThresholds);
            return new ScoreVerdictThresholds(
                    numberOrFallback(payload.get("pass"), fallbackThresholds.passThreshold()),
                    numberOrFallback(payload.get("warn"), fallbackThresholds.warnThreshold()),
                    numberOrFallback(payload.get("fail"), fallbackThresholds.failThreshold())
            );
        } catch (RuntimeException ignored) {
            return fallbackThresholds;
        }
    }

    private BigDecimal numberOrFallback(Object value, BigDecimal fallback) {
        if (value instanceof BigDecimal decimal) {
            return decimal;
        }
        if (value instanceof Number number) {
            return BigDecimal.valueOf(number.doubleValue());
        }
        if (value instanceof String text && !text.isBlank()) {
            try {
                return new BigDecimal(text.trim());
            } catch (NumberFormatException ignored) {
                return fallback;
            }
        }
        return fallback;
    }
}
