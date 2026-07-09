package com.svedentsov.qa.orchestration.runtime.command;

/**
 * Перечисляет допустимые значения Deterministic Command Risk для контура детерминированных команд agent runtime.
 */
public enum DeterministicCommandRisk {
    LOW(false),
    MEDIUM(false),
    HIGH(true),
    DANGEROUS(true);

    private final boolean confirmationRequired;

    DeterministicCommandRisk(boolean confirmationRequired) {
        this.confirmationRequired = confirmationRequired;
    }

    public boolean confirmationRequired() {
        return confirmationRequired;
    }
}
