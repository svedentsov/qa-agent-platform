package com.svedentsov.qa.orchestration.runtime.api;

import com.svedentsov.qa.agent.orchestration.model.PendingApproval;
import com.svedentsov.qa.orchestration.runtime.approval.AgentRuntimeApprovalDecisionResult;
import com.svedentsov.qa.orchestration.runtime.approval.AgentRuntimeApprovalResumeService;
import com.svedentsov.qa.orchestration.runtime.approval.AgentRuntimeApprovalService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Mono;

import java.util.UUID;

/**
 * HTTP-интерфейс карточек подтверждения агентского режима.
 */
@RestController
@RequestMapping("/api/v1/orchestrator/agent-runtime")
@RequiredArgsConstructor
@Tag(name = "Агентский режим", description = "Подтверждение и отклонение карточек подтверждения агентского режима")
public class AgentRuntimeApprovalController {

    private final AgentRuntimeApprovalService approvalService;
    private final AgentRuntimeApprovalResumeService approvalResumeService;

    @GetMapping("/approvals/{approvalId}")
    @Operation(summary = "Получить сохраненный контроль побочного эффекта агентского режима")
    public Mono<PendingApproval> getRuntimeApproval(@PathVariable UUID approvalId) {
        return approvalService.get(approvalId);
    }

    @PostMapping("/approvals/{approvalId}/approve")
    @Operation(summary = "Подтвердить сохраненный контроль действия с побочным эффектом в агентском режиме")
    public Mono<AgentRuntimeApprovalDecisionResult> approveRuntimeApproval(
            @PathVariable UUID approvalId,
            @RequestBody(required = false) AgentRuntimeApprovalDecisionRequest request
    ) {
        AgentRuntimeApiDecisionInput decision = AgentRuntimeApiDecisionInput.from(request);
        return Mono.deferContextual(contextView ->
                approvalResumeService.approveAndExecute(approvalId, decision.actor(contextView), decision.comment()));
    }

    @PostMapping("/approvals/{approvalId}/reject")
    @Operation(summary = "Отклонить сохраненный контроль действия с побочным эффектом в агентском режиме")
    public Mono<PendingApproval> rejectRuntimeApproval(
            @PathVariable UUID approvalId,
            @RequestBody(required = false) AgentRuntimeApprovalDecisionRequest request
    ) {
        AgentRuntimeApiDecisionInput decision = AgentRuntimeApiDecisionInput.from(request);
        return Mono.deferContextual(contextView ->
                approvalResumeService.rejectAndPublish(
                        approvalId,
                        decision.actor(contextView),
                        decision.rejectionReasonOr("Отклонено из карточки подтверждения агентского режима.")
                ));
    }
}
