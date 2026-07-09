package com.svedentsov.qa.orchestration.runtime.command;

import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.util.List;
import java.util.Optional;

/**
 * Описывает вложенный компонент Deterministic Command Router, используемый в контуре детерминированных команд agent runtime.
 */
@Service
public class DeterministicCommandRouter {

    private final DeterministicCommandCatalog catalog;
    private final List<DeterministicCommandExecutor> executors;

    public DeterministicCommandRouter(
            DeterministicCommandCatalog catalog,
            List<DeterministicCommandExecutor> executors
    ) {
        this.catalog = catalog == null ? new DeterministicCommandCatalog() : catalog;
        this.executors = List.copyOf(executors == null ? List.of() : executors);
    }

    public Mono<DeterministicCommandExecutionResult> route(DeterministicCommandExecutionRequest request) {
        DeterministicCommandValidationResult baseValidation = validateBaseRequest(request);
        if (!baseValidation.valid()) {
            return Mono.just(DeterministicCommandExecutionResult.validationFailed(baseValidation.message()));
        }
        DeterministicCommandExtraction command = request.command();
        Optional<DeterministicCommandDescriptor> descriptor = catalog.find(
                command.domain(),
                command.targetType(),
                operationName(command.intent())
        );
        if (descriptor.isEmpty()) {
            return Mono.just(DeterministicCommandExecutionResult.unsupported(
                    "Детерминированная команда не зарегистрирована в каталоге: "
                            + command.domain() + "/" + command.targetType() + "/" + command.intent() + "."
            ));
        }
        if (!request.confirmed() && (command.requiresConfirmation() || descriptor.get().requiresConfirmation())) {
            return Mono.just(DeterministicCommandExecutionResult.pendingConfirmation(command, descriptor.get()));
        }
        DeterministicCommandExecutor executor = findExecutor(command);
        if (executor == null) {
            return Mono.just(DeterministicCommandExecutionResult.unsupported(
                    "Для детерминированной команды не найден исполнитель: "
                            + command.domain() + "/" + command.targetType() + "/" + command.intent() + "."
            ));
        }
        DeterministicCommandValidationResult executorValidation = executor.validate(request);
        if (!executorValidation.valid()) {
            return Mono.just(DeterministicCommandExecutionResult.validationFailed(executorValidation.message()));
        }
        return executor.execute(request)
                .onErrorResume(error -> Mono.just(DeterministicCommandExecutionResult.failed(
                        "Не удалось выполнить детерминированную команду: " + error.getClass().getSimpleName()
                )));
    }

    private DeterministicCommandExecutor findExecutor(DeterministicCommandExtraction command) {
        for (DeterministicCommandExecutor executor : executors) {
            if (executor != null && executor.supports(command)) {
                return executor;
            }
        }
        return null;
    }

    private DeterministicCommandValidationResult validateBaseRequest(DeterministicCommandExecutionRequest request) {
        if (request == null || request.command() == null) {
            return DeterministicCommandValidationResult.invalid("Детерминированная команда не задана.");
        }
        DeterministicCommandExtraction command = request.command();
        if (!MultilingualCommandText.hasText(command.targetType())) {
            return DeterministicCommandValidationResult.invalid("Не задан тип цели детерминированной команды.");
        }
        if (command.intent() == DeterministicCommandIntent.UPDATE_FIELD && !command.hasFieldValue()) {
            return DeterministicCommandValidationResult.invalid("Для изменения поля нужно указать поле и новое значение.");
        }
        return DeterministicCommandValidationResult.ok();
    }

    private String operationName(DeterministicCommandIntent intent) {
        return intent == null ? "" : intent.name().toLowerCase();
    }
}
