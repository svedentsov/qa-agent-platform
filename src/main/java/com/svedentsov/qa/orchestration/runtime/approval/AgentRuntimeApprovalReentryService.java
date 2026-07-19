package com.svedentsov.qa.orchestration.runtime.approval;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.agent.orchestration.model.PendingApproval;
import com.svedentsov.qa.chat.domain.ChatMessageRepository;
import com.svedentsov.qa.chat.domain.model.ChatMessage;
import com.svedentsov.qa.chat.domain.model.MessageRole;
import com.svedentsov.qa.orchestration.conversation.AcceptedUserTurn;
import com.svedentsov.qa.orchestration.conversation.AssistantPayload;
import com.svedentsov.qa.orchestration.conversation.ModelUsage;
import com.svedentsov.qa.orchestration.conversation.SaveTurnCommand;
import com.svedentsov.qa.orchestration.conversation.TurnWriter;
import com.svedentsov.qa.orchestration.dto.InteractionMode;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeApprovalContextPayload;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeCorrelationIds;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeLogSanitizer;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeObservation;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeRedactor;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeStatus;
import com.svedentsov.qa.orchestration.runtime.transcript.AgentRuntimeTranscriptService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * Возвращает результат возобновления подтверждения обратно в чат и, при наличии контекста, в траекторию агентской среды.
 *
 * <p>Сервис отделяет выполнение побочного эффекта от публикации результата: после подтверждения или отклонения он
 * достраивает сообщение ассистента, событие трассы и артефакт траектории, не меняя само решение и
 * не повторяя выполнение возможности.</p>
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class AgentRuntimeApprovalReentryService {

    private final ChatMessageRepository chatMessageRepository;
    private final TurnWriter turnWriter;
    private final ObjectMapper objectMapper;
    private final AgentRuntimeTranscriptService transcriptService;

    public Mono<Void> publishApprovedResult(PendingApproval approval, AgentRuntimeObservation execution) {
        return Mono.defer(() -> publish(approval, execution, false))
                .doOnError(error ->
                    log.warn(
                            "Не удалось добавить результат подтвержденного выполнения агентского режима в чат. ID подтверждения={}, ошибка={}",
                            approval == null ? null : approval.getId(),
                            AgentRuntimeLogSanitizer.errorSummary(error)
                    ));
    }

    public Mono<Void> publishRejected(PendingApproval approval) {
        return Mono.defer(() -> publish(approval, null, true))
                .doOnError(error ->
                    log.warn(
                            "Не удалось добавить отклонение подтверждения агентского режима в чат. ID подтверждения={}, ошибка={}",
                            approval == null ? null : approval.getId(),
                            AgentRuntimeLogSanitizer.errorSummary(error)
                    ));
    }

    private Mono<Void> publish(PendingApproval approval, AgentRuntimeObservation execution, boolean rejected) {
        if (approval == null) {
            return Mono.empty();
        }
        AgentRuntimeApprovalReentryContext reentryContext = AgentRuntimeApprovalReentryContext.from(approvalContext(approval), execution);
        if (reentryContext.runtimeCorrelation() == null) {
            return Mono.error(new IllegalArgumentException(
                    "Persisted approval has no authoritative resume.runtimeCorrelation"
            ));
        }
        if (reentryContext.runtimeCorrelation().toolCallId() == null) {
            return Mono.error(new IllegalArgumentException(
                    "Persisted approval runtimeCorrelation has no authoritative toolCallId"
            ));
        }
        AgentRuntimeCorrelationIds correlation = reentryContext.runtimeCorrelation().toCorrelationIds();
        AgentRuntimeStatus runtimeStatus = runtimeStatus(execution, rejected);
        String content = AgentRuntimeRedactor.redactText(content(approval, execution, reentryContext, rejected));
        List<Map<String, Object>> trace = trace(approval, execution, reentryContext, rejected, runtimeStatus);
        return chatMessageRepository.findById(correlation.turnId())
                .switchIfEmpty(Mono.error(new IllegalArgumentException(
                        "Approval runtimeCorrelation references a missing accepted USER turn"
                )))
                .flatMap(userTurn -> {
                    validateAcceptedUserTurn(userTurn, correlation);
                    AcceptedUserTurn accepted = new AcceptedUserTurn(
                            correlation.sessionId(),
                            correlation.turnId(),
                            correlation.branchId(),
                            correlation.turnId(),
                            userTurn.getContent(),
                            InteractionMode.AGENT
                    );
                    AssistantPayload assistant = new AssistantPayload(
                            content,
                            null,
                            ModelUsage.empty(),
                            trace
                    );
                    SaveTurnCommand command = SaveTurnCommand.runtime(
                            accepted,
                            correlation.taskId(),
                            assistant,
                            correlation,
                            reentryContext.evidenceIds(),
                            runtimeStatus,
                            transcriptService.enabled()
                    );
                    return turnWriter.save(command);
                })
                .then();
    }

    private String content(
            PendingApproval approval,
            AgentRuntimeObservation execution,
            AgentRuntimeApprovalReentryContext reentryContext,
            boolean rejected
    ) {
        boolean child = reentryContext.childContext();
        String action = approval == null ? "подтверждение агентского режима" : AgentRuntimeApprovalContextValues.firstNonBlankOrEmpty(approval.getActionToApprove(), "подтверждение агентского режима");
        if (rejected) {
            return (child ? "Дочернее подтверждение отклонено: " : "Подтверждение агентского режима отклонено: ")
                    + action
                    + ". Действие с побочным эффектом не выполнялось.";
        }
        String summary = execution == null ? "" : AgentRuntimeApprovalContextValues.firstNonBlankOrEmpty(execution.summary(), "Подтвержденное действие завершилось без сводки.");
        return (child ? "Результат дочернего подтверждения: " : "Результат подтвержденного выполнения агентского режима: ") + summary;
    }

    private List<Map<String, Object>> trace(
            PendingApproval approval,
            AgentRuntimeObservation execution,
            AgentRuntimeApprovalReentryContext reentryContext,
            boolean rejected,
            AgentRuntimeStatus runtimeStatus
    ) {
        return new AgentRuntimeApprovalReentryTraceEvent(approval, execution, reentryContext, rejected)
                .toTrace()
                .stream()
                .map(event -> withRuntimeStatus(event, runtimeStatus))
                .toList();
    }

    private Map<String, Object> withRuntimeStatus(
            Map<String, Object> event,
            AgentRuntimeStatus runtimeStatus
    ) {
        Map<String, Object> enriched = new LinkedHashMap<>(event == null ? Map.of() : event);
        Map<String, Object> details = new LinkedHashMap<>(
                AgentRuntimeApprovalContextValues.mapValue(enriched.get("details"))
        );
        details.put("runtimeStatus", runtimeStatus.name());
        if (runtimeStatus == AgentRuntimeStatus.FAILED) {
            details.put("status", AgentRuntimeObservation.Status.FAILURE.name());
        }
        enriched.put("details", details);
        return Map.copyOf(enriched);
    }

    private AgentRuntimeStatus runtimeStatus(AgentRuntimeObservation execution, boolean rejected) {
        if (rejected) {
            return AgentRuntimeStatus.CONTROLLED_STOP;
        }
        return execution != null && execution.status() == AgentRuntimeObservation.Status.SUCCESS
                ? AgentRuntimeStatus.COMPLETED
                : AgentRuntimeStatus.FAILED;
    }

    private void validateAcceptedUserTurn(
            ChatMessage userTurn,
            AgentRuntimeCorrelationIds correlation
    ) {
        if (userTurn.getRole() != MessageRole.USER
                || !Objects.equals(userTurn.getId(), correlation.turnId())
                || !Objects.equals(userTurn.getSessionId(), correlation.sessionId())
                || !Objects.equals(userTurn.getBranchId(), correlation.branchId())
                || !Objects.equals(userTurn.getTurnId(), correlation.turnId())) {
            throw new IllegalArgumentException(
                    "Approval runtimeCorrelation does not reference the exact accepted USER turn"
            );
        }
    }

    private Map<String, Object> approvalContext(PendingApproval approval) {
        try {
            return AgentRuntimeApprovalContextPayload.parse(approval, objectMapper).values();
        } catch (JsonProcessingException error) {
            log.warn(
                    "Не удалось разобрать контекст подтверждения агентского режима для возврата в чат. ID подтверждения={}, ошибка={}",
                    approval == null ? null : approval.getId(),
                    AgentRuntimeLogSanitizer.errorSummary(error)
            );
            return Map.of();
        }
    }

}
