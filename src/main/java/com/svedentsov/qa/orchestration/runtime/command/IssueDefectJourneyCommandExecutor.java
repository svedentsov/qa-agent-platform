package com.svedentsov.qa.orchestration.runtime.command;

import com.svedentsov.qa.issues.application.service.IssueChatDefectJourneyService;
import com.svedentsov.qa.issues.application.service.IssueChatDefectJourneyService.ConfirmRequest;
import com.svedentsov.qa.issues.application.service.IssueChatDefectJourneyService.ConfirmationOutcome;
import com.svedentsov.qa.issues.application.service.IssueChatDefectJourneyService.ConfirmationReceipt;
import com.svedentsov.qa.issues.application.service.IssueChatDefectJourneyService.JourneyError;
import com.svedentsov.qa.issues.application.service.IssueChatDefectJourneyService.JourneyException;
import com.svedentsov.qa.issues.application.service.IssueChatDefectJourneyService.PrepareRequest;
import com.svedentsov.qa.issues.application.service.IssueChatDefectJourneyService.PreviewReceipt;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeCorrelationIds;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeState;
import com.svedentsov.qa.shared.security.RequestIdentity;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;
import reactor.util.context.ContextView;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * Executes the chat-native defect preview and consumes it on an explicit, actor-bound
 * confirmation in the same conversation branch.
 */
@Component
public final class IssueDefectJourneyCommandExecutor implements DeterministicCommandExecutor {

    private static final String TARGET_TYPE = "issueDefectJourney";

    private final IssueChatDefectJourneyService journeyService;

    public IssueDefectJourneyCommandExecutor(IssueChatDefectJourneyService journeyService) {
        this.journeyService = Objects.requireNonNull(journeyService, "journeyService");
    }

    @Override
    public boolean supports(DeterministicCommandExtraction command) {
        return command != null
                && command.domain() == DeterministicCommandDomain.ISSUES
                && TARGET_TYPE.equals(command.targetType())
                && (command.intent() == DeterministicCommandIntent.CREATE
                || command.intent() == DeterministicCommandIntent.APPROVE);
    }

    @Override
    public DeterministicCommandValidationResult validate(
            DeterministicCommandExecutionRequest request
    ) {
        if (request == null || request.command() == null) {
            return DeterministicCommandValidationResult.invalid(
                    "Команда сценария подтверждённого дефекта не задана."
            );
        }
        if (request.command().intent() == DeterministicCommandIntent.APPROVE) {
            return DeterministicCommandValidationResult.ok();
        }
        String requirementCode = metadataText(request.command(), "requirementCode");
        Integer maximumAllowed = integer(metadataText(request.command(), "maximumAllowed"));
        Integer actuallyAccepted = integer(metadataText(request.command(), "actuallyAccepted"));
        if (!hasText(requirementCode)
                || maximumAllowed == null
                || actuallyAccepted == null
                || maximumAllowed < 0
                || actuallyAccepted <= maximumAllowed) {
            return DeterministicCommandValidationResult.invalid(
                    "Для предпросмотра нужны код требования и воспроизводимое превышение допустимого значения."
            );
        }
        return DeterministicCommandValidationResult.ok();
    }

    @Override
    public Mono<DeterministicCommandExecutionResult> execute(
            DeterministicCommandExecutionRequest request
    ) {
        return Mono.deferContextual(context -> {
                    UUID actorId = actorId(context);
                    Coordinates coordinates = coordinates(request);
                    if (request.command().intent() == DeterministicCommandIntent.CREATE) {
                        return prepare(request.command(), coordinates, actorId);
                    }
                    return confirm(coordinates, actorId);
                })
                .onErrorResume(
                        JourneyException.class,
                        error -> Mono.just(journeyValidationFailure(error))
                );
    }

    private Mono<DeterministicCommandExecutionResult> prepare(
            DeterministicCommandExtraction command,
            Coordinates coordinates,
            UUID actorId
    ) {
        PrepareRequest request = new PrepareRequest(
                coordinates.sessionId(),
                coordinates.branchId(),
                coordinates.turnId(),
                actorId,
                metadataText(command, "projectId"),
                metadataText(command, "requirementCode"),
                integer(metadataText(command, "maximumAllowed")),
                integer(metadataText(command, "actuallyAccepted"))
        );
        return journeyService.prepare(request).map(this::previewResult);
    }

