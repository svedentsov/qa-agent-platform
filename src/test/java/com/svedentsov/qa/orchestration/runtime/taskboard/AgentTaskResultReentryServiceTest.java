package com.svedentsov.qa.orchestration.runtime.taskboard;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.chat.domain.ChatMessageRepository;
import com.svedentsov.qa.chat.domain.ChatSessionRepository;
import com.svedentsov.qa.chat.domain.model.ChatMessage;
import com.svedentsov.qa.chat.domain.model.ChatSession;
import com.svedentsov.qa.chat.domain.model.MessageRole;
import com.svedentsov.qa.assistant.contract.AssistantInteractionMode;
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
import org.springframework.test.util.ReflectionTestUtils;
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
    private static final Instant FIXED_NOW = Instant.parse("2026-07-12T10:15:30Z");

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
                trajectoryService,
                () -> FIXED_NOW
        );
        UUID sessionId = UUID.randomUUID();
        UUID parentId = UUID.randomUUID();
        UUID savedMessageId = UUID.randomUUID();
        AgentTask task = task(Map.of("sessionId", sessionId.toString(), "query", "Run background analysis"));
        ChatSession session = ChatSession.builder()
                .sessionId(sessionId)
                .userName("qa-user")
                .chatName("Agent result re-entry")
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
                List.of(Map.of("event", "agent_runtime_final_answer")),
                null,
                java.util.List.of()
        );
        AgentTaskExecutionResultPayload payload = AgentTaskExecutionResultPayload.fromResult(task, "worker-1", result, Instant.now());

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
        assertThat(saved.getInteractionMode()).isEqualTo(AssistantInteractionMode.AGENT);
        assertThat(saved.getWorkflowTrace()).isNotNull();
        assertThat(saved.getCreatedAt()).isEqualTo(OffsetDateTime.parse("2026-07-12T10:15:30Z"));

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
        assertThat(sessionCaptor.getValue().getUpdatedAt()).isEqualTo(OffsetDateTime.parse("2026-07-12T10:15:30Z"));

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
                trajectoryService,
                () -> FIXED_NOW
        );
        String secret = "TOKEN_SECRET_TASKBOARD_REENTRY_20260630";
        UUID sessionId = UUID.randomUUID();
        UUID savedMessageId = UUID.randomUUID();
        AgentTask task = task(Map.of("sessionId", sessionId.toString(), "query", "Investigate token=" + secret));
        ChatSession session = ChatSession.builder()
                .sessionId(sessionId)
                .userName("qa-user")
                .chatName("Agent result re-entry")
                .build();
        AgentRuntimeResult result = new AgentRuntimeResult(
                "Done token=" + secret,
                false,
                List.of(),
                List.of(Map.of(
                        "event", "agent_runtime_final_answer",
                        "details", Map.of("content", "raw token=" + secret)
                )),
                null,
                java.util.List.of()
        );
        AgentTaskExecutionResultPayload payload = AgentTaskExecutionResultPayload.fromResult(task, "worker-1", result, Instant.now());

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
                trajectoryService,
                () -> FIXED_NOW
        );
        AgentTask task = task(Map.of("query", "No chat re-entry"));
        AgentRuntimeResult result = new AgentRuntimeResult("Done", false, List.of(), List.of(),
        null,
        java.util.List.of());

        StepVerifier.create(service.publish(task, "worker-1", result, AgentTaskExecutionResultPayload.fromResult(task, "worker-1", result, Instant.now())))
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
                trajectoryService,
                () -> FIXED_NOW
        );
        UUID sessionId = UUID.randomUUID();
        AgentTask task = task(Map.of("sessionId", sessionId.toString(), "query", "Run background analysis"));
        AgentRuntimeResult result = new AgentRuntimeResult("Background task completed.", false, List.of(), List.of(),
        null,
        java.util.List.of());
        ChatSession session = ChatSession.builder()
                .sessionId(sessionId)
                .userName("qa-user")
                .chatName("Agent result re-entry")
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

        StepVerifier.create(service.publish(task, "worker-1", result, AgentTaskExecutionResultPayload.fromResult(task, "worker-1", result, Instant.now())))
                .verifyComplete();

        verify(chatMessageRepository, never()).findTopBySessionIdOrderByCreatedAtDesc(sessionId);
        verify(chatMessageRepository, never()).save(any(ChatMessage.class));
        verify(trajectoryService, never()).recordTurnBestEffort(any(), any(), any(), any(), any(), any(), any(), anyList());
    }

    @Test
    void publishAndInputParsingSkipNullIncompleteAndMalformedResults() {
        AgentTaskResultReentryService service = service(trajectoryService);
        UUID sessionId = UUID.randomUUID();
        AgentTask task = task(Map.of("sessionId", sessionId.toString(), "query", "reentry"));
        AgentRuntimeResult incomplete = AgentRuntimeResult.controlledAnswer("stopped", List.of());

        StepVerifier.create(service.publish(task, "worker", null, null)).verifyComplete();
        StepVerifier.create(service.publish(task, "worker", incomplete, null)).verifyComplete();
        StepVerifier.create(service.publish(null, "worker",
            new AgentRuntimeResult("done", false, List.of(), List.of(),
            null,
            java.util.List.of()), null)).verifyComplete();

        AgentTask malformedSession = task(Map.of("sessionId", "not-a-uuid"));
        StepVerifier.create(service.publish(malformedSession, "worker",
            new AgentRuntimeResult("done", false, List.of(), List.of(),
            null,
            java.util.List.of()), null)).verifyComplete();
        AgentTask malformedJson = task(Map.of());
        malformedJson.setInputPayload("{");
        StepVerifier.create(service.publish(malformedJson, "worker",
            new AgentRuntimeResult("done", false, List.of(), List.of(),
            null,
            java.util.List.of()), null)).verifyComplete();

        verify(chatSessionRepository, never()).findById(any(UUID.class));
        assertThat((boolean) ReflectionTestUtils.invokeMethod(service, "hasText", (Object) null))
            .isFalse();
        assertThat((boolean) ReflectionTestUtils.invokeMethod(service, "hasText", " "))
            .isFalse();
        assertThat((boolean) ReflectionTestUtils.invokeMethod(service, "hasText", "value"))
            .isTrue();
    }

    @Test
    void trajectoryRecordingCoversEveryGuardFallbackIdAndNullTask() {
        AgentTaskResultReentryService service = service(trajectoryService);
        AgentTaskResultReentryService withoutTrajectory = service(null);
        UUID sessionId = UUID.randomUUID();
        AgentTask task = task(Map.of("sessionId", sessionId.toString(), "query", "input query"));
        ChatMessage saved = ChatMessage.builder()
            .sessionId(sessionId)
            .role(MessageRole.ASSISTANT)
            .content("answer")
            .build();
        List<Map<String, Object>> trace = List.of(Map.of("event", "agent_finished"));
        when(trajectoryService.recordTurnBestEffort(
            any(), any(), any(), any(), any(), any(), any(), anyList())).thenReturn(Mono.empty());

        assertTrajectoryComplete(withoutTrajectory, sessionId, saved, task, "answer", trace);
        assertTrajectoryComplete(service, sessionId, null, task, "answer", trace);
        assertTrajectoryComplete(service, sessionId, saved, task, null, trace);
        assertTrajectoryComplete(service, sessionId, saved, task, " ", trace);
        assertTrajectoryComplete(service, sessionId, saved, task, "answer", null);
        assertTrajectoryComplete(service, sessionId, saved, task, "answer", List.of());

        assertTrajectoryComplete(service, sessionId, saved, task, "answer", trace);
        assertTrajectoryComplete(service, sessionId,
            ChatMessage.builder().id(UUID.randomUUID()).sessionId(sessionId)
                .role(MessageRole.ASSISTANT).content("answer").build(),
            null, "answer", trace);
        verify(trajectoryService, org.mockito.Mockito.times(2)).recordTurnBestEffort(
            any(), any(), any(), any(), any(), any(), any(), anyList());

        @SuppressWarnings("unchecked")
        Mono<Boolean> nullSession = (Mono<Boolean>) ReflectionTestUtils.invokeMethod(
            service, "alreadyPublished", null, task.getId());
        @SuppressWarnings("unchecked")
        Mono<Boolean> nullTask = (Mono<Boolean>) ReflectionTestUtils.invokeMethod(
            service, "alreadyPublished", sessionId, null);
        StepVerifier.create(nullSession).expectNext(false).verifyComplete();
        StepVerifier.create(nullTask).expectNext(false).verifyComplete();

        AgentRuntimeResult result = new AgentRuntimeResult("done", false, List.of(), trace,
        null,
        java.util.List.of());
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> reentryTrace = (List<Map<String, Object>>) ReflectionTestUtils.invokeMethod(
            service, "traceWithReentry", result, task, "worker", null);
        assertThat(reentryTrace).isNotEmpty();
    }

    @SuppressWarnings("unchecked")
    private void assertTrajectoryComplete(
        AgentTaskResultReentryService service,
        UUID sessionId,
        ChatMessage saved,
        AgentTask task,
        String assistantContent,
        List<Map<String, Object>> trace
    ) {
        Mono<Void> result = (Mono<Void>) ReflectionTestUtils.invokeMethod(
            service, "recordRuntimeTrajectory", sessionId, saved, task, assistantContent, trace);
        StepVerifier.create(result).verifyComplete();
    }

    private AgentTaskResultReentryService service(AgentRuntimeTrajectoryService trajectory) {
        return new AgentTaskResultReentryService(
            chatSessionRepository,
            chatMessageRepository,
            objectMapper,
            new AgentContextReferenceResolver(),
            trajectory,
            () -> FIXED_NOW);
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
