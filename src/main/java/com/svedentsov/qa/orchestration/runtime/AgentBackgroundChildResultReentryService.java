package com.svedentsov.qa.orchestration.runtime;

import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecision;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.chat.domain.ChatMessageRepository;
import com.svedentsov.qa.chat.domain.ChatSessionRepository;
import com.svedentsov.qa.chat.domain.model.ChatMessage;
import com.svedentsov.qa.chat.domain.model.MessageRole;
import com.svedentsov.qa.orchestration.dto.InteractionMode;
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
 * Публикует результат фоновой дочерней агентской задачи обратно в родительский чат и хранилище траекторий.
 *
 * <p>Это граница повторного входа для фоновой делегации: дочерняя агентская среда уже завершилась,
 * а сервис только добавляет сообщение, событие трассы и артефакт траектории, сохраняя связь
 * родительского и дочернего запусков.</p>
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class AgentBackgroundChildResultReentryService {

    private final ChatSessionRepository chatSessionRepository;
    private final ChatMessageRepository chatMessageRepository;
    private final ObjectMapper objectMapper;
    @Nullable
    private final AgentRuntimeTrajectoryService trajectoryService;

    @Transactional
    public Mono<Void> publish(
            AgentRuntimeDecision decision,
            AgentRuntimeState state,
            UUID parentExecutionId,
            UUID childExecutionId,
            UUID asyncDelegationHandleId,
            String target,
            AgentRuntimeObservation observation
    ) {
        UUID sessionId = sessionId(state);
        if (sessionId == null || childExecutionId == null || observation == null) {
            return Mono.empty();
        }
        AgentBackgroundChildResultReentryPayload payload = AgentBackgroundChildResultReentryPayload.from(decision, observation);
        String content = AgentRuntimeRedactor.redactText(payload.content());
        if (!hasText(content)) {
            return Mono.empty();
        }
        UUID messageTaskId = parentExecutionId == null ? childExecutionId : parentExecutionId;
        return chatSessionRepository.findById(sessionId)
                .flatMap(session -> alreadyPublished(sessionId, messageTaskId, content)
                        .flatMap(alreadyPublished -> alreadyPublished
                                ? Mono.<Void>empty()
                                : chatMessageRepository.findTopBySessionIdOrderByCreatedAtDesc(sessionId)
                                .map(Optional::of)
                                .defaultIfEmpty(Optional.empty())
                                .flatMap(parent -> {
                            List<Map<String, Object>> trace = AgentBackgroundChildResultReentryTrace.from(
                                    decision,
                                    state,
                                    parentExecutionId,
                                    childExecutionId,
                                    asyncDelegationHandleId,
                                    target,
                                    observation,
                                    payload
                            ).toTrace();
                            ChatMessage message = ChatMessage.builder()
                                    .sessionId(sessionId)
                                    .parentId(parent.map(ChatMessage::getId).orElse(null))
                                    .taskId(messageTaskId)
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
                                                .then(recordTrajectory(sessionId, saved, AgentRuntimeRedactor.redactText(payload.subtask()), childExecutionId, content, trace));
                                    });
                                })))
                .doOnError(error -> log.warn(
                        "Не удалось добавить результат фоновой дочерней задачи в чат. ID сессии={}, ID дочернего выполнения={}, ошибка={}",
                        sessionId,
                        childExecutionId,
                        AgentRuntimeLogSanitizer.errorSummary(error)
                ))
                .onErrorResume(error -> Mono.empty())
                .then();
    }

    private Mono<Boolean> alreadyPublished(UUID sessionId, UUID taskId, String content) {
        if (sessionId == null || taskId == null || !hasText(content)) {
            return Mono.just(false);
        }
        return chatMessageRepository.findTopBySessionIdAndTaskIdAndRoleAndContentOrderByCreatedAtDesc(sessionId, taskId, MessageRole.ASSISTANT, content)
                .hasElement();
    }

    private Mono<Void> recordTrajectory(
            UUID sessionId,
            ChatMessage saved,
            String subtask,
            UUID childExecutionId,
            String content,
            List<Map<String, Object>> trace
    ) {
        if (trajectoryService == null || saved == null || trace == null || trace.isEmpty()) {
            return Mono.empty();
        }
        UUID assistantMessageId = saved.getId() == null ? UUID.randomUUID() : saved.getId();
        return trajectoryService.recordTurnBestEffort(
                sessionId,
                null,
                assistantMessageId,
                childExecutionId,
                InteractionMode.AGENT,
                subtask,
                content,
                AgentRuntimeJsonTracePayload.redactedCopy(trace)
        );
    }

    private Json toJson(List<Map<String, Object>> trace) {
        try {
            return Json.of(AgentRuntimeJsonTracePayload.writeRedacted(trace, objectMapper));
        } catch (JsonProcessingException error) {
            throw new IllegalArgumentException("Не удалось сериализовать трассу возврата результата фоновой дочерней задачи в чат", error);
        }
    }

    private UUID sessionId(AgentRuntimeState state) {
        if (state == null) {
            return null;
        }
        if (state.request() != null && state.request().sessionId() != null) {
            return state.request().sessionId();
        }
        return state.context() == null ? null : state.context().sessionId();
    }

    private boolean hasText(String value) {
        return value != null && !value.isBlank();
    }
}
