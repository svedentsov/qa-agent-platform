package com.svedentsov.qa.agentops.application.service;

import com.svedentsov.qa.agentops.api.dto.response.EvaluationModelConfigurationResponse;
import com.svedentsov.qa.agentops.domain.scoring.model.MissingDataPolicy;
import com.svedentsov.qa.agentops.domain.scoring.model.ScoringSettings;
import io.r2dbc.postgresql.codec.Json;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.Map;

@Service
@RequiredArgsConstructor
public class ScoringSettingsResolver {

    private final AgentOpsJsonService jsonService;

    public ScoringSettings resolve(Json normalizationConfig) {
        ScoringSettings defaults = ScoringSettings.defaults();
        if (normalizationConfig == null) {
            return defaults;
        }
        try {
            Map<String, Object> payload = jsonService.toMap(normalizationConfig);
            return ScoringSettings.builder()
                    .normalizationEnabled(booleanOrFallback(payload.get("normalizationEnabled"), defaults.normalizationEnabled()))
                    .weightingEnabled(booleanOrFallback(payload.get("weightingEnabled"), defaults.weightingEnabled()))
                    .missingDataPolicy(resolveMissingDataPolicy(payload.get("missingDataPolicy"), defaults.missingDataPolicy()))
                    .roundingScale(integerOrFallback(payload.get("roundingScale"), defaults.roundingScale()))
                    .partialImpactFactor(decimalOrFallback(payload.get("partialImpactFactor"), defaults.partialImpactFactor()))
                    .build();
        } catch (RuntimeException ignored) {
            return defaults;
        }
    }

    public Map<String, Object> toMap(ScoringSettings settings) {
        ScoringSettings resolved = settings == null ? ScoringSettings.defaults() : settings;
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("normalizationEnabled", resolved.normalizationEnabled());
        payload.put("weightingEnabled", resolved.weightingEnabled());
        payload.put("missingDataPolicy", resolved.safeMissingDataPolicy().code());
        payload.put("roundingScale", resolved.safeRoundingScale());
        payload.put("partialImpactFactor", resolved.safePartialImpactFactor());
        return payload;
    }

    public EvaluationModelConfigurationResponse.ScoringSettingsDto toDto(ScoringSettings settings) {
        ScoringSettings resolved = settings == null ? ScoringSettings.defaults() : settings;
        return EvaluationModelConfigurationResponse.ScoringSettingsDto.builder()
                .normalizationEnabled(resolved.normalizationEnabled())
                .weightingEnabled(resolved.weightingEnabled())
                .missingDataPolicy(resolved.safeMissingDataPolicy().code())
                .roundingScale(resolved.safeRoundingScale())
                .partialImpactFactor(resolved.safePartialImpactFactor())
                .build();
    }

    public Json toJson(ScoringSettings settings) {
        return jsonService.toJson(toMap(settings));
    }

    private MissingDataPolicy resolveMissingDataPolicy(Object value, MissingDataPolicy fallback) {
        if (value == null) {
            return fallback;
        }
        try {
            return MissingDataPolicy.fromCode(String.valueOf(value));
        } catch (IllegalArgumentException ignored) {
            return fallback;
        }
    }

    private boolean booleanOrFallback(Object value, boolean fallback) {
        if (value instanceof Boolean bool) {
            return bool;
        }
        if (value instanceof String text && !text.isBlank()) {
            return Boolean.parseBoolean(text.trim());
        }
        return fallback;
    }

    private int integerOrFallback(Object value, int fallback) {
        if (value instanceof Number number) {
            return number.intValue();
        }
        if (value instanceof String text && !text.isBlank()) {
            try {
                return Integer.parseInt(text.trim());
            } catch (NumberFormatException ignored) {
                return fallback;
            }
        }
        return fallback;
    }

    private BigDecimal decimalOrFallback(Object value, BigDecimal fallback) {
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
