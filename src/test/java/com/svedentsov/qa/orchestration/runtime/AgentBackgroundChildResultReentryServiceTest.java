package com.svedentsov.qa.orchestration.runtime;

import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecision;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.assistant.contract.AssistantInteractionMode;
import com.svedentsov.qa.chat.domain.ChatMessageRepository;
import com.svedentsov.qa.chat.domain.ChatSessionRepository;
import com.svedentsov.qa.chat.domain.model.ChatMessage;
import com.svedentsov.qa.chat.domain.model.ChatSession;
import com.svedentsov.qa.chat.domain.model.MessageRole;
import com.svedentsov.qa.orchestration.dto.InteractionMode;
import com.svedentsov.qa.orchestration.dto.UniversalRequest;
import com.svedentsov.qa.orchestration.runtime.capability.AgentCapabilityCatalog;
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
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AgentBackgroundChildResultReentryServiceTest {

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
    void publishAppendsBackgroundChildResultToChatAndTrajectory() throws Exception {
        AgentBackgroundChildResultReentryService service = new AgentBackgroundChildResultReentryService(
                chatSessionRepository,
                chatMessageRepository,
                objectMapper,
                trajectoryService
        );
        UUID sessionId = UUID.randomUUID();
        UUID parentId = UUID.randomUUID();
        UUID parentExecutionId = UUID.randomUUID();
        UUID childExecutionId = UUID.randomUUID();
        UUID asyncDelegationHandleId = UUID.randomUUID();
        UUID savedMessageId = UUID.randomUUID();
        AgentRuntimeDecision decision = AgentRuntimeDecision.delegateTask(
                "read-only-checklist",
                Map.of("subtask", "Run late checklist"),
                "background proof"
        );
        AgentRuntimeState state = state(sessionId);
        AgentRuntimeObservation observation = new AgentRuntimeObservation(
                "subagent:read-only-checklist",
                AgentRuntimeObservation.Status.SUCCESS,
                "Checklist finished",
                Map.of("childTrace", List.of(Map.of("event", "agent_child_runtime_result")))
        );
        ChatSession session = ChatSession.builder()
                .sessionId(sessionId)
                .userName("qa-user")
                .chatName("Фоновая дочерняя задача")
                .build();
        ChatMessage parent = ChatMessage.builder()
                .id(parentId)
                .sessionId(sessionId)
                .role(MessageRole.ASSISTANT)
                .content("Фоновая дочерняя задача запущена.")
                .createdAt(OffsetDateTime.now())
                .build();

        when(chatSessionRepository.findById(sessionId)).thenReturn(Mono.just(session));
        when(chatMessageRepository.findTopBySessionIdAndTaskIdAndRoleAndContentOrderByCreatedAtDesc(
                sessionId,
                parentExecutionId,
                MessageRole.ASSISTANT,
                "Результат фоновой дочерней задачи: Checklist finished"
        ))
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

        StepVerifier.create(service.publish(decision, state, parentExecutionId, childExecutionId, asyncDelegationHandleId, "read-only-checklist", observation))
                .verifyComplete();

        ArgumentCaptor<ChatMessage> messageCaptor = ArgumentCaptor.forClass(ChatMessage.class);
        verify(chatMessageRepository).save(messageCaptor.capture());
        ChatMessage saved = messageCaptor.getValue();
        assertThat(saved.getSessionId()).isEqualTo(sessionId);
        assertThat(saved.getParentId()).isEqualTo(parentId);
        assertThat(saved.getTaskId()).isEqualTo(parentExecutionId);
        assertThat(saved.getRole()).isEqualTo(MessageRole.ASSISTANT);
        assertThat(saved.getInteractionMode()).isEqualTo(AssistantInteractionMode.AGENT);
        assertThat(saved.getContent()).isEqualTo("Результат фоновой дочерней задачи: Checklist finished");

        List<Map<String, Object>> trace = objectMapper.readValue(saved.getWorkflowTrace().asString(), TRACE_TYPE);
        assertThat(trace).extracting(item -> item.get("event"))
                .contains("agent_child_runtime_result", "agent_background_child_result_reentered");
        Map<String, Object> reentryDetails = details(trace);
        assertThat(reentryDetails)
                .containsEntry("asyncDelegationHandleId", asyncDelegationHandleId.toString())
                .containsEntry("parentExecutionId", parentExecutionId.toString())
                .containsEntry("childExecutionId", childExecutionId.toString());

        ArgumentCaptor<ChatSession> sessionCaptor = ArgumentCaptor.forClass(ChatSession.class);
        verify(chatSessionRepository).save(sessionCaptor.capture());
        assertThat(sessionCaptor.getValue().getUpdatedAt()).isNotNull();

        verify(trajectoryService).recordTurnBestEffort(
                eq(sessionId),
                isNull(),
                eq(savedMessageId),
                eq(childExecutionId),
                eq(InteractionMode.AGENT),
                eq("Run late checklist"),
                eq("Результат фоновой дочерней задачи: Checklist finished"),
                anyList()
        );
    }

    @Test
    void publishUsesChildExecutionIdAsIdempotencyKeyWhenParentExecutionIdMissing() {
        AgentBackgroundChildResultReentryService service = new AgentBackgroundChildResultReentryService(
                chatSessionRepository,
                chatMessageRepository,
                objectMapper,
                null
        );
        UUID sessionId = UUID.randomUUID();
        UUID childExecutionId = UUID.randomUUID();
        UUID asyncDelegationHandleId = UUID.randomUUID();
        AgentRuntimeDecision decision = AgentRuntimeDecision.delegateTask(
                "read-only-checklist",
                Map.of("subtask", "Run late checklist"),
                "background proof"
        );
        AgentRuntimeObservation observation = new AgentRuntimeObservation(
                "subagent:read-only-checklist",
                AgentRuntimeObservation.Status.SUCCESS,
                "Checklist finished",
                Map.of()
        );
        ChatSession session = ChatSession.builder()
                .sessionId(sessionId)
                .userName("qa-user")
                .chatName("Background child")
                .build();

        when(chatSessionRepository.findById(sessionId)).thenReturn(Mono.just(session));
        when(chatMessageRepository.findTopBySessionIdAndTaskIdAndRoleAndContentOrderByCreatedAtDesc(
                eq(sessionId),
                eq(childExecutionId),
                eq(MessageRole.ASSISTANT),
                anyString()
        ))
                .thenReturn(Mono.empty());
        when(chatMessageRepository.findTopBySessionIdOrderByCreatedAtDesc(sessionId)).thenReturn(Mono.empty());
        when(chatMessageRepository.save(any(ChatMessage.class))).thenAnswer(invocation -> Mono.just(invocation.getArgument(0)));
        when(chatSessionRepository.save(any(ChatSession.class))).thenAnswer(invocation -> Mono.just(invocation.getArgument(0)));

        StepVerifier.create(service.publish(decision, state(sessionId), null, childExecutionId, asyncDelegationHandleId, "read-only-checklist", observation))
                .verifyComplete();

        ArgumentCaptor<ChatMessage> messageCaptor = ArgumentCaptor.forClass(ChatMessage.class);
        verify(chatMessageRepository).save(messageCaptor.capture());
        assertThat(messageCaptor.getValue().getTaskId()).isEqualTo(childExecutionId);
    }

    @Test
    @SuppressWarnings({"rawtypes", "unchecked"})
    void publishRedactsSecretsBeforePersistingBackgroundChildMessageTraceAndTrajectory() {
        AgentBackgroundChildResultReentryService service = new AgentBackgroundChildResultReentryService(
                chatSessionRepository,
                chatMessageRepository,
                objectMapper,
                trajectoryService
        );
        String secret = "TOKEN_SECRET_BACKGROUND_REENTRY_20260630";
        UUID sessionId = UUID.randomUUID();
        UUID parentExecutionId = UUID.randomUUID();
        UUID childExecutionId = UUID.randomUUID();
        UUID asyncDelegationHandleId = UUID.randomUUID();
        UUID savedMessageId = UUID.randomUUID();
        AgentRuntimeDecision decision = AgentRuntimeDecision.delegateTask(
                "read-only-checklist",
                Map.of("subtask", "Run late checklist token=" + secret),
                "background proof token=" + secret
        );
        AgentRuntimeState state = state(sessionId);
        AgentRuntimeObservation observation = new AgentRuntimeObservation(
                "subagent:read-only-checklist",
                AgentRuntimeObservation.Status.SUCCESS,
                "Checklist finished token=" + secret,
                Map.of("childTrace", List.of(Map.of(
                        "event", "agent_child_runtime_result",
                        "details", Map.of(
                                "content", "raw token=" + secret,
                                "token", secret
                        )
                )))
        );
        ChatSession session = ChatSession.builder()
                .sessionId(sessionId)
                .userName("qa-user")
                .chatName("Background child")
                .build();

        when(chatSessionRepository.findById(sessionId)).thenReturn(Mono.just(session));
        when(chatMessageRepository.findTopBySessionIdAndTaskIdAndRoleAndContentOrderByCreatedAtDesc(
                eq(sessionId),
                eq(parentExecutionId),
                eq(MessageRole.ASSISTANT),
                anyString()
        ))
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

        StepVerifier.create(service.publish(decision, state, parentExecutionId, childExecutionId, asyncDelegationHandleId, "read-only-checklist", observation))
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
                eq(childExecutionId),
                eq(InteractionMode.AGENT),
                eq(AgentRuntimeRedactor.redactText("Run late checklist token=" + secret)),
                eq(saved.getContent()),
                traceCaptor.capture()
        );
        assertThat(traceCaptor.getValue().toString())
                .doesNotContain(secret)
                .contains(AgentRuntimeRedactor.REDACTED);
    }

    @Test
    void publishSkipsAlreadyReenteredBackgroundChildResult() {
        AgentBackgroundChildResultReentryService service = new AgentBackgroundChildResultReentryService(
                chatSessionRepository,
                chatMessageRepository,
                objectMapper,
                trajectoryService
        );
        UUID sessionId = UUID.randomUUID();
        UUID parentExecutionId = UUID.randomUUID();
        UUID childExecutionId = UUID.randomUUID();
        UUID asyncDelegationHandleId = UUID.randomUUID();
        AgentRuntimeDecision decision = AgentRuntimeDecision.delegateTask(
                "read-only-checklist",
                Map.of("subtask", "Run late checklist"),
                "background proof"
        );
        AgentRuntimeObservation observation = new AgentRuntimeObservation(
                "subagent:read-only-checklist",
                AgentRuntimeObservation.Status.SUCCESS,
                "Checklist finished",
                Map.of()
        );
        ChatSession session = ChatSession.builder()
                .sessionId(sessionId)
                .userName("qa-user")
                .chatName("Фоновая дочерняя задача")
                .build();
        ChatMessage existing = ChatMessage.builder()
                .id(UUID.randomUUID())
                .sessionId(sessionId)
                .taskId(parentExecutionId)
                .role(MessageRole.ASSISTANT)
                .content("Результат фоновой дочерней задачи: Checklist finished")
                .createdAt(OffsetDateTime.now())
                .build();

        when(chatSessionRepository.findById(sessionId)).thenReturn(Mono.just(session));
        when(chatMessageRepository.findTopBySessionIdAndTaskIdAndRoleAndContentOrderByCreatedAtDesc(
                sessionId,
                parentExecutionId,
                MessageRole.ASSISTANT,
                "Результат фоновой дочерней задачи: Checklist finished"
        ))
                .thenReturn(Mono.just(existing));

        StepVerifier.create(service.publish(decision, state(sessionId), parentExecutionId, childExecutionId, asyncDelegationHandleId, "read-only-checklist", observation))
                .verifyComplete();

        verify(chatMessageRepository, never()).findTopBySessionIdOrderByCreatedAtDesc(sessionId);
        verify(chatMessageRepository, never()).save(any(ChatMessage.class));
        verify(trajectoryService, never()).recordTurnBestEffort(any(), any(), any(), any(), any(), any(), any(), anyList());
    }

    private AgentRuntimeState state(UUID sessionId) {
        return new AgentRuntimeState(
                new UniversalRequest(
                        "use delegate task target read-only-checklist background child result reentry",
                        sessionId,
                        null,
                        null,
                        null,
                        null,
                        null,
                        null,
                        null,
                        null,
                        null,
                        null,
                        InteractionMode.AGENT
                ),
                new AgentContext(UUID.randomUUID(), "trace-1", Map.of()),
                new AgentCapabilityCatalog(0, CapabilityProfile.AGENT, Instant.now(), List.of(), List.of()),
                List.of(),
                0
        );
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> details(List<Map<String, Object>> trace) {
        return (Map<String, Object>) trace.getLast().get("details");
    }
}
