package com.svedentsov.qa.orchestration.runtime.taskboard;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.chat.domain.ChatMessageRepository;
import com.svedentsov.qa.chat.domain.ChatSessionRepository;
import com.svedentsov.qa.chat.domain.model.ChatMessage;
import com.svedentsov.qa.chat.domain.model.ChatSession;
import com.svedentsov.qa.chat.domain.model.MessageRole;
import com.svedentsov.qa.orchestration.dto.InteractionMode;
import com.svedentsov.qa.orchestration.runtime.AgentContextReferenceResolver;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeRedactor;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeResult;
import com.svedentsov.qa.orchestration.runtime.trajectory.AgentRuntimeTrajectoryService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AgentTaskResultReentryServiceTest {

    private static final TypeReference<List<Map<String, Object>>> TRACE_TYPE = new TypeReference<>() {
    };

    @Mock
    private ChatSessionRepository chatSessionRepository;

    @Mock
    private ChatMessageRepository chatMessageRepository;

    @Mock
    private AgentRuntimeTrajectoryService trajectoryService;

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Test
    void publishAppendsAssistantMessageWithTaskIdInteractionModeAndTrace() throws Exception {
        AgentTaskResultReentryService service = new AgentTaskResultReentryService(
                chatSessionRepository,
                chatMessageRepository,
                objectMapper,
                new AgentContextReferenceResolver(),
                trajectoryService
        );
        UUID sessionId = UUID.randomUUID();
        UUID parentId = UUID.randomUUID();
        UUID savedMessageId = UUID.randomUUID();
        AgentTask task = task(Map.of("sessionId", sessionId.toString(), "query", "Run background analysis"));
        ChatSession session = ChatSession.builder()
                .sessionId(sessionId)
                .userName("qa-user")
                .chatName("Hermes result re-entry")
                .build();
        ChatMessage parent = ChatMessage.builder()
                .id(parentId)
                .sessionId(sessionId)
                .role(MessageRole.USER)
                .content("Original user request")
                .createdAt(OffsetDateTime.now())
                .build();
        AgentRuntimeResult result = new AgentRuntimeResult(
                "Background task completed.",
                false,
                List.of(),
                List.of(Map.of("event", "agent_runtime_final_answer"))
        );
        AgentTaskExecutionResultPayload payload = AgentTaskExecutionResultPayload.fromResult(task, "worker-1", result);

        when(chatSessionRepository.findById(sessionId)).thenReturn(Mono.just(session));
        when(chatMessageRepository.findTopBySessionIdAndTaskIdAndRoleOrderByCreatedAtDesc(sessionId, task.getId(), MessageRole.ASSISTANT))
                .thenReturn(Mono.empty());
        when(chatMessageRepository.findTopBySessionIdOrderByCreatedAtDesc(sessionId)).thenReturn(Mono.just(parent));
        when(chatMessageRepository.save(any(ChatMessage.class))).thenAnswer(invocation -> {
            ChatMessage message = invocation.getArgument(0);
            message.setId(savedMessageId);
            return Mono.just(message);
        });
        when(chatSessionRepository.save(any(ChatSession.class))).thenAnswer(invocation -> Mono.just(invocation.getArgument(0)));
        when(trajectoryService.recordTurnBestEffort(any(), any(), any(), any(), any(), any(), any(), anyList()))
                .thenReturn(Mono.empty());

        StepVerifier.create(service.publish(task, "worker-1", result, payload))
                .verifyComplete();

        ArgumentCaptor<ChatMessage> messageCaptor = ArgumentCaptor.forClass(ChatMessage.class);
        verify(chatMessageRepository).save(messageCaptor.capture());
        ChatMessage saved = messageCaptor.getValue();
        assertThat(saved.getSessionId()).isEqualTo(sessionId);
        assertThat(saved.getParentId()).isEqualTo(parentId);
        assertThat(saved.getTaskId()).isEqualTo(task.getId());
        assertThat(saved.getRole()).isEqualTo(MessageRole.ASSISTANT);
        assertThat(saved.getContent()).isEqualTo("Background task completed.");
        assertThat(saved.getInteractionMode()).isEqualTo(InteractionMode.AGENT);
        assertThat(saved.getWorkflowTrace()).isNotNull();

        List<Map<String, Object>> trace = objectMapper.readValue(saved.getWorkflowTrace().asString(), TRACE_TYPE);
        assertThat(trace).extracting(item -> item.get("event"))
                .contains("agent_runtime_final_answer", "agent_task_board_result_reentered");
        Map<String, Object> reentryEvent = trace.stream()
                .filter(item -> "agent_task_board_result_reentered".equals(item.get("event")))
                .findFirst()
                .orElseThrow();
        @SuppressWarnings("unchecked")
        Map<String, Object> details = (Map<String, Object>) reentryEvent.get("details");
        assertThat(details)
                .containsEntry("taskId", task.getId().toString())
                .containsEntry("boardId", task.getBoardId().toString())
                .containsEntry("contextReferenceCount", 3)
                .containsEntry("contextReferencesRawContentIncluded", false);
        assertThat(details.get("agentContextReferences")).isInstanceOf(Map.class);

        ArgumentCaptor<ChatSession> sessionCaptor = ArgumentCaptor.forClass(ChatSession.class);
        verify(chatSessionRepository).save(sessionCaptor.capture());
        assertThat(sessionCaptor.getValue().getUpdatedAt()).isNotNull();

        verify(trajectoryService).recordTurnBestEffort(
                eq(sessionId),
                isNull(),
                eq(savedMessageId),
                eq(task.getId()),
                eq(InteractionMode.AGENT),
                eq("Run background analysis"),
                eq("Background task completed."),
                anyList()
        );
    }

    @Test
    @SuppressWarnings({"rawtypes", "unchecked"})
    void publishRedactsSecretsBeforePersistingMessageTraceAndTrajectory() {
        AgentTaskResultReentryService service = new AgentTaskResultReentryService(
                chatSessionRepository,
                chatMessageRepository,
                objectMapper,
                new AgentContextReferenceResolver(),
                trajectoryService
        );
        String secret = "TOKEN_SECRET_TASKBOARD_REENTRY_20260630";
        UUID sessionId = UUID.randomUUID();
        UUID savedMessageId = UUID.randomUUID();
        AgentTask task = task(Map.of("sessionId", sessionId.toString(), "query", "Investigate token=" + secret));
        ChatSession session = ChatSession.builder()
                .sessionId(sessionId)
                .userName("qa-user")
                .chatName("Hermes result re-entry")
                .build();
        AgentRuntimeResult result = new AgentRuntimeResult(
                "Done token=" + secret,
                false,
                List.of(),
                List.of(Map.of(
                        "event", "agent_runtime_final_answer",
                        "details", Map.of("content", "raw token=" + secret)
                ))
        );
        AgentTaskExecutionResultPayload payload = AgentTaskExecutionResultPayload.fromResult(task, "worker-1", result);

        when(chatSessionRepository.findById(sessionId)).thenReturn(Mono.just(session));
        when(chatMessageRepository.findTopBySessionIdAndTaskIdAndRoleOrderByCreatedAtDesc(sessionId, task.getId(), MessageRole.ASSISTANT))
                .thenReturn(Mono.empty());
        when(chatMessageRepository.findTopBySessionIdOrderByCreatedAtDesc(sessionId)).thenReturn(Mono.empty());
        when(chatMessageRepository.save(any(ChatMessage.class))).thenAnswer(invocation -> {
            ChatMessage message = invocation.getArgument(0);
            message.setId(savedMessageId);
            return Mono.just(message);
        });
        when(chatSessionRepository.save(any(ChatSession.class))).thenAnswer(invocation -> Mono.just(invocation.getArgument(0)));
        when(trajectoryService.recordTurnBestEffort(any(), any(), any(), any(), any(), any(), any(), anyList()))
                .thenReturn(Mono.empty());

        StepVerifier.create(service.publish(task, "worker-1", result, payload))
                .verifyComplete();

        ArgumentCaptor<ChatMessage> messageCaptor = ArgumentCaptor.forClass(ChatMessage.class);
        verify(chatMessageRepository).save(messageCaptor.capture());
        ChatMessage saved = messageCaptor.getValue();
        assertThat(saved.getContent())
                .doesNotContain(secret)
                .contains(AgentRuntimeRedactor.REDACTED);
        assertThat(saved.getWorkflowTrace().asString())
                .doesNotContain(secret)
                .contains(AgentRuntimeRedactor.REDACTED);

        ArgumentCaptor<List> traceCaptor = ArgumentCaptor.forClass(List.class);
        verify(trajectoryService).recordTurnBestEffort(
                eq(sessionId),
                isNull(),
                eq(savedMessageId),
                eq(task.getId()),
                eq(InteractionMode.AGENT),
                eq(AgentRuntimeRedactor.redactText("Investigate token=" + secret)),
                eq(saved.getContent()),
                traceCaptor.capture()
        );
        assertThat(traceCaptor.getValue().toString())
                .doesNotContain(secret)
                .contains(AgentRuntimeRedactor.REDACTED);
    }

    @Test
    void publishSkipsTasksWithoutExplicitSessionId() {
        AgentTaskResultReentryService service = new AgentTaskResultReentryService(
                chatSessionRepository,
                chatMessageRepository,
                objectMapper,
                new AgentContextReferenceResolver(),
                trajectoryService
        );
        AgentTask task = task(Map.of("query", "No chat re-entry"));
        AgentRuntimeResult result = new AgentRuntimeResult("Done", false, List.of(), List.of());

        StepVerifier.create(service.publish(task, "worker-1", result, AgentTaskExecutionResultPayload.fromResult(task, "worker-1", result)))
                .verifyComplete();

        verify(chatSessionRepository, never()).findById(any(UUID.class));
        verify(chatMessageRepository, never()).save(any(ChatMessage.class));
        verify(trajectoryService, never()).recordTurnBestEffort(any(), any(), any(), any(), any(), any(), any(), anyList());
    }

    @Test
    void publishSkipsAlreadyReenteredTaskResult() {
        AgentTaskResultReentryService service = new AgentTaskResultReentryService(
                chatSessionRepository,
                chatMessageRepository,
                objectMapper,
                new AgentContextReferenceResolver(),
                trajectoryService
        );
        UUID sessionId = UUID.randomUUID();
        AgentTask task = task(Map.of("sessionId", sessionId.toString(), "query", "Run background analysis"));
        AgentRuntimeResult result = new AgentRuntimeResult("Background task completed.", false, List.of(), List.of());
        ChatSession session = ChatSession.builder()
                .sessionId(sessionId)
                .userName("qa-user")
                .chatName("Hermes result re-entry")
                .build();
        ChatMessage existing = ChatMessage.builder()
                .id(UUID.randomUUID())
                .sessionId(sessionId)
                .taskId(task.getId())
                .role(MessageRole.ASSISTANT)
                .content("Result already published.")
                .createdAt(OffsetDateTime.now())
                .build();

        when(chatSessionRepository.findById(sessionId)).thenReturn(Mono.just(session));
        when(chatMessageRepository.findTopBySessionIdAndTaskIdAndRoleOrderByCreatedAtDesc(sessionId, task.getId(), MessageRole.ASSISTANT))
                .thenReturn(Mono.just(existing));

        StepVerifier.create(service.publish(task, "worker-1", result, AgentTaskExecutionResultPayload.fromResult(task, "worker-1", result)))
                .verifyComplete();

        verify(chatMessageRepository, never()).findTopBySessionIdOrderByCreatedAtDesc(sessionId);
        verify(chatMessageRepository, never()).save(any(ChatMessage.class));
        verify(trajectoryService, never()).recordTurnBestEffort(any(), any(), any(), any(), any(), any(), any(), anyList());
    }

    private AgentTask task(Map<String, Object> input) {
        AgentTask task = new AgentTask();
        task.setId(UUID.randomUUID());
        task.setBoardId(UUID.randomUUID());
        task.setAssignedAgent("root-cause-analyzer");
        task.setCapabilityProfile("AGENT");
        task.setStatus(AgentTaskStatus.CLAIMED);
        task.setInputPayload(writeJson(input));
        task.setTraceId("trace-1");
        task.setFailureCount(0);
        task.setCreatedAt(Instant.now());
        task.setUpdatedAt(Instant.now());
        return task;
    }

    private String writeJson(Map<String, Object> input) {
        try {
            return objectMapper.writeValueAsString(input);
        } catch (Exception error) {
            throw new IllegalStateException(error);
        }
    }
}