    private Mono<DeterministicCommandExecutionResult> confirm(
            Coordinates coordinates,
            UUID actorId
    ) {
        return journeyService.confirm(new ConfirmRequest(
                        coordinates.sessionId(),
                        coordinates.branchId(),
                        coordinates.turnId(),
                        actorId
                ))
                .map(receipt -> switch (receipt.outcome()) {
                    case CREATED, COMPLETED_REPLAY -> confirmationResult(receipt);
                    case NOT_FOUND -> DeterministicCommandExecutionResult.validationFailed(
                            "В этой ветке чата нет ожидающего подтверждения предпросмотра дефекта."
                    );
                    case EXPIRED -> DeterministicCommandExecutionResult.validationFailed(
                            "Предпросмотр дефекта истёк. Сформируйте его заново перед подтверждением."
                    );
                    case SCOPE_DENIED -> DeterministicCommandExecutionResult.validationFailed(
                            "Проект предпросмотра больше не доступен в текущей области пользователя."
                    );
                });
    }

    private DeterministicCommandExecutionResult previewResult(PreviewReceipt receipt) {
        StringBuilder summary = new StringBuilder()
                .append("Подготовлен предпросмотр дефекта для требования ")
                .append(receipt.requirementCode())
                .append(". Задача Issues ещё не создана.\n\n")
                .append("Шаги воспроизведения:\n");
        for (int index = 0; index < receipt.steps().size(); index++) {
            summary.append(index + 1)
                    .append(". ")
                    .append(receipt.steps().get(index))
                    .append('\n');
        }
        summary.append("\nОжидаемый результат: ")
                .append(receipt.expectedResult())
                .append("\n\nФактический результат: ")
                .append(receipt.actualResult())
                .append("\n\nПодтвердите создание дефекта отдельным сообщением. operationId: ")
                .append(receipt.previewId());

        Map<String, Object> details = new LinkedHashMap<>();
        details.put("domain", DeterministicCommandDomain.ISSUES.name());
        details.put("intent", DeterministicCommandIntent.CREATE.name());
        details.put("journey", "CHAT_CONFIRMED_DEFECT");
        details.put("previewId", receipt.previewId().toString());
        details.put("operationId", receipt.previewId().toString());
        details.put("previewHash", receipt.previewHash());
        details.put("projectId", receipt.projectId().toString());
        details.put("requirementCode", receipt.requirementCode());
        details.put("maximumAllowed", receipt.maximumAllowed());
        details.put("actuallyAccepted", receipt.actuallyAccepted());
        details.put("state", receipt.status());
        details.put("expiresAt", receipt.expiresAt().toString());
        details.put("createdNew", receipt.createdNew());
        details.put("issueCreated", false);
        details.put("readOnly", true);
        return new DeterministicCommandExecutionResult(
                DeterministicCommandExecutionStatus.EXECUTED,
                summary.toString(),
                null,
                receipt.previewId().toString(),
                details
        );
    }

    private DeterministicCommandExecutionResult confirmationResult(
            ConfirmationReceipt receipt
    ) {
        String issueUrl = "/issues/" + receipt.issueId();
        String replayText = receipt.outcome() == ConfirmationOutcome.COMPLETED_REPLAY
                ? " Подтверждение уже было применено; дубликат не создавался."
                : "";
        String summary = "Дефект [" + receipt.title() + "](" + issueUrl
                + ") зафиксирован в Issues. receiptId: " + receipt.receiptId()
                + "." + replayText;

        Map<String, Object> details = new LinkedHashMap<>();
        details.put("domain", DeterministicCommandDomain.ISSUES.name());
        details.put("intent", DeterministicCommandIntent.APPROVE.name());
        details.put("journey", "CHAT_CONFIRMED_DEFECT");
        details.put("outcome", receipt.outcome().name());
        details.put("previewId", receipt.previewId().toString());
        details.put("previewHash", receipt.previewHash());
        details.put("projectId", receipt.projectId().toString());
        details.put("issueId", receipt.issueId().toString());
        details.put("url", issueUrl);
        details.put("receiptId", receipt.receiptId().toString());
        details.put("receiptDigest", receipt.receiptDigest());
        details.put("requirementCode", receipt.requirementCode());
        details.put("approvedAt", receipt.approvedAt().toString());
        details.put("created", receipt.createdNew());
        details.put("idempotentReplay", !receipt.createdNew());
        details.put("atomic", true);
        return new DeterministicCommandExecutionResult(
                DeterministicCommandExecutionStatus.EXECUTED,
                summary,
                receipt.previewId().toString(),
                receipt.issueId().toString(),
                details
        );
    }

