package com.svedentsov.qa.orchestration.runtime.command;

/**
 * Хранит компактный набор данных Deterministic Command Validation Result, передаваемый внутри контура детерминированных команд agent runtime.
 */
public record DeterministicCommandValidationResult(
        boolean valid,
        String message
) {
    public DeterministicCommandValidationResult {
        message = MultilingualCommandText.clean(message);
    }

    public static DeterministicCommandValidationResult ok() {
        return new DeterministicCommandValidationResult(true, "");
    }

    public static DeterministicCommandValidationResult invalid(String message) {
        return new DeterministicCommandValidationResult(false, message);
    }
}
