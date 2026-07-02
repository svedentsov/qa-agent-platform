package com.svedentsov.qa.orchestration.runtime.proposal;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeRedactor;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Answers;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.r2dbc.core.R2dbcEntityTemplate;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AgentRuntimeUpdateProposalServiceTest {

    private final AgentRuntimeUpdateProposalService service = new AgentRuntimeUpdateProposalService(null, null, null);

    @Mock(answer = Answers.RETURNS_DEEP_STUBS)
    private R2dbcEntityTemplate entityTemplate;

    @Mock
    private AgentRuntimeUpdateProposalRepository repository;

    @Test
    void detectsTransientTodoMemoryCandidate() {
        assertThat(service.isTransientMemoryCandidate(Map.of(
                "content", "TODO for this turn: inspect failed draft",
                "transient", true
        ))).isTrue();
    }

    @Test
    void keepsDurablePreferenceAsMemoryCandidate() {
        assertThat(service.isTransientMemoryCandidate(Map.of(
                "summary", "User prefers concise QA reports",
                "content", "User prefers concise QA reports by default"
        ))).isFalse();
    }

    @Test
    void detectsRussianTemporaryMemoryCandidate() {
        assertThat(service.isTransientMemoryCandidate(Map.of(
                "content", "Временно запомни TODO только в этом диалоге"
        ))).isTrue();
    }

    @Test
    void redactsSecretsBeforePersistingProposalPayloadAndDetailsJson() {
        String secret = "TOKEN_SECRET_PROPOSAL_SERVICE_20260630";
        AgentRuntimeUpdateProposalService persistenceService = new AgentRuntimeUpdateProposalService(
                null,
                entityTemplate,
                new ObjectMapper()
        );
        when(entityTemplate.insert(AgentRuntimeUpdateProposal.class).using(any(AgentRuntimeUpdateProposal.class)))
                .thenAnswer(invocation -> Mono.just(invocation.getArgument(0)));

        AgentRuntimeUpdateProposalRequest request = new AgentRuntimeUpdateProposalRequest(
                AgentRuntimeUpdateProposalType.SKILL_UPDATE,
                UUID.randomUUID(),
                UUID.randomUUID(),
                "runtime-agent",
                "skill:qa-review",
                "Обновить навык ревью",
                "Нужно сохранить безопасный diff",
                Map.of(
                        "summary", "Patch includes token=" + secret,
                        "apiKey", secret,
                        "nested", Map.of("authorization", "Bearer " + secret),
                        "tokens", 123
                ),
                Map.of(
                        "events", List.of("Authorization: Bearer " + secret),
                        "password", secret
                ),
                null
        );

        StepVerifier.create(persistenceService.create(request))
                .assertNext(proposal -> {
                    assertThat(proposal.getPayloadJson())
                            .doesNotContain(secret)
                            .contains(AgentRuntimeRedactor.REDACTED)
                            .contains("\"tokens\":123");
                    assertThat(proposal.getDetailsJson())
                            .doesNotContain(secret)
                            .contains(AgentRuntimeRedactor.REDACTED);
                })
                .verifyComplete();
    }

    @Test
    void returnsReactiveValidationErrorFromRequestBoundary() {
        AgentRuntimeUpdateProposalRequest request = new AgentRuntimeUpdateProposalRequest(
                AgentRuntimeUpdateProposalType.MEMORY_UPDATE,
                UUID.randomUUID(),
                UUID.randomUUID(),
                "runtime-agent",
                "memory:user-preference",
                " ",
                null,
                Map.of(),
                Map.of(),
                null
        );

        StepVerifier.create(service.create(request))
                .expectErrorSatisfies(error -> assertThat(error)
                        .isInstanceOf(IllegalArgumentException.class)
                        .hasMessage("Нужно указать сводку предложения"))
                .verify();
    }

    @Test
    void redactsDecisionActorAndReasonBeforePersistingProposalDecision() {
        String secret = "TOKEN_SECRET_PROPOSAL_DECISION_20260630";
        UUID proposalId = UUID.randomUUID();
        AgentRuntimeUpdateProposal proposal = new AgentRuntimeUpdateProposal();
        proposal.setId(proposalId);
        proposal.setStatus(AgentRuntimeUpdateProposalStatus.PENDING.name());
        AgentRuntimeUpdateProposalService persistenceService = new AgentRuntimeUpdateProposalService(
                repository,
                null,
                new ObjectMapper()
        );
        when(repository.findById(proposalId)).thenReturn(Mono.just(proposal));
        when(repository.save(any(AgentRuntimeUpdateProposal.class)))
                .thenAnswer(invocation -> Mono.just(invocation.getArgument(0)));

        StepVerifier.create(persistenceService.approve(
                        proposalId,
                        "reviewer token=" + secret,
                        "Authorization: Bearer " + secret
                ))
                .assertNext(saved -> {
                    assertThat(saved.getStatus()).isEqualTo(AgentRuntimeUpdateProposalStatus.APPROVED.name());
                    assertThat(saved.getDecidedBy())
                            .doesNotContain(secret)
                            .contains(AgentRuntimeRedactor.REDACTED);
                    assertThat(saved.getDecisionReason())
                            .doesNotContain(secret)
                            .contains(AgentRuntimeRedactor.REDACTED);
                })
                .verifyComplete();
    }
}
