package com.svedentsov.qa.orchestration.runtime.taskboard;

import com.svedentsov.qa.assistant.contract.AssistantInteractionMode;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.chat.domain.ChatMessageRepository;
import com.svedentsov.qa.chat.domain.ChatSessionRepository;
import com.svedentsov.qa.chat.domain.model.ChatMessage;
import com.svedentsov.qa.chat.domain.model.MessageRole;
import com.svedentsov.qa.orchestration.dto.InteractionMode;
import com.svedentsov.qa.orchestration.determinism.OrchestrationTimeSource;
import com.svedentsov.qa.orchestration.runtime.AgentContextReferenceResolver;
import com.svedentsov.qa.orchestration.runtime.AgentContextReferences;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeJsonTracePayload;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeLogSanitizer;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeRedactor;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeResult;
import com.svedentsov.qa.orchestration.runtime.trajectory.AgentRuntimeTrajectoryService;
import io.r2dbc.postgresql.codec.Json;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.lang.Nullable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import reactor.core.publisher.Mono;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Публикует поздний результат доски задач обратно в чат как агентское сообщение.
 *
 * <p>Сервис проверяет связь сессии и задачи, защищается от повторной публикации,
 * добавляет трассу повторного входа и при доступности сервиса траектории сохраняет связь
 * результата с исходным запуском агентской среды.</p>
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class AgentTaskResultReentryService {

    private final ChatSessionRepository chatSessionRepository;
    private final ChatMessageRepository chatMessageRepository;
    private final ObjectMapper objectMapper;
    private final AgentContextReferenceResolver contextReferenceResolver;
    @Nullable
    private final AgentRuntimeTrajectoryService trajectoryService;
    private final OrchestrationTimeSource timeSource;

    @Transactional
    public Mono<Void> publish(
            AgentTask task,
            String workerId,
            AgentRuntimeResult result,
            AgentTaskExecutionResultPayload resultPayload
    ) {
        UUID sessionId = explicitSessionId(task);
        if (sessionId == null || task == null || result == null || !result.completed()) {
            return Mono.empty();
        }
        return chatSessionRepository.findById(sessionId)
                .flatMap(session -> alreadyPublished(sessionId, task.getId())
                        .flatMap(alreadyPublished -> alreadyPublished
                                ? Mono.<Void>empty()
                                : chatMessageRepository.findTopBySessionIdOrderByCreatedAtDesc(sessionId)
                                .map(Optional::of)
                                .defaultIfEmpty(Optional.empty())
                                .flatMap(parent -> {
                            String safeAnswer = AgentRuntimeRedactor.redactText(result.finalAnswer());
                            List<Map<String, Object>> trace = traceWithReentry(result, task, workerId, resultPayload);
                            ChatMessage message = ChatMessage.builder()
                                    .sessionId(sessionId)
                                    .parentId(parent.map(ChatMessage::getId).orElse(null))
                                    .taskId(task.getId())
                                    .role(MessageRole.ASSISTANT)
                                    .content(safeAnswer)
                                    .interactionMode(AssistantInteractionMode.AGENT)
                                    .workflowTrace(toJson(trace))
                                    .createdAt(now())
                                    .build();
                            return chatMessageRepository.save(message)
                                    .flatMap(saved -> {
                                        session.setUpdatedAt(now());
                                        return chatSessionRepository.save(session)
                                                .then(recordRuntimeTrajectory(sessionId, saved, task, safeAnswer, trace));
                                    });
                                })))
                .then();
    }

    private Mono<Boolean> alreadyPublished(UUID sessionId, UUID taskId) {
        if (sessionId == null || taskId == null) {
            return Mono.just(false);
        }
        return chatMessageRepository.findTopBySessionIdAndTaskIdAndRoleOrderByCreatedAtDesc(sessionId, taskId, MessageRole.ASSISTANT)
                .hasElement();
    }

    private UUID explicitSessionId(AgentTask task) {
        try {
            return inputPayload(task).sessionId();
        } catch (IllegalArgumentException error) {
            log.warn(
                    "В полезной нагрузке задачи указан некорректный ID сессии. ID задачи={}, ошибка={}",
                    task == null ? null : task.getId(),
                    AgentRuntimeLogSanitizer.errorSummary(error)
            );
            return null;
        }
    }

    private Mono<Void> recordRuntimeTrajectory(
            UUID sessionId,
            ChatMessage saved,
            AgentTask task,
            String assistantContent,
            List<Map<String, Object>> trace
    ) {
        if (trajectoryService == null || saved == null || !hasText(assistantContent) || trace == null || trace.isEmpty()) {
            return Mono.empty();
        }
        UUID assistantMessageId = saved.getId() == null
                ? UUID.nameUUIDFromBytes(("task-reentry:" + task.getId()).getBytes(java.nio.charset.StandardCharsets.UTF_8))
                : saved.getId();
        return trajectoryService.recordTurnBestEffort(
                sessionId,
                null,
                assistantMessageId,
                task == null ? null : task.getId(),
                InteractionMode.AGENT,
                AgentRuntimeRedactor.redactText(inputQuery(task)),
                assistantContent,
                AgentRuntimeJsonTracePayload.redactedCopy(trace)
        );
    }

    private List<Map<String, Object>> traceWithReentry(
            AgentRuntimeResult result,
            AgentTask task,
            String workerId,
            AgentTaskExecutionResultPayload resultPayload
    ) {
        Map<String, Object> resultPayloadMap = resultPayload == null ? Map.of() : resultPayload.toMap();
        AgentContextReferences contextReferences = contextReferenceResolver.resolveTaskBoardResult(
                explicitSessionId(task),
                task.getBoardId(),
                task.getId(),
                workerId,
                resultPayloadMap
        );
        return AgentTaskBoardResultReentryTrace.from(
                result.trace(),
                task,
                workerId,
                resultPayload,
                contextReferences
        ).toTrace();
    }

    private Json toJson(List<Map<String, Object>> trace) {
        try {
            return Json.of(AgentRuntimeJsonTracePayload.writeRedacted(trace, objectMapper));
        } catch (JsonProcessingException error) {
            throw new IllegalArgumentException("Не удалось сериализовать трассу доски задач", error);
        }
    }

    private AgentTaskInputPayload inputPayload(AgentTask task) {
        try {
            return AgentTaskInputPayload.fromTask(task, objectMapper);
        } catch (Exception error) {
            log.warn(
                    "Полезную нагрузку задачи нельзя использовать для возврата результата в чат. ID задачи={}, ошибка={}",
                    task == null ? null : task.getId(),
                    AgentRuntimeLogSanitizer.errorSummary(error)
            );
            return new AgentTaskInputPayload(Map.of());
        }
    }

    private String inputQuery(AgentTask task) {
        return inputPayload(task).queryOrAssignedAgent(task);
    }

    private boolean hasText(String value) {
        return value != null && !value.isBlank();
    }

    private OffsetDateTime now() {
        return OffsetDateTime.ofInstant(timeSource.now(), ZoneOffset.UTC);
    }
}
