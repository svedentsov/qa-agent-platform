package com.svedentsov.qa.orchestration.runtime;

import com.svedentsov.qa.orchestration.runtime.capability.AgentCapability;

import java.util.Arrays;
import java.util.Collection;
import java.util.List;
import java.util.Map;

/**
 * Типизированная граница для устаревших метаданных возможности {@code metadata.contract.requiredFields}.
 */
record AgentCapabilityContractMetadata(List<String> requiredFields) {

    static final String CONTRACT = "contract";
    static final String REQUIRED_FIELDS = "requiredFields";

    AgentCapabilityContractMetadata {
        requiredFields = List.copyOf(requiredFields == null ? List.of() : requiredFields);
    }

    static AgentCapabilityContractMetadata from(AgentCapability capability) {
        return capability == null
                ? empty()
                : fromMetadata(capability.metadata());
    }

    private static AgentCapabilityContractMetadata fromMetadata(Map<String, Object> metadata) {
        if (metadata == null || metadata.isEmpty()) {
            return empty();
        }
        Object contract = metadata.get(CONTRACT);
        if (!(contract instanceof Map<?, ?> contractMap)) {
            return empty();
        }
        Map<String, Object> normalizedContract = AgentRuntimeImmutableMaps.copyStringKeys(contractMap);
        return new AgentCapabilityContractMetadata(requiredFields(normalizedContract.get(REQUIRED_FIELDS)));
    }

    boolean isEmpty() {
        return requiredFields.isEmpty();
    }

    private static AgentCapabilityContractMetadata empty() {
        return new AgentCapabilityContractMetadata(List.of());
    }

    private static List<String> requiredFields(Object raw) {
        if (raw instanceof Collection<?> collection) {
            return collection.stream()
                    .map(AgentRuntimeDecisionArgumentsSnapshot::stringValueOrNull)
                    .filter(value -> value != null)
                    .map(String::trim)
                    .filter(value -> !value.isBlank())
                    .distinct()
                    .toList();
        }
        if (raw instanceof String text) {
            return Arrays.stream(text.split(","))
                    .map(String::trim)
                    .filter(value -> !value.isBlank())
                    .distinct()
                    .toList();
        }
        return List.of();
    }
}
