package com.svedentsov.qa.orchestration.runtime.checkpoint;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.chat.domain.ChatMessageRepository;
import com.svedentsov.qa.chat.domain.model.ChatMessage;
import com.svedentsov.qa.chat.domain.model.MessageRole;
import com.svedentsov.qa.orchestration.DialogManager;
import com.svedentsov.qa.orchestration.dto.InteractionMode;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeJsonTracePayload;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeTraceEvent;
import com.svedentsov.qa.shared.task.TaskLifecycleService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import reactor.core.publisher.Mono;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Возобновляет агентский ответ из recoverable checkpoint, сохраненного в последнем сообщении ассистента.
 *
 * <p>Сервис является границей между чатовой историей, lifecycle-задачей и UI-кнопкой "продолжить":
 * он не запускает новый агентский цикл, а достраивает пользовательский ответ, трассу и статус задачи
 * из уже сохраненного checkpoint-контекста.</p>
 */
@Service
@RequiredArgsConstructor
public class AgentRuntimeCheckpointResumeService {

    private final ChatMessageRepository chatMessageRepository;
    private final DialogManager dialogManager;
    private final TaskLifecycleService taskLifecycleService;
    private final ObjectMapper objectMapper;

    @Transactional
    public Mono<AgentRuntimeCheckpointResumeResponse> resume(UUID taskId, String actor) {
        if (taskId == null) {
            return Mono.error(new IllegalArgumentException("Нужно указать ID задачи."));
        }
        return chatMessageRepository.findTopByTaskIdAndRoleOrderByCreatedAtDesc(taskId, MessageRole.ASSISTANT)
                .switchIfEmpty(Mono.error(new IllegalArgumentException("Для задачи не найдено сообщение ассистента: " + taskId)))
                .flatMap(message -> {
                    AgentRuntimeRecoverableCheckpointPayload checkpoint = recoverableCheckpoint(message);
                    String answer = checkpoint.answerOr("Восстановлено из контрольной точки.");
                    String marker = checkpoint.marker();
                    List<Map<String, Object>> trace = resumedTrace(message, checkpoint, actor);
                    return dialogManager.findOrCreateSession(message.getSessionId())
                            .flatMap(session -> dialogManager.saveTurnWithWorkflowTrace(
                                    session,
                                    "",
                                    answer,
                                    taskId,
                                    null,
                                    message.getParentId(),
                                    List.of(),
                                    List.of(),
                                    List.of(),
                                    InteractionMode.AGENT,
                                    trace
                            ))
                            .then(taskLifecycleService.completeTask(taskId))
                            .thenReturn(new AgentRuntimeCheckpointResumeResponse(
                                    taskId,
                                    message.getSessionId(),
                                    "RESUMED",
                                    answer,
                                    marker,
                                    true
                            ));
                });
    }

    private AgentRuntimeRecoverableCheckpointPayload recoverableCheckpoint(ChatMessage message) {
        return trace(message).stream()
                .filter(item -> AgentRuntimeTraceEvent.RUNTIME_RECOVERABLE_CHECKPOINT.equals(item.get("event")))
                .map(item -> AgentRuntimeRecoverableCheckpointPayload.fromDetails(item.get("details")))
                .filter(AgentRuntimeRecoverableCheckpointPayload::recoverable)
                .findFirst()
                .orElseThrow(() -> new IllegalStateException("Для задачи не найдена восстанавливаемая контрольная точка: " + message.getTaskId()));
    }

    private List<Map<String, Object>> resumedTrace(ChatMessage message, AgentRuntimeRecoverableCheckpointPayload checkpoint, String actor) {
        List<Map<String, Object>> trace = new java.util.ArrayList<>(trace(message));
        trace.add(AgentRuntimeCheckpointResumedTraceEvent.from(message, checkpoint, actor).toMap());
        return List.copyOf(trace);
    }

    private List<Map<String, Object>> trace(ChatMessage message) {
        if (message.getWorkflowTrace() == null || message.getWorkflowTrace().asString().isBlank()) {
            return List.of();
        }
        try {
            return AgentRuntimeJsonTracePayload.parseOrThrow(message.getWorkflowTrace().asString(), objectMapper);
        } catch (JsonProcessingException error) {
            throw new IllegalStateException("Не удалось прочитать сохраненную трассу сценария.", error);
        }
    }
}
