package com.svedentsov.qa.orchestration.runtime.command;

import java.util.Objects;

/**
 * Хранит компактный набор данных Deterministic Command Descriptor, передаваемый внутри контура детерминированных команд agent runtime.
 */
public record DeterministicCommandDescriptor(
        DeterministicCommandDomain domain,
        DeterministicCommandIntent intent,
        String targetType,
        String operation,
        DeterministicCommandRisk risk,
        String executorBean
) {
    public DeterministicCommandDescriptor {
        Objects.requireNonNull(domain, "domain");
        Objects.requireNonNull(intent, "intent");
        targetType = MultilingualCommandText.clean(targetType);
        operation = MultilingualCommandText.clean(operation);
        risk = risk == null ? DeterministicCommandRisk.MEDIUM : risk;
        executorBean = MultilingualCommandText.clean(executorBean);
        if (!MultilingualCommandText.hasText(targetType)) {
            throw new IllegalArgumentException("targetType is required");
        }
        if (!MultilingualCommandText.hasText(operation)) {
            throw new IllegalArgumentException("operation is required");
        }
    }

    public String key() {
        return domain.name() + "." + targetType + "." + operation;
    }

    public boolean requiresConfirmation() {
        return risk.confirmationRequired();
    }
}
