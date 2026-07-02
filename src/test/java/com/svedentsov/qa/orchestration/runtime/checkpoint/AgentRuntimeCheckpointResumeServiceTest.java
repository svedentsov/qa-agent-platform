package com.svedentsov.qa.orchestration.runtime.checkpoint;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.exc.MismatchedInputException;
import com.svedentsov.qa.chat.domain.ChatMessageRepository;
import com.svedentsov.qa.chat.domain.model.ChatMessage;
import com.svedentsov.qa.chat.domain.model.ChatSession;
import com.svedentsov.qa.chat.domain.model.MessageRole;
import com.svedentsov.qa.orchestration.DialogManager;
import com.svedentsov.qa.orchestration.dto.InteractionMode;
import com.svedentsov.qa.shared.task.TaskLifecycleService;
import io.r2dbc.postgresql.codec.Json;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AgentRuntimeCheckpointResumeServiceTest {

    @Mock
    private ChatMessageRepository chatMessageRepository;

    @Mock
    private DialogManager dialogManager;

    @Mock
    private TaskLifecycleService taskLifecycleService;

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Test
    void resumeAppendsAssistantTurnFromPersistedRecoverableCheckpointAndCompletesTask() throws Exception {
        AgentRuntimeCheckpointResumeService service = new AgentRuntimeCheckpointResumeService(
                chatMessageRepository,
                dialogManager,
                taskLifecycleService,
                objectMapper
        );
        UUID taskId = UUID.randomUUID();
        UUID sessionId = UUID.randomUUID();
        UUID parentId = UUID.randomUUID();
        ChatMessage failedAssistant = ChatMessage.builder()
                .id(UUID.randomUUID())
                .sessionId(sessionId)
                .parentId(parentId)
                .taskId(taskId)
                .role(MessageRole.ASSISTANT)
                .content("Восстанавливаемый сбой агентского режима после контрольной точки.")
                .workflowTrace(Json.of(objectMapper.writeValueAsString(List.of(
                        Map.of(
                                "event", "runtime_recoverable_checkpoint",
                                "message", "Агентский режим сохранил восстанавливаемую контрольную точку перед ошибкой.",
                                "details", Map.of(
                                        "taskId", taskId.toString(),
                                        "sessionId", sessionId.toString(),
                                        "checkpointId", "checkpoint:" + taskId,
                                        "recoverable", true,
                                        "marker", "E2E040_RECOVERABLE",
                                        "resumeAnswer", "E2E040_RECOVERABLE_RESUMED_FROM_CHECKPOINT",
                                        "payloadRedacted", true
                                )
                        )
                ))))
                .createdAt(OffsetDateTime.now())
                .build();
        ChatSession session = ChatSession.builder()
                .sessionId(sessionId)
                .userName("qa-user")
                .chatName("checkpoint resume")
                .build();

        when(chatMessageRepository.findTopByTaskIdAndRoleOrderByCreatedAtDesc(taskId, MessageRole.ASSISTANT))
                .thenReturn(Mono.just(failedAssistant));
        when(dialogManager.findOrCreateSession(sessionId)).thenReturn(Mono.just(session));
        when(dialogManager.saveTurnWithWorkflowTrace(
                eq(session),
                eq(""),
                eq("E2E040_RECOVERABLE_RESUMED_FROM_CHECKPOINT"),
                eq(taskId),
                eq(null),
                eq(parentId),
                eq(List.of()),
                eq(List.of()),
                eq(List.of()),
                eq(InteractionMode.AGENT),
                any()
        )).thenReturn(Mono.empty());
        when(taskLifecycleService.completeTask(taskId)).thenReturn(Mono.empty());

        StepVerifier.create(service.resume(taskId, "reviewer-1"))
                .assertNext(response -> {
                    assertThat(response.status()).isEqualTo("RESUMED");
                    assertThat(response.answer()).isEqualTo("E2E040_RECOVERABLE_RESUMED_FROM_CHECKPOINT");
                    assertThat(response.marker()).isEqualTo("E2E040_RECOVERABLE");
                    assertThat(response.resumed()).isTrue();
                })
                .verifyComplete();

        @SuppressWarnings({"rawtypes", "unchecked"})
        ArgumentCaptor<List<Map<String, Object>>> traceCaptor = ArgumentCaptor.forClass((Class) List.class);
        verify(dialogManager).saveTurnWithWorkflowTrace(
                eq(session),
                eq(""),
                eq("E2E040_RECOVERABLE_RESUMED_FROM_CHECKPOINT"),
                eq(taskId),
                eq(null),
                eq(parentId),
                eq(List.of()),
                eq(List.of()),
                eq(List.of()),
                eq(InteractionMode.AGENT),
                traceCaptor.capture()
        );
        assertThat(traceCaptor.getValue()).extracting(item -> item.get("event"))
                .contains("runtime_recoverable_checkpoint", "runtime_checkpoint_resumed");
        assertThatThrownBy(() -> traceCaptor.getValue().add(Map.of("event", "late")))
                .isInstanceOf(UnsupportedOperationException.class);
        Map<String, Object> checkpointEvent = traceCaptor.getValue().get(0);
        assertThatThrownBy(() -> checkpointEvent.put("late", true))
                .isInstanceOf(UnsupportedOperationException.class);
        @SuppressWarnings("unchecked")
        Map<String, Object> checkpointDetails = (Map<String, Object>) checkpointEvent.get("details");
        assertThatThrownBy(() -> checkpointDetails.put("late", true))
                .isInstanceOf(UnsupportedOperationException.class);
        Map<String, Object> resumedEvent = traceCaptor.getValue().stream()
                .filter(item -> "runtime_checkpoint_resumed".equals(item.get("event")))
                .findFirst()
                .orElseThrow();
        assertThat(resumedEvent)
                .containsEntry("message", "Агентский режим возобновлен из сохраненной восстанавливаемой контрольной точки.")
                .containsKey("timestamp");
        assertThat(resumedEvent.get("details")).isInstanceOf(Map.class);
        @SuppressWarnings("unchecked")
        Map<String, Object> resumedDetails = (Map<String, Object>) resumedEvent.get("details");
        assertThat(resumedDetails)
                .containsEntry("taskId", taskId.toString())
                .containsEntry("sessionId", sessionId.toString())
                .containsEntry("checkpointId", "checkpoint:" + taskId)
                .containsEntry("marker", "E2E040_RECOVERABLE")
                .containsEntry("actor", "reviewer-1")
                .containsEntry("resumed", true)
                .containsEntry("payloadRedacted", true);
        verify(taskLifecycleService).completeTask(taskId);
    }

    @Test
    void resumeRejectsWorkflowTraceThatIsNotArrayOfEvents() {
        AgentRuntimeCheckpointResumeService service = new AgentRuntimeCheckpointResumeService(
                chatMessageRepository,
                dialogManager,
                taskLifecycleService,
                objectMapper
        );
        UUID taskId = UUID.randomUUID();
        ChatMessage failedAssistant = ChatMessage.builder()
                .id(UUID.randomUUID())
                .sessionId(UUID.randomUUID())
                .taskId(taskId)
                .role(MessageRole.ASSISTANT)
                .content("checkpoint")
                .workflowTrace(Json.of("{\"event\":\"not-array\"}"))
                .createdAt(OffsetDateTime.now())
                .build();

        when(chatMessageRepository.findTopByTaskIdAndRoleOrderByCreatedAtDesc(taskId, MessageRole.ASSISTANT))
                .thenReturn(Mono.just(failedAssistant));

        StepVerifier.create(service.resume(taskId, "reviewer-1"))
                .expectErrorSatisfies(error -> {
                    assertThat(error).isInstanceOf(IllegalStateException.class);
                    assertThat(error.getCause())
                            .isInstanceOf(MismatchedInputException.class)
                            .hasMessageContaining("JSON-трасса должна быть массивом");
                })
                .verify();
    }
}
