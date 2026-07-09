package com.svedentsov.qa.orchestration.runtime.execution;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeRedactor;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeImmutableMaps;

import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecision;

import com.svedentsov.qa.orchestration.runtime.capability.AgentCapability;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Типизированное представление деталей для отказа проверки контракта возможности.
 *
 * <p>Внешний контракт трассы и UI остается основанным на {@code Map}, поэтому record заканчивается
 * явным {@link #toMap()}-адаптером. Внутри валидатора это убирает ручную
 * сборку ключей и фиксирует набор полей в одном месте.</p>
 */
public record AgentCapabilityContractValidationDetails(
        String decisionType,
        String target,
        String capabilityType,
        List<String> requiredFields,
        List<String> missingRequiredFields
) {

    public AgentCapabilityContractValidationDetails {
        decisionType = textOrEmpty(decisionType);
        target = textOrEmpty(target);
        capabilityType = textOrEmpty(capabilityType);
        requiredFields = safeTextList(requiredFields);
        missingRequiredFields = safeTextList(missingRequiredFields);
    }

    public static AgentCapabilityContractValidationDetails from(
            AgentRuntimeDecision decision,
            AgentCapability capability,
            List<String> requiredFields,
            List<String> missingRequiredFields
    ) {
        return new AgentCapabilityContractValidationDetails(
                decision == null || decision.type() == null ? "" : decision.type().name(),
                capability == null ? "" : capability.name(),
                capability == null || capability.type() == null ? "" : capability.type().name(),
                requiredFields,
                missingRequiredFields
        );
    }

    public Map<String, Object> toMap() {
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("controlledObservation", true);
        details.put("contractValidation", "missing_required_fields");
        details.put("decisionType", decisionType);
        details.put("target", target);
        details.put("capabilityType", capabilityType);
        details.put("requiredFields", requiredFields);
        details.put("missingRequiredFields", missingRequiredFields);
        details.put("rawPayloadIncluded", false);
        return AgentRuntimeImmutableMaps.copyNestedNullableValues(details);
    }

    private static String textOrEmpty(String value) {
        return AgentRuntimeRedactor.redactText(value);
    }

    private static List<String> safeTextList(List<String> values) {
        if (values == null || values.isEmpty()) {
            return List.of();
        }
        return values.stream()
                .map(AgentRuntimeRedactor::redactText)
                .toList();
    }
}
