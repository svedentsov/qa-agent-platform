package com.svedentsov.qa.orchestration.runtime.execution;

import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecisionArgumentsSnapshot;

import com.svedentsov.qa.orchestration.runtime.capability.AgentCapability;
import com.svedentsov.qa.orchestration.runtime.capability.AgentCapabilityInputSchema;

import java.util.Collection;
import java.util.List;
import java.util.Map;

/**
 * Нормализованные требования контракта метаданных возможности.
 *
 * <p>Сейчас агентская среда поддерживает устаревшие JSON-форматы
 * {@code metadata.contract.requiredFields}: список значений или строку через
 * запятую. Этот record изолирует сырой разбор {@code Map} от валидатора, сохраняя
 * прежнюю семантику: пустые поля отбрасываются, порядок первых вхождений
 * сохраняется, дубликаты удаляются.</p>
 */
public record AgentCapabilityContractRequirements(List<String> requiredFields) {

    public AgentCapabilityContractRequirements {
        requiredFields = List.copyOf(requiredFields == null ? List.of() : requiredFields);
    }

    public static AgentCapabilityContractRequirements from(AgentCapability capability) {
        if (capability == null) {
            return new AgentCapabilityContractRequirements(List.of());
        }
        return new AgentCapabilityContractRequirements(
                AgentCapabilityInputSchema.from(capability).requiredFields()
        );
    }

    public boolean isEmpty() {
        return requiredFields.isEmpty();
    }

    public List<String> missingFields(AgentRuntimeCapabilityContractInputs inputs) {
        return requiredFields.stream()
                .filter(field -> inputs == null || !hasValue(inputs.value(field)))
                .toList();
    }

    private static boolean hasValue(Object value) {
        if (value == null) {
            return false;
        }
        if (value instanceof CharSequence text) {
            String normalized = AgentRuntimeDecisionArgumentsSnapshot.stringValueOrNull(text);
            return normalized != null && !normalized.isBlank();
        }
        if (value instanceof Collection<?> collection) {
            return !collection.isEmpty();
        }
        if (value instanceof Map<?, ?> map) {
            return !map.isEmpty();
        }
        return true;
    }
}