    private DeterministicCommandExecutionResult journeyValidationFailure(
            JourneyException error
    ) {
        if (error.error() == JourneyError.PROJECT_NOT_FOUND) {
            return DeterministicCommandExecutionResult.validationFailed(
                    "Не найден единственный активный проект пользователя, связанный с указанным требованием."
            );
        }
        if (error.error() == JourneyError.PROJECT_AMBIGUOUS) {
            return DeterministicCommandExecutionResult.validationFailed(
                    "Требование связано с несколькими проектами. Укажите UUID целевого проекта явно."
            );
        }
        if (error.error() == JourneyError.INVALID_REQUEST) {
            return DeterministicCommandExecutionResult.validationFailed(
                    "Не удалось сформировать безопасный предпросмотр: проверьте требование и граничные значения."
            );
        }
        return DeterministicCommandExecutionResult.failed(
                "Не удалось сохранить состояние подтверждённого дефекта."
        );
    }

    private Coordinates coordinates(DeterministicCommandExecutionRequest request) {
        AgentRuntimeState state = request == null ? null : request.runtimeState();
        AgentRuntimeCorrelationIds correlation = state == null
                ? null
                : AgentRuntimeCorrelationIds.from(state.context());
        if (correlation != null) {
            return new Coordinates(
                    correlation.sessionId(),
                    correlation.branchId(),
                    correlation.turnId()
            );
        }
        if (state == null
                || state.request() == null
                || state.request().sessionId() == null
                || state.request().clientTurnId() == null) {
            throw new JourneyException(
                    JourneyError.INVALID_REQUEST,
                    "Accepted chat coordinates are unavailable"
            );
        }
        UUID sessionId = state.request().sessionId();
        return new Coordinates(
                sessionId,
                AgentRuntimeCorrelationIds.defaultBranchIdForSession(sessionId),
                state.request().clientTurnId()
        );
    }

    private UUID actorId(ContextView context) {
        if (!context.hasKey(RequestIdentity.CONTEXT_KEY)) {
            throw new JourneyException(
                    JourneyError.INVALID_REQUEST,
                    "Trusted request identity is required"
            );
        }
        RequestIdentity identity = context.get(RequestIdentity.CONTEXT_KEY);
        if (identity == null || !identity.trustedForWorkflow()) {
            throw new JourneyException(
                    JourneyError.INVALID_REQUEST,
                    "Authenticated request identity is required"
            );
        }
        try {
            return UUID.fromString(identity.userId());
        } catch (RuntimeException error) {
            throw new JourneyException(
                    JourneyError.INVALID_REQUEST,
                    "Trusted actor id must be a UUID",
                    error
            );
        }
    }

    private String metadataText(DeterministicCommandExtraction command, String key) {
        if (command == null || command.metadata() == null) {
            return "";
        }
        Object value = command.metadata().get(key);
        return value == null ? "" : MultilingualCommandText.clean(String.valueOf(value));
    }

    private Integer integer(String value) {
        if (!hasText(value)) {
            return null;
        }
        try {
            return Integer.valueOf(value.trim());
        } catch (NumberFormatException ignored) {
            return null;
        }
    }

    private boolean hasText(String value) {
        return value != null && !value.isBlank();
    }

    private record Coordinates(UUID sessionId, UUID branchId, UUID turnId) {
    }
}
