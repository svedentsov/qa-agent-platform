package com.svedentsov.qa.orchestration.runtime.approval;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.agent.orchestration.model.PendingApproval;
import com.svedentsov.qa.chat.domain.ChatMessageRepository;
import com.svedentsov.qa.chat.domain.ChatSessionRepository;
import com.svedentsov.qa.chat.domain.model.ChatMessage;
import com.svedentsov.qa.chat.domain.model.MessageRole;
import com.svedentsov.qa.orchestration.dto.InteractionMode;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeApprovalContextPayload;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeJsonTracePayload;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeLogSanitizer;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeObservation;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeRedactor;
import com.svedentsov.qa.orchestration.runtime.trajectory.AgentRuntimeTrajectoryService;
import io.r2dbc.postgresql.codec.Json;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.lang.Nullable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import reactor.core.publisher.Mono;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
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

    private final ChatSessionRepository chatSessionRepository;
    private final ChatMessageRepository chatMessageRepository;
    private final ObjectMapper objectMapper;
    @Nullable
    private final AgentRuntimeTrajectoryService trajectoryService;

    @Transactional
    public Mono<Void> publishApprovedResult(PendingApproval approval, AgentRuntimeObservation execution) {
        return publish(approval, execution, false)
                .onErrorResume(error -> {
                    log.warn(
                            "Не удалось добавить результат подтвержденного выполнения агентского режима в чат. ID подтверждения={}, ошибка={}",
                            approval == null ? null : approval.getId(),
                            AgentRuntimeLogSanitizer.errorSummary(error)
                    );
                    return Mono.empty();
                });
    }

    @Transactional
    public Mono<Void> publishRejected(PendingApproval approval) {
        return publish(approval, null, true)
                .onErrorResume(error -> {
                    log.warn(
                            "Не удалось добавить отклонение подтверждения агентского режима в чат. ID подтверждения={}, ошибка={}",
                            approval == null ? null : approval.getId(),
                            AgentRuntimeLogSanitizer.errorSummary(error)
                    );
                    return Mono.empty();
                });
    }

    private Mono<Void> publish(PendingApproval approval, AgentRuntimeObservation execution, boolean rejected) {
        AgentRuntimeApprovalReentryContext reentryContext = AgentRuntimeApprovalReentryContext.from(approvalContext(approval), execution);
        UUID sessionId = reentryContext.sessionId();
        if (approval == null || sessionId == null) {
            return Mono.empty();
        }
        String content = AgentRuntimeRedactor.redactText(content(approval, execution, reentryContext, rejected));
        List<Map<String, Object>> trace = trace(approval, execution, reentryContext, rejected);
        return chatSessionRepository.findById(sessionId)
                .flatMap(session -> chatMessageRepository.findTopBySessionIdOrderByCreatedAtDesc(sessionId)
                        .map(Optional::of)
                        .defaultIfEmpty(Optional.empty())
                        .flatMap(parent -> {
                            ChatMessage message = ChatMessage.builder()
                                    .sessionId(sessionId)
                                    .parentId(parent.map(ChatMessage::getId).orElse(null))
                                    .taskId(executionId(reentryContext))
                                    .role(MessageRole.ASSISTANT)
                                    .content(content)
                                    .interactionMode(InteractionMode.AGENT)
                                    .workflowTrace(toJson(trace))
                                    .createdAt(OffsetDateTime.now())
                                    .build();
                            return chatMessageRepository.save(message)
                                    .flatMap(saved -> {
                                        session.setUpdatedAt(OffsetDateTime.now());
                                        return chatSessionRepository.save(session)
                                                .then(recordRuntimeTrajectory(sessionId, saved, approval, content, trace, reentryContext));
                                    });
                        }))
                .then();
    }

    private Mono<Void> recordRuntimeTrajectory(
            UUID sessionId,
            ChatMessage saved,
            PendingApproval approval,
            String content,
            List<Map<String, Object>> trace,
            AgentRuntimeApprovalReentryContext reentryContext
    ) {
        if (trajectoryService == null || saved == null || trace == null || trace.isEmpty()) {
            return Mono.empty();
        }
        return trajectoryService.recordTurnBestEffort(
                sessionId,
                null,
                saved.getId() == null ? UUID.randomUUID() : saved.getId(),
                executionId(reentryContext),
                InteractionMode.AGENT,
                AgentRuntimeRedactor.redactText(approval == null ? "" : AgentRuntimeApprovalContextValues.firstNonBlankOrEmpty(approval.getActionToApprove(), reentryContext.resumeValue("query"))),
                content,
                AgentRuntimeJsonTracePayload.redactedCopy(trace)
        );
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
            boolean rejected
    ) {
        return new AgentRuntimeApprovalReentryTraceEvent(approval, execution, reentryContext, rejected).toTrace();
    }

    private UUID executionId(AgentRuntimeApprovalReentryContext reentryContext) {
        return reentryContext.executionId();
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

    private Json toJson(List<Map<String, Object>> trace) {
        try {
            return Json.of(AgentRuntimeJsonTracePayload.writeRedacted(trace, objectMapper));
        } catch (JsonProcessingException error) {
            throw new IllegalArgumentException("Не удалось сериализовать трассу возврата результата подтверждения в чат", error);
        }
    }

}
