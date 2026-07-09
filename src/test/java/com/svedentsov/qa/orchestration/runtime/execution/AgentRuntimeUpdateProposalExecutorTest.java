package com.svedentsov.qa.orchestration.runtime.execution;

import com.svedentsov.qa.orchestration.runtime.CapabilityProfile;

import com.svedentsov.qa.orchestration.runtime.AgentTurnContextBuilder;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeState;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeObservation;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeIsolationEnvelope;

import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecision;

import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.orchestration.dto.InteractionMode;
import com.svedentsov.qa.orchestration.dto.UniversalRequest;
import com.svedentsov.qa.orchestration.runtime.proposal.AgentRuntimeUpdateProposal;
import com.svedentsov.qa.orchestration.runtime.proposal.AgentRuntimeUpdateProposalRequest;
import com.svedentsov.qa.orchestration.runtime.proposal.AgentRuntimeUpdateProposalService;
import com.svedentsov.qa.orchestration.runtime.proposal.AgentRuntimeUpdateProposalStatus;
import com.svedentsov.qa.orchestration.runtime.proposal.AgentRuntimeUpdateProposalType;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AgentRuntimeUpdateProposalExecutorTest {

    @Mock
    private AgentRuntimeUpdateProposalService updateProposalService;

    @Test
    void memoryProposeRejectsTransientPayloadWithoutPersistence() {
        AgentRuntimeUpdateProposalExecutor executor = new AgentRuntimeUpdateProposalExecutor(updateProposalService);
        when(updateProposalService.isTransientMemoryCandidate(any())).thenReturn(true);

        StepVerifier.create(executor.memoryPropose(
                        AgentRuntimeDecision.memoryPropose(Map.of(
                                "summary", "Запомнить временную задачу",
                                "content", "todo только для этого хода"
                        ), "durable memory request"),
                        state(UUID.randomUUID(), null),
                        UUID.randomUUID()
                ))
                .assertNext(observation -> {
                    assertThat(observation.capabilityName()).isEqualTo("MEMORY_PROPOSE");
                    assertThat(observation.status()).isEqualTo(AgentRuntimeObservation.Status.UNSUPPORTED);
                    assertThat(observation.details())
                            .containsEntry("memoryWriteRefused", true)
                            .containsEntry("reason", "transient_todo")
                            .containsEntry("payloadRedacted", true);
                    assertThat(observation.messageContent()).doesNotContain("todo только для этого хода");
                    assertThat(observation.plannerMessageContent()).contains("временные задачи");
                })
                .verifyComplete();

        verify(updateProposalService, never()).create(any(AgentRuntimeUpdateProposalRequest.class));
    }

    @Test
    void skillUpdateProposeCreatesProposalWithLifecycleDetailsAndIsolationEnvelope() {
        AgentRuntimeUpdateProposalExecutor executor = new AgentRuntimeUpdateProposalExecutor(updateProposalService);
        UUID sessionId = UUID.randomUUID();
        UUID taskId = UUID.randomUUID();
        AgentRuntimeIsolationEnvelope envelope = isolationEnvelope(sessionId);
        AgentRuntimeUpdateProposal proposal = proposal(
                UUID.randomUUID(),
                sessionId,
                AgentRuntimeUpdateProposalType.SKILL_UPDATE,
                "skill:api-e2e"
        );
        when(updateProposalService.create(any(AgentRuntimeUpdateProposalRequest.class))).thenReturn(Mono.just(proposal));

        StepVerifier.create(executor.skillUpdatePropose(
                        AgentRuntimeDecision.skillUpdatePropose("skill:api-e2e", Map.of(
                                "summary", "Добавить проверки повторов оплаты",
                                "patch", "новый чек-лист ретраев"
                        ), "полезно повторять в регрессе"),
                        state(sessionId, envelope),
                        taskId
                ))
                .assertNext(observation -> {
                    assertThat(observation.capabilityName()).isEqualTo("SKILL_UPDATE_PROPOSE");
                    assertThat(observation.status()).isEqualTo(AgentRuntimeObservation.Status.SUCCESS);
                    assertThat(observation.details())
                            .containsEntry("proposalId", proposal.getId().toString())
                            .containsEntry("proposalType", AgentRuntimeUpdateProposalType.SKILL_UPDATE.name())
                            .containsEntry("status", AgentRuntimeUpdateProposalStatus.PENDING.name())
                            .containsEntry("targetRef", "skill:api-e2e")
                            .containsEntry("proposalRequired", true)
                            .containsEntry("approvalRequired", true)
                            .containsEntry("directSkillWriteAllowed", false)
                            .containsEntry("payloadRedacted", true);
                    assertThat(observation.messageContent()).doesNotContain("новый чек-лист ретраев");
                    assertThat(observation.plannerMessageContent()).contains(proposal.getId().toString());
                })
                .verifyComplete();

        ArgumentCaptor<AgentRuntimeUpdateProposalRequest> requestCaptor =
                ArgumentCaptor.forClass(AgentRuntimeUpdateProposalRequest.class);
        verify(updateProposalService).create(requestCaptor.capture());
        AgentRuntimeUpdateProposalRequest request = requestCaptor.getValue();
        assertThat(request.proposalType()).isEqualTo(AgentRuntimeUpdateProposalType.SKILL_UPDATE);
        assertThat(request.sessionId()).isEqualTo(sessionId);
        assertThat(request.sourceExecutionId()).isEqualTo(taskId);
        assertThat(request.sourceAgent()).isEqualTo("runtime-planner");
        assertThat(request.targetRef()).isEqualTo("skill:api-e2e");
        assertThat(request.summary()).isEqualTo("Добавить проверки повторов оплаты");
        assertThat(request.rationale()).isEqualTo("полезно повторять в регрессе");
        assertThat(request.payload()).containsEntry("patch", "новый чек-лист ретраев");
        assertThat(request.details())
                .containsEntry("proposalRequired", true)
                .containsEntry("approvalRequired", true)
                .containsEntry("directSkillWriteAllowed", false)
                .containsEntry("targetRef", "skill:api-e2e");
        assertThat(request.isolationEnvelope()).isSameAs(envelope);
    }

    private AgentRuntimeState state(UUID sessionId, AgentRuntimeIsolationEnvelope envelope) {
        UniversalRequest request = new UniversalRequest(
                "runtime proposal test",
                sessionId,
                null,
                null,
                List.of(),
                null,
                null,
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                null,
                InteractionMode.AGENT
        );
        AgentContext context = envelope == null
                ? new AgentContext(Map.of())
                : new AgentContext(Map.of(AgentTurnContextBuilder.ISOLATION_ENVELOPE_KEY, envelope));
        return new AgentRuntimeState(request, context, null, List.of(), 0);
    }

    private AgentRuntimeIsolationEnvelope isolationEnvelope(UUID sessionId) {
        String projectId = UUID.randomUUID().toString();
        return new AgentRuntimeIsolationEnvelope(
                sessionId,
                "qa-user",
                "user-1",
                List.of("QA"),
                List.of("runtime:update"),
                "tenant-a",
                projectId,
                List.of("tenant-a"),
                List.of(projectId),
                InteractionMode.AGENT,
                CapabilityProfile.CHAT,
                "test"
        );
    }

    private AgentRuntimeUpdateProposal proposal(
            UUID id,
            UUID sessionId,
            AgentRuntimeUpdateProposalType type,
            String targetRef
    ) {
        AgentRuntimeUpdateProposal proposal = new AgentRuntimeUpdateProposal();
        proposal.setId(id);
        proposal.setSessionId(sessionId);
        proposal.setProposalType(type.name());
        proposal.setStatus(AgentRuntimeUpdateProposalStatus.PENDING.name());
        proposal.setTargetRef(targetRef);
        return proposal;
    }
}
