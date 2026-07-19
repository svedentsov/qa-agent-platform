package com.svedentsov.qa.orchestration.runtime.api;

import com.svedentsov.qa.orchestration.runtime.proposal.AgentRuntimeUpdateProposalService;
import com.svedentsov.qa.orchestration.runtime.proposal.AgentRuntimeUpdateProposalStatus;
import com.svedentsov.qa.orchestration.runtime.proposal.AgentRuntimeUpdateProposal;
import com.svedentsov.qa.orchestration.security.OrchestrationResourceScopeAuthorizer;
import com.svedentsov.qa.shared.exception.AccessDeniedException;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.UUID;

/**
 * HTTP-интерфейс предложений обновления памяти и навыков агентского режима.
 */
@RestController
@RequestMapping("/api/v1/orchestrator/agent-runtime")
@RequiredArgsConstructor
@Tag(name = "Агентский режим", description = "Предложения обновления памяти и навыков агентского режима")
public class AgentRuntimeUpdateProposalController {

    private final AgentRuntimeUpdateProposalService updateProposalService;
    private final OrchestrationResourceScopeAuthorizer scopeAuthorizer;

    @GetMapping("/update-proposals")
    @Operation(summary = "Получить список обезличенных предложений агентского режима по памяти и навыкам")
    public Flux<AgentRuntimeUpdateProposalApiDtos.Proposal> listRuntimeUpdateProposals(
            @RequestParam(required = false) UUID sessionId,
            @RequestParam(defaultValue = "PENDING") AgentRuntimeUpdateProposalStatus status,
            @RequestParam(defaultValue = "50") int limit
    ) {
        return updateProposalService.list(sessionId, status, limit)
                .concatMap(proposal -> requireAccess(proposal)
                        .thenReturn(proposal)
                        .onErrorResume(AccessDeniedException.class, ignored -> Mono.empty()))
                .map(AgentRuntimeUpdateProposalApiDtos.Proposal::from);
    }

    @GetMapping("/update-proposals/{proposalId}")
    @Operation(summary = "Получить обезличенное предложение агентского режима по памяти или навыку")
    public Mono<AgentRuntimeUpdateProposalApiDtos.Proposal> getRuntimeUpdateProposal(@PathVariable UUID proposalId) {
        return updateProposalService.get(proposalId)
                .flatMap(proposal -> requireAccess(proposal).thenReturn(proposal))
                .map(AgentRuntimeUpdateProposalApiDtos.Proposal::from);
    }

    @PostMapping("/update-proposals/{proposalId}/approve")
    @Operation(summary = "Подтвердить ожидающее предложение агентского режима по обновлению памяти или навыка")
    public Mono<AgentRuntimeUpdateProposalApiDtos.Proposal> approveRuntimeUpdateProposal(
            @PathVariable UUID proposalId,
            @RequestBody(required = false) AgentRuntimeUpdateProposalApiDtos.DecisionRequest request
    ) {
        AgentRuntimeApiDecisionInput decision = AgentRuntimeApiDecisionInput.from(request);
        return Mono.deferContextual(contextView -> authorizedProposal(proposalId)
                .then(Mono.defer(() -> updateProposalService.approve(
                        proposalId,
                        decision.actor(contextView),
                        decision.decisionReasonOr("Подтверждено из карточки предложения агентского режима.")
                )))
                .map(AgentRuntimeUpdateProposalApiDtos.Proposal::from));
    }

    @PostMapping("/update-proposals/{proposalId}/reject")
    @Operation(summary = "Отклонить ожидающее предложение агентского режима по обновлению памяти или навыка")
    public Mono<AgentRuntimeUpdateProposalApiDtos.Proposal> rejectRuntimeUpdateProposal(
            @PathVariable UUID proposalId,
            @RequestBody(required = false) AgentRuntimeUpdateProposalApiDtos.DecisionRequest request
    ) {
        AgentRuntimeApiDecisionInput decision = AgentRuntimeApiDecisionInput.from(request);
        return Mono.deferContextual(contextView -> authorizedProposal(proposalId)
                .then(Mono.defer(() -> updateProposalService.reject(
                        proposalId,
                        decision.actor(contextView),
                        decision.decisionReasonOr("Отклонено из карточки предложения агентского режима.")
                )))
                .map(AgentRuntimeUpdateProposalApiDtos.Proposal::from));
    }

    private Mono<Void> requireAccess(AgentRuntimeUpdateProposal proposal) {
        return scopeAuthorizer.verify(proposal.getTenantId(), proposal.getProjectId(), proposal.getSessionId());
    }

    private Mono<AgentRuntimeUpdateProposal> authorizedProposal(UUID proposalId) {
        return updateProposalService.get(proposalId)
                .flatMap(proposal -> requireAccess(proposal).thenReturn(proposal));
    }
}
