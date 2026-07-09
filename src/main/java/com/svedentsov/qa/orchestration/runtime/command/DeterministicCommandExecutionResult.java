package com.svedentsov.qa.orchestration.runtime.command;

import java.util.Map;
import java.util.Objects;

/**
 * Хранит компактный набор данных Deterministic Command Execution Result, передаваемый внутри контура детерминированных команд agent runtime.
 */
public record DeterministicCommandExecutionResult(
        DeterministicCommandExecutionStatus status,
        String summary,
        Object oldValue,
        Object newValue,
        Map<String, Object> details
) {
    public DeterministicCommandExecutionResult {
        status = status == null ? DeterministicCommandExecutionStatus.FAILED : status;
        summary = MultilingualCommandText.clean(summary);
        details = details == null ? Map.of() : Map.copyOf(details);
    }

    public static DeterministicCommandExecutionResult executed(Object oldValue, Object newValue, Map<String, Object> details) {
        return new DeterministicCommandExecutionResult(
                DeterministicCommandExecutionStatus.EXECUTED,
                "Команда выполнена.",
                oldValue,
                newValue,
                details
        );
    }

    public static DeterministicCommandExecutionResult pendingConfirmation(
            DeterministicCommandExtraction command,
            DeterministicCommandDescriptor descriptor
    ) {
        Objects.requireNonNull(command, "command");
        Map<String, Object> details = Map.of(
                "domain", command.domain().name(),
                "intent", command.intent().name(),
                "targetType", command.targetType(),
                "field", command.field(),
                "risk", command.risk().name(),
                "descriptor", descriptor == null ? "" : descriptor.key()
        );
        return new DeterministicCommandExecutionResult(
                DeterministicCommandExecutionStatus.PENDING_CONFIRMATION,
                "Требуется подтверждение перед выполнением команды " + command.domain() + "/" + command.intent() + ".",
                null,
                null,
                details
        );
    }

    public static DeterministicCommandExecutionResult validationFailed(String message) {
        return new DeterministicCommandExecutionResult(
                DeterministicCommandExecutionStatus.VALIDATION_FAILED,
                message,
                null,
                null,
                Map.of()
        );
    }

    public static DeterministicCommandExecutionResult unsupported(String message) {
        return new DeterministicCommandExecutionResult(
                DeterministicCommandExecutionStatus.UNSUPPORTED,
                message,
                null,
                null,
                Map.of()
        );
    }

    public static DeterministicCommandExecutionResult failed(String message) {
        return new DeterministicCommandExecutionResult(
                DeterministicCommandExecutionStatus.FAILED,
                message,
                null,
                null,
                Map.of()
        );
    }
}
