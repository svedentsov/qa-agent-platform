package com.svedentsov.qa.orchestration.runtime.approval;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.agent.orchestration.model.ApprovalStatus;
import com.svedentsov.qa.agent.orchestration.model.PendingApproval;
import com.svedentsov.qa.chat.domain.ChatMessageRepository;
import com.svedentsov.qa.chat.domain.ChatSessionRepository;
import com.svedentsov.qa.chat.domain.model.ChatMessage;
import com.svedentsov.qa.chat.domain.model.ChatSession;
import com.svedentsov.qa.chat.domain.model.MessageRole;
import com.svedentsov.qa.orchestration.dto.InteractionMode;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeObservation;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeRedactor;
import com.svedentsov.qa.orchestration.runtime.trajectory.AgentRuntimeTrajectoryService;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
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
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AgentRuntimeApprovalReentryServiceTest {

    @Test
    void publishesChildApprovedResultAsAssistantMessageAndTrajectory() {
        ChatSessionRepository sessionRepository = mock(ChatSessionRepository.class);
        ChatMessageRepository messageRepository = mock(ChatMessageRepository.class);
        AgentRuntimeTrajectoryService trajectoryService = mock(AgentRuntimeTrajectoryService.class);
        AgentRuntimeApprovalReentryService service = new AgentRuntimeApprovalReentryService(
                sessionRepository,
                messageRepository,
                new ObjectMapper(),
                trajectoryService
        );
        UUID sessionId = UUID.randomUUID();
        UUID approvalId = UUID.randomUUID();
        UUID parentExecutionId = UUID.randomUUID();
        UUID childExecutionId = UUID.randomUUID();
        UUID parentMessageId = UUID.randomUUID();
        UUID savedMessageId = UUID.randomUUID();
        ChatSession session = ChatSession.builder()
                .sessionId(sessionId)
                .chatName("Agent chat")
                .updatedAt(OffsetDateTime.now())
                .build();
        ChatMessage parentMessage = ChatMessage.builder()
                .id(parentMessageId)
                .sessionId(sessionId)
                .role(MessageRole.ASSISTANT)
                .content("Требуется подтверждение")
                .createdAt(OffsetDateTime.now())
                .build();
        PendingApproval approval = childApproval(approvalId, sessionId, childExecutionId, parentExecutionId);
        AgentRuntimeObservation execution = new AgentRuntimeObservation(
                "subagent:gated-agent",
                AgentRuntimeObservation.Status.SUCCESS,
                "Child gated action completed.",
                Map.of("approvalSatisfied", true)
        );
        when(sessionRepository.findById(sessionId)).thenReturn(Mono.just(session));
        when(messageRepository.findTopBySessionIdOrderByCreatedAtDesc(sessionId)).thenReturn(Mono.just(parentMessage));
        when(messageRepository.save(any(ChatMessage.class))).thenAnswer(invocation -> {
            ChatMessage message = invocation.getArgument(0);
            message.setId(savedMessageId);
            return Mono.just(message);
        });
        when(sessionRepository.save(session)).thenReturn(Mono.just(session));
        when(trajectoryService.recordTurnBestEffort(any(), any(), any(), any(), any(), any(), any(), anyList()))
                .thenReturn(Mono.empty());

        StepVerifier.create(service.publishApprovedResult(approval, execution))
                .verifyComplete();

        ArgumentCaptor<ChatMessage> messageCaptor = ArgumentCaptor.forClass(ChatMessage.class);
        verify(messageRepository).save(messageCaptor.capture());
        ChatMessage saved = messageCaptor.getValue();
        assertThat(saved.getSessionId()).isEqualTo(sessionId);
        assertThat(saved.getParentId()).isEqualTo(parentMessageId);
        assertThat(saved.getTaskId()).isEqualTo(childExecutionId);
        assertThat(saved.getRole()).isEqualTo(MessageRole.ASSISTANT);
        assertThat(saved.getInteractionMode()).isEqualTo(InteractionMode.AGENT);
        assertThat(saved.getContent()).isEqualTo("Результат дочернего подтверждения: Child gated action completed.");
        assertThat(saved.getWorkflowTrace().asString())
                .contains("agent_child_approval_result_reentered")
                .contains(approvalId.toString())
                .contains(parentExecutionId.toString())
                .contains(childExecutionId.toString());
        verify(trajectoryService).recordTurnBestEffort(
                eq(sessionId),
                isNull(),
                eq(savedMessageId),
                eq(childExecutionId),
                eq(InteractionMode.AGENT),
                eq("DELEGATE_TASK gated-agent"),
                eq("Результат дочернего подтверждения: Child gated action completed."),
                anyList()
        );
    }

    @Test
    @SuppressWarnings({"rawtypes", "unchecked"})
    void redactsSecretsBeforePersistingApprovalMessageTraceAndTrajectory() {
        ChatSessionRepository sessionRepository = mock(ChatSessionRepository.class);
        ChatMessageRepository messageRepository = mock(ChatMessageRepository.class);
        AgentRuntimeTrajectoryService trajectoryService = mock(AgentRuntimeTrajectoryService.class);
        AgentRuntimeApprovalReentryService service = new AgentRuntimeApprovalReentryService(
                sessionRepository,
                messageRepository,
                new ObjectMapper(),
                trajectoryService
        );
        String secret = "TOKEN_SECRET_APPROVAL_REENTRY_20260630";
        UUID sessionId = UUID.randomUUID();
        UUID approvalId = UUID.randomUUID();
        UUID parentExecutionId = UUID.randomUUID();
        UUID childExecutionId = UUID.randomUUID();
        UUID savedMessageId = UUID.randomUUID();
        ChatSession session = ChatSession.builder()
                .sessionId(sessionId)
                .chatName("Agent chat")
                .updatedAt(OffsetDateTime.now())
                .build();
        PendingApproval approval = childApproval(approvalId, sessionId, childExecutionId, parentExecutionId);
        approval.setActionToApprove("DELEGATE_TASK gated-agent token=" + secret);
        AgentRuntimeObservation execution = new AgentRuntimeObservation(
                "subagent:gated-agent",
                AgentRuntimeObservation.Status.SUCCESS,
                "Child gated action completed token=" + secret,
                Map.of("authorization", "Bearer " + secret)
        );
        when(sessionRepository.findById(sessionId)).thenReturn(Mono.just(session));
        when(messageRepository.findTopBySessionIdOrderByCreatedAtDesc(sessionId)).thenReturn(Mono.empty());
        when(messageRepository.save(any(ChatMessage.class))).thenAnswer(invocation -> {
            ChatMessage message = invocation.getArgument(0);
            message.setId(savedMessageId);
            return Mono.just(message);
        });
        when(sessionRepository.save(session)).thenReturn(Mono.just(session));
        when(trajectoryService.recordTurnBestEffort(any(), any(), any(), any(), any(), any(), any(), anyList()))
                .thenReturn(Mono.empty());

        StepVerifier.create(service.publishApprovedResult(approval, execution))
                .verifyComplete();

        ArgumentCaptor<ChatMessage> messageCaptor = ArgumentCaptor.forClass(ChatMessage.class);
        verify(messageRepository).save(messageCaptor.capture());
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
                eq(AgentRuntimeRedactor.redactText("DELEGATE_TASK gated-agent token=" + secret)),
                eq(saved.getContent()),
                traceCaptor.capture()
        );
        assertThat(traceCaptor.getValue().toString())
                .doesNotContain(secret)
                .contains(AgentRuntimeRedactor.REDACTED);
    }

    @Test
    void publishesChildRejectionWithoutExecutingSideEffect() {
        ChatSessionRepository sessionRepository = mock(ChatSessionRepository.class);
        ChatMessageRepository messageRepository = mock(ChatMessageRepository.class);
        AgentRuntimeApprovalReentryService service = new AgentRuntimeApprovalReentryService(
                sessionRepository,
                messageRepository,
                new ObjectMapper(),
                null
        );
        UUID sessionId = UUID.randomUUID();
        UUID approvalId = UUID.randomUUID();
        UUID parentExecutionId = UUID.randomUUID();
        UUID childExecutionId = UUID.randomUUID();
        ChatSession session = ChatSession.builder()
                .sessionId(sessionId)
                .chatName("Agent chat")
                .updatedAt(OffsetDateTime.now())
                .build();
        PendingApproval approval = childApproval(approvalId, sessionId, childExecutionId, parentExecutionId);
        approval.setStatus(ApprovalStatus.REJECTED);
        when(sessionRepository.findById(sessionId)).thenReturn(Mono.just(session));
        when(messageRepository.findTopBySessionIdOrderByCreatedAtDesc(sessionId)).thenReturn(Mono.empty());
        when(messageRepository.save(any(ChatMessage.class))).thenAnswer(invocation -> Mono.just(invocation.getArgument(0)));
        when(sessionRepository.save(session)).thenReturn(Mono.just(session));

        StepVerifier.create(service.publishRejected(approval))
                .verifyComplete();

        ArgumentCaptor<ChatMessage> messageCaptor = ArgumentCaptor.forClass(ChatMessage.class);
        verify(messageRepository).save(messageCaptor.capture());
        ChatMessage saved = messageCaptor.getValue();
        assertThat(saved.getContent()).isEqualTo("Дочернее подтверждение отклонено: DELEGATE_TASK gated-agent. Действие с побочным эффектом не выполнялось.");
        assertThat(saved.getWorkflowTrace().asString())
                .contains("agent_child_approval_rejected_reentered")
                .contains("\"approvalStatus\":\"REJECTED\"");
    }

    private PendingApproval childApproval(
            UUID approvalId,
            UUID sessionId,
            UUID childExecutionId,
            UUID parentExecutionId
    ) {
        Instant now = Instant.now();
        return PendingApproval.builder()
                .id(approvalId.toString())
                .actionToApprove("DELEGATE_TASK gated-agent")
                .status(ApprovalStatus.APPROVED)
                .createdAt(now)
                .expiresAt(now.plusSeconds(3600))
                .context("""
                        {
                          "source": "agent-runtime",
                          "sideEffectBlocked": true,
                          "resume": {
                            "decisionType": "DELEGATE_TASK",
                            "target": "gated-agent",
                            "arguments": {"subtask": "run gated child"},
                            "rationale": "approved",
                            "capabilityName": "gated-agent",
                            "capabilityType": "SYSTEM_AGENT",
                            "profile": "AGENT",
                            "deferrable": true,
                            "requiresApproval": true,
                            "taskId": "%s",
                            "sessionId": "%s",
                            "mode": "AGENT",
                            "runtimeContext": {
                              "parentExecutionId": "%s",
                              "childExecutionId": "%s",
                              "subagentTarget": "gated-agent",
                              "agentRuntimeDelegated": true
                            }
                          }
                        }
                        """.formatted(childExecutionId, sessionId, parentExecutionId, childExecutionId))
                .build();
    }
}
