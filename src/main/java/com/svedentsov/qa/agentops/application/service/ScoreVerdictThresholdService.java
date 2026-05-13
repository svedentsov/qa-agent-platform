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
    private final ScoreVerdictThresholds defaultThresholds;

    public ScoreVerdictThresholdService(
            AgentOpsJsonService jsonService,
            @Value("${agentops.scoring.default-pass-threshold}") BigDecimal passThreshold,
            @Value("${agentops.scoring.default-warn-threshold}") BigDecimal warnThreshold,
            @Value("${agentops.scoring.default-fail-threshold}") BigDecimal failThreshold
    ) {
        this.jsonService = jsonService;
        this.defaultThresholds = new ScoreVerdictThresholds(passThreshold, warnThreshold, failThreshold);
    }

    public ScoreVerdictThresholds defaults() {
        return defaultThresholds;
    }

    public ScoreVerdictThresholds resolve(Json verdictThresholds) {
        if (verdictThresholds == null) {
            return defaultThresholds;
        }
        try {
            Map<String, Object> payload = jsonService.toMap(verdictThresholds);
            BigDecimal pass = numberOrDefault(payload.get("pass"), defaultThresholds.passThreshold());
            BigDecimal warn = numberOrDefault(payload.get("warn"), defaultThresholds.warnThreshold());
            BigDecimal fail = numberOrDefault(payload.get("fail"), defaultThresholds.failThreshold());
            return new ScoreVerdictThresholds(
                    pass,
                    warn,
                    fail,
                    numberOrDefault(payload.get("target"), pass),
                    numberOrDefault(payload.get("excellent"), pass)
            );
        } catch (RuntimeException ignored) {
            return defaultThresholds;
        }
    }

    private BigDecimal numberOrDefault(Object value, BigDecimal defaultValue) {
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
                return defaultValue;
            }
        }
        return defaultValue;
    }
}
