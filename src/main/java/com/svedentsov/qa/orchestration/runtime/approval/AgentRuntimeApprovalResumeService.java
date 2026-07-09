package com.svedentsov.qa.orchestration.runtime.approval;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.agent.orchestration.model.PendingApproval;
import com.svedentsov.qa.orchestration.dto.InteractionMode;
import com.svedentsov.qa.orchestration.dto.UniversalRequest;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeApprovalContextPayload;
import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecision;
import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecisionType;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeLogSanitizer;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeObservation;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeState;
import com.svedentsov.qa.orchestration.runtime.execution.CapabilityExecutionEngine;
import com.svedentsov.qa.orchestration.runtime.CapabilityProfile;
import com.svedentsov.qa.orchestration.runtime.capability.AgentCapability;
import com.svedentsov.qa.orchestration.runtime.capability.AgentCapabilityCatalog;
import com.svedentsov.qa.orchestration.runtime.capability.AgentCapabilityType;
import com.svedentsov.qa.orchestration.runtime.capability.CapabilityAvailability;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Исполняет отложенное действие агентской среды после явного подтверждения пользователя.
 *
 * <p>Класс читает persisted approval context, восстанавливает typed decision/state и передает
 * выполнение в {@link CapabilityExecutionEngine}. Он не принимает новые решения планировщика:
 * его задача - безопасно повторить ровно то действие, которое было остановлено approval gate.</p>
 */
@Service
@RequiredArgsConstructor
public class AgentRuntimeApprovalResumeService {

    private final AgentRuntimeApprovalService approvalService;
    private final CapabilityExecutionEngine executionEngine;
    private final AgentRuntimeApprovalReentryService reentryService;
    private final ObjectMapper objectMapper;

    public Mono<AgentRuntimeApprovalDecisionResult> approveAndExecute(UUID approvalId, String approvedBy, String comment) {
        return approvalService.approve(approvalId, approvedBy, comment)
                .flatMap(approval -> executeApproved(approval)
                        .onErrorResume(error -> Mono.just(
                                failureObservation(approval, "Не удалось выполнить действие после подтверждения.", error)
                        ))
                        .flatMap(observation -> reentryService.publishApprovedResult(approval, observation)
                                .thenReturn(AgentRuntimeApprovalDecisionResult.from(approval, observation))));
    }

    public Mono<PendingApproval> rejectAndPublish(UUID approvalId, String rejectedBy, String rejectionReason) {
        return approvalService.reject(approvalId, rejectedBy, rejectionReason)
                .flatMap(approval -> reentryService.publishRejected(approval).thenReturn(approval));
    }

    private Mono<AgentRuntimeObservation> executeApproved(PendingApproval approval) {
        ResumePayload payload;
        try {
            payload = resumePayload(approval);
        } catch (RuntimeException error) {
            return Mono.just(failureObservation(approval, "Контекст возобновления после подтверждения некорректен.", error));
        }
        return executionEngine.executeApproved(payload.decision(), payload.state(), payload.taskId(), approval.getId());
    }

    private ResumePayload resumePayload(PendingApproval approval) {
        AgentRuntimeApprovalResumeContext resumeContext = AgentRuntimeApprovalResumeContext.from(approvalContext(approval));
        AgentRuntimeDecision decision = resumeContext.decision();

        AgentCapability capability = capability(resumeContext, decision);
        CapabilityProfile profile = resumeContext.profile();
        AgentCapabilityCatalog catalog = new AgentCapabilityCatalog(
                0,
                profile,
                Instant.now(),
                List.of(capability),
                List.of(capability)
        );

        UUID taskId = resumeContext.strictUuidValue("taskId");
        UUID sessionId = resumeContext.strictUuidValue("sessionId");
        if (taskId == null && sessionId == null) {
            throw new IllegalArgumentException("Контекст возобновления должен содержать taskId или sessionId.");
        }
        InteractionMode mode = resumeContext.mode();
        UniversalRequest request = new UniversalRequest(
                resumeContext.resumeValue("query"),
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
                mode
        );
        Map<String, Object> contextPayload = AgentRuntimeApprovalResumedContextPayload
                .from(resumeContext, approval)
                .toMap();
        AgentContext agentContext = new AgentContext(
                sessionId == null ? taskId : sessionId,
                resumeContext.resumeValue("traceId"),
                contextPayload
        );
        AgentRuntimeState state = new AgentRuntimeState(request, agentContext, catalog, List.of(), 0);
        return new ResumePayload(decision, state, taskId);
    }

    private AgentCapability capability(
            AgentRuntimeApprovalResumeContext resumeContext,
            AgentRuntimeDecision decision
    ) {
        String capabilityName = AgentRuntimeApprovalContextValues.firstNonBlank(
                resumeContext.value("capabilityName"),
                decision.target()
        );
        AgentCapabilityType type = resumeContext.capabilityTypeOr(capabilityTypeForDecision(decision.type()));
        CapabilityProfile profile = resumeContext.profile();
        return new AgentCapability(
                capabilityName,
                type,
                AgentRuntimeApprovalContextValues.firstNonBlank(resumeContext.resumeValue("description"), "Подтвержденная возможность агентского режима"),
                profile,
                resumeContext.resumeBoolean("coreVisible", true),
                resumeContext.resumeBoolean("deferrable", true),
                resumeContext.resumeBoolean("requiresApproval", true),
                CapabilityAvailability.available(),
                resumeContext.resumeMap("metadata"),
                resumeContext.resumeStringList("tags")
        );
    }

    private AgentCapabilityType capabilityTypeForDecision(AgentRuntimeDecisionType decisionType) {
        return switch (decisionType) {
            case CALL_PIPELINE -> AgentCapabilityType.PIPELINE;
            case CALL_AGENT, DELEGATE_TASK -> AgentCapabilityType.SYSTEM_AGENT;
            default -> AgentCapabilityType.RUNTIME_ACTION;
        };
    }

    private Map<String, Object> approvalContext(PendingApproval approval) {
        try {
            return AgentRuntimeApprovalContextPayload.parse(approval, objectMapper).values();
        } catch (JsonProcessingException error) {
            throw new IllegalArgumentException("Контекст подтверждения не является корректным JSON", error);
        }
    }

    private AgentRuntimeObservation failureObservation(PendingApproval approval, String summary, Throwable error) {
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("approvalId", approval == null ? "" : approval.getId());
        details.put("approvalExecutionFailed", true);
        details.put("errorType", error == null ? "Неизвестный тип ошибки" : error.getClass().getSimpleName());
        details.put("message", AgentRuntimeLogSanitizer.errorSummary(error));
        return new AgentRuntimeObservation(
                approval == null ? "подтверждение" : AgentRuntimeApprovalContextValues.firstNonBlank(approval.getActionToApprove(), "подтверждение"),
                AgentRuntimeObservation.Status.FAILURE,
                summary,
                details
        );
    }

    /**
     * Хранит компактный набор данных Resume Payload, передаваемый внутри контура утверждений agent runtime.
     */
    private record ResumePayload(
            AgentRuntimeDecision decision,
            AgentRuntimeState state,
            UUID taskId
    ) {
    }
}
