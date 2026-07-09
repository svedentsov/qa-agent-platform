package com.svedentsov.qa.orchestration.runtime.execution;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeState;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeObservation;

import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecision;

import com.svedentsov.qa.orchestration.runtime.capability.AgentCapability;
import com.svedentsov.qa.orchestration.runtime.capability.AgentCapabilityCatalog;

import java.util.List;
import java.util.Optional;

/**
 * Проверяет основанный на {@code Map} контракт возможности перед исполнением решения агентской среды.
 *
 * <p>Валидатор является последней защитой перед вызовом исполнителя: если
 * возможность объявила обязательные поля в {@code metadata.contract.requiredFields},
 * но состояние агентской среды или аргументы решения их не содержат, побочный эффект не
 * выполняется. Вместо исключения возвращается контролируемое наблюдение на
 * русском языке, пригодное для UI, трассы и следующего шага планировщика.</p>
 */
final class AgentRuntimeCapabilityContractValidator {

    /**
     * Проверяет входные данные возможности и возвращает отказ только при
     * доказанном нарушении контракта; отсутствие описанного контракта не
     * блокирует выполнение.
     */
    Optional<AgentRuntimeObservation> validate(AgentRuntimeDecision decision, AgentRuntimeState state) {
        if (decision == null || decision.target() == null || state == null || state.catalog() == null) {
            return Optional.empty();
        }
        Optional<AgentCapability> capability = capability(state.catalog(), decision.target());
        if (capability.isEmpty()) {
            return Optional.empty();
        }
        AgentCapabilityContractRequirements requirements = AgentCapabilityContractRequirements.from(capability.get());
        if (requirements.isEmpty()) {
            return Optional.empty();
        }
        AgentRuntimeCapabilityContractInputs inputs = AgentRuntimeCapabilityContractInputs.from(decision, state);
        List<String> missingFields = requirements.missingFields(inputs);
        if (missingFields.isEmpty()) {
            return Optional.empty();
        }
        return Optional.of(new AgentRuntimeObservation(
                decision.type().name(),
                AgentRuntimeObservation.Status.FAILURE,
                "Для возможности " + capability.get().name()
                        + " нужно указать обязательные поля: "
                        + String.join(", ", missingFields)
                        + ".",
                AgentCapabilityContractValidationDetails.from(
                        decision,
                        capability.get(),
                        requirements.requiredFields(),
                        missingFields
                ).toMap()
        ));
    }

    private Optional<AgentCapability> capability(AgentCapabilityCatalog catalog, String target) {
        if (target == null || target.isBlank()) {
            return Optional.empty();
        }
        String normalized = target.trim();
        return catalog.allCapabilities().stream()
                .filter(capability -> capability.name().equalsIgnoreCase(normalized))
                .findFirst();
    }

}
