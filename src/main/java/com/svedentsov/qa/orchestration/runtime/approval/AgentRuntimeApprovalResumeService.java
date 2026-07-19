package com.svedentsov.qa.orchestration.runtime.approval;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.agent.orchestration.model.PendingApproval;
import com.svedentsov.qa.orchestration.dto.InteractionMode;
import com.svedentsov.qa.orchestration.dto.UniversalRequest;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeApprovalContextPayload;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeCorrelationIds;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeCorrelationSnapshot;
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
import com.svedentsov.qa.orchestration.runtime.execution.AgentRuntimeAuthorizationGuard;
import com.svedentsov.qa.orchestration.runtime.contextpacket.AgentContextPacket;
import com.svedentsov.qa.orchestration.runtime.contextpacket.AgentContextPacketException;
import com.svedentsov.qa.orchestration.runtime.contextpacket.AgentContextPacketFailureCode;
import com.svedentsov.qa.orchestration.runtime.contextpacket.AgentContextPacketService;
import com.svedentsov.qa.shared.security.RequestIdentity;
import com.svedentsov.qa.shared.exception.AccessDeniedException;
import com.svedentsov.qa.agent.orchestration.security.WorkflowAclGrant;
import com.svedentsov.qa.agent.orchestration.security.WorkflowAclGrantResolver;
import com.svedentsov.qa.agent.orchestration.security.WorkflowSecurityContext;
import com.svedentsov.qa.orchestration.runtime.mode.AgentRuntimeModeFingerprintService;
import com.svedentsov.qa.orchestration.runtime.mode.AgentRuntimeModeRegistry;
import com.svedentsov.qa.orchestration.runtime.mode.AgentRuntimeModeSpec;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeIsolationEnvelope;
import com.svedentsov.qa.orchestration.runtime.AgentTurnContextBuilder;
import com.svedentsov.qa.orchestration.runtime.admission.RuntimeAdmissionExecutionGuard;
import com.svedentsov.qa.orchestration.runtime.admission.RuntimeAdmissionRequest;
import com.svedentsov.qa.orchestration.runtime.admission.RuntimeWorkClass;
import com.svedentsov.qa.orchestration.determinism.OrchestrationIdSource;
import com.svedentsov.qa.orchestration.determinism.OrchestrationTimeSource;
import com.svedentsov.qa.orchestration.determinism.SystemOrchestrationIdSource;
import com.svedentsov.qa.orchestration.determinism.SystemOrchestrationTimeSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.lang.Nullable;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;
import reactor.util.context.ContextView;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * Исполняет отложенное действие агентской среды после явного подтверждения пользователя.
 *
 * <p>Класс читает persisted approval context, восстанавливает typed decision/state и передает
 * выполнение в {@link CapabilityExecutionEngine}. Он не принимает новые решения планировщика:
 * его задача - безопасно повторить ровно то действие, которое было остановлено approval gate.</p>
 */
@Service
public class AgentRuntimeApprovalResumeService {

    private final AgentRuntimeApprovalService approvalService;
    private final CapabilityExecutionEngine executionEngine;
    private final AgentRuntimeApprovalReentryService reentryService;
    private final ObjectMapper objectMapper;
    private final AgentContextPacketService contextPacketService;
    @Nullable
    private final AgentRuntimeApprovalTerminalizationService terminalizationService;
    @Nullable
    private RuntimeAdmissionExecutionGuard admissionGuard;
    private final OrchestrationTimeSource timeSource;
    private final OrchestrationIdSource idSource;
    private final String approvalOwnerId;
    @Nullable
    private WorkflowAclGrantResolver workflowAclGrantResolver;
    @Nullable
    private AgentRuntimeAuthorizationGuard authorizationGuard;
    @Nullable
    private AgentRuntimeModeRegistry runtimeModeRegistry;
    @Nullable
    private AgentRuntimeModeFingerprintService runtimeModeFingerprintService;

    public AgentRuntimeApprovalResumeService(
            AgentRuntimeApprovalService approvalService,
            CapabilityExecutionEngine executionEngine,
            AgentRuntimeApprovalReentryService reentryService,
            ObjectMapper objectMapper,
            AgentContextPacketService contextPacketService,
            AgentRuntimeApprovalTerminalizationService terminalizationService
    ) {
        this(
                approvalService,
                executionEngine,
                reentryService,
                objectMapper,
                contextPacketService,
                terminalizationService,
                new SystemOrchestrationTimeSource(),
                new SystemOrchestrationIdSource());
    }

    private AgentRuntimeApprovalResumeService(
            AgentRuntimeApprovalService approvalService,
            CapabilityExecutionEngine executionEngine,
            AgentRuntimeApprovalReentryService reentryService,
            ObjectMapper objectMapper,
            AgentContextPacketService contextPacketService,
            AgentRuntimeApprovalTerminalizationService terminalizationService,
            OrchestrationTimeSource timeSource,
            OrchestrationIdSource idSource
    ) {
        this.approvalService = approvalService;
        this.executionEngine = executionEngine;
        this.reentryService = reentryService;
        this.objectMapper = objectMapper;
        this.contextPacketService = Objects.requireNonNull(contextPacketService, "contextPacketService");
        this.terminalizationService = terminalizationService;
        this.timeSource = Objects.requireNonNull(timeSource, "timeSource");
        this.idSource = Objects.requireNonNull(idSource, "idSource");
        this.approvalOwnerId = "approval-resume:"
                + this.idSource.next("agent-runtime-approval-resume-owner");
    }

    @Autowired
    public AgentRuntimeApprovalResumeService(
            AgentRuntimeApprovalService approvalService,
            CapabilityExecutionEngine executionEngine,
            AgentRuntimeApprovalReentryService reentryService,
            ObjectMapper objectMapper,
            AgentContextPacketService contextPacketService,
            AgentRuntimeApprovalTerminalizationService terminalizationService,
            WorkflowAclGrantResolver workflowAclGrantResolver,
            AgentRuntimeAuthorizationGuard authorizationGuard,
            AgentRuntimeModeRegistry runtimeModeRegistry,
            AgentRuntimeModeFingerprintService runtimeModeFingerprintService,
            RuntimeAdmissionExecutionGuard admissionGuard,
            OrchestrationTimeSource timeSource,
            OrchestrationIdSource idSource
    ) {
        this(
                approvalService,
                executionEngine,
                reentryService,
                objectMapper,
                contextPacketService,
                terminalizationService,
                timeSource,
                idSource
        );
        this.workflowAclGrantResolver = workflowAclGrantResolver;
        this.authorizationGuard = authorizationGuard;
        this.runtimeModeRegistry = runtimeModeRegistry;
        this.runtimeModeFingerprintService = runtimeModeFingerprintService;
        this.admissionGuard = admissionGuard;
    }

    public Mono<AgentRuntimeApprovalDecisionResult> approveAndExecute(UUID approvalId, String approvedBy, String comment) {
        Mono<Void> accepted = admissionGuard == null
                ? Mono.empty()
                : admissionGuard.acceptControl(RuntimeWorkClass.APPROVE);
        return accepted.then(Mono.defer(() -> approveAndExecuteInternal(approvalId, approvedBy, comment)));
    }

    public Mono<PendingApproval> readForCurrentReviewer(UUID approvalId) {
        return Mono.deferContextual(contextView -> {
            RequestIdentity reviewer = currentIdentity(contextView);
            WorkflowAclGrant reviewerGrant = workflowAclGrantResolver == null
                    ? WorkflowAclGrant.empty()
                    : workflowAclGrantResolver.resolve(reviewer);
            return approvalService.get(approvalId)
                    .doOnNext(approval -> requireReviewer(approval, reviewer, reviewerGrant));
        });
    }

    private Mono<AgentRuntimeApprovalDecisionResult> approveAndExecuteInternal(
            UUID approvalId,
            String approvedBy,
            String comment
    ) {
        return Mono.deferContextual(contextView -> validatePendingResume(
                        approvalId,
                        currentIdentity(contextView)
                )
                .flatMap(validated -> {
                    Mono<ApprovedExecution> execution = approvedExecution(
                            approvalId,
                            approvedBy,
                            comment,
                            validated);
                    if (admissionGuard == null) {
                        return execution.flatMap(this::terminalizeAndPublish);
                    }
                    return admissionGuard.execute(
                                    approvalAdmissionRequest(approvalId, validated),
                                    ignored -> execution,
                                    (lease, signal) -> terminalizeAdmissionSignal(validated, lease, signal))
                            .flatMap(this::publishApprovedExecution);
                }));
    }

    private Mono<ApprovedExecution> approvedExecution(
            UUID approvalId,
            String approvedBy,
            String comment,
            ValidatedResume validated
    ) {
        return approvalService.approveRuntimeExactContext(
                        approvalId,
                        approvedBy,
                        comment,
                        validated.persistedContext())
                .flatMap(approval -> Mono.defer(() -> executeApproved(
                                approval,
                                resumePayload(approval, validated)))
                        .onErrorResume(error -> Mono.just(failureObservation(
                                approval,
                                "Не удалось выполнить действие после подтверждения.",
                                error)))
                        .map(observation -> new ApprovedExecution(approval, observation)));
    }

    private Mono<AgentRuntimeApprovalDecisionResult> terminalizeAndPublish(ApprovedExecution execution) {
        return terminalizeApproved(execution.approval(), execution.observation())
                .then(publishApprovedExecution(execution));
    }

    private Mono<AgentRuntimeApprovalDecisionResult> publishApprovedExecution(ApprovedExecution execution) {
        return reentryService.publishApprovedResult(execution.approval(), execution.observation())
                .thenReturn(AgentRuntimeApprovalDecisionResult.from(
                        execution.approval(),
                        execution.observation()));
    }

    private Mono<Void> terminalizeAdmissionSignal(
            ValidatedResume validated,
            com.svedentsov.qa.orchestration.runtime.admission.RuntimeAdmissionLease lease,
            RuntimeAdmissionExecutionGuard.TerminalSignal<ApprovedExecution> signal
    ) {
        if (terminalizationService == null) {
            return Mono.error(new IllegalStateException(
                    "Approval admission requires durable terminalization"));
        }
        if (signal.kind() == RuntimeAdmissionExecutionGuard.TerminalSignal.Kind.VALUE) {
            ApprovedExecution execution = signal.value();
            return terminalizationService.terminalizeApproved(
                    execution.approval(),
                    execution.observation());
        }
        if (signal.isCancellation()) {
            return terminalizationService.acknowledgeCancellation(validated.taskId());
        }
        return admissionGuard.releaseTerminal(lease);
    }

    private RuntimeAdmissionRequest approvalAdmissionRequest(
            UUID approvalId,
            ValidatedResume validated
    ) {
        UUID workId = validated.taskId() == null ? approvalId : validated.taskId();
        return new RuntimeAdmissionRequest(
                workId,
                validated.sessionId(),
                validated.tenantId(),
                validated.principalId(),
                RuntimeWorkClass.INTERACTIVE,
                approvalOwnerId);
    }

    public Mono<PendingApproval> rejectAndPublish(UUID approvalId, String rejectedBy, String rejectionReason) {
        Mono<Void> accepted = admissionGuard == null
                ? Mono.empty()
                : admissionGuard.acceptControl(RuntimeWorkClass.CANCEL);
        return accepted.then(Mono.deferContextual(contextView -> {
            RequestIdentity reviewer = currentIdentity(contextView);
            WorkflowAclGrant reviewerGrant = workflowAclGrantResolver == null
                    ? WorkflowAclGrant.empty()
                    : workflowAclGrantResolver.resolve(reviewer);
            return approvalService.readPendingRuntimeApproval(approvalId)
                    .doOnNext(approval -> requireReviewer(approval, reviewer, reviewerGrant))
                    .flatMap(pending -> {
                        Mono<PendingApproval> rejection = approvalService.reject(
                                approvalId,
                                rejectedBy,
                                rejectionReason);
                        if (admissionGuard == null) {
                            return rejection.flatMap(approval -> terminalizeRejected(approval)
                                    .then(reentryService.publishRejected(approval))
                                    .thenReturn(approval));
                        }
                        RejectionCoordinates coordinates = rejectionCoordinates(pending, reviewer);
                        return admissionGuard.execute(
                                        coordinates.request(approvalId, approvalOwnerId),
                                        ignored -> rejection,
                                        (lease, signal) -> terminalizeRejectionSignal(
                                                coordinates,
                                                lease,
                                                signal))
                                .flatMap(approval -> reentryService.publishRejected(approval)
                                        .thenReturn(approval));
                    });
        }));
    }

    private Mono<Void> terminalizeRejectionSignal(
            RejectionCoordinates coordinates,
            com.svedentsov.qa.orchestration.runtime.admission.RuntimeAdmissionLease lease,
            RuntimeAdmissionExecutionGuard.TerminalSignal<PendingApproval> signal
    ) {
        if (signal.kind() == RuntimeAdmissionExecutionGuard.TerminalSignal.Kind.VALUE) {
            if (terminalizationService == null) {
                return Mono.error(new IllegalStateException(
                        "Approval rejection requires durable terminalization"));
            }
            return terminalizationService.terminalizeRejected(signal.value());
        }
        if (signal.isCancellation() && terminalizationService != null) {
            return terminalizationService.acknowledgeCancellation(coordinates.taskId());
        }
        return admissionGuard.releaseTerminal(lease);
    }

    private RejectionCoordinates rejectionCoordinates(
            PendingApproval pending,
            RequestIdentity reviewer
    ) {
        AgentRuntimeApprovalResumeContext resume = AgentRuntimeApprovalResumeContext.from(
                approvalContext(pending));
        UUID taskId = resume.strictUuidValue("taskId");
        UUID sessionId = resume.strictUuidValue("sessionId");
        String tenantId = reviewer != null && reviewer.trustedForWorkflow()
                ? reviewer.tenantIds().stream().findFirst().orElse(null)
                : null;
        String principalId = reviewer != null && reviewer.trustedForWorkflow()
                ? reviewer.userId()
                : null;
        return new RejectionCoordinates(taskId, sessionId, tenantId, principalId);
    }

    private Mono<AgentRuntimeObservation> executeApproved(PendingApproval approval, ResumePayload payload) {
        return executionEngine.executeApproved(payload.decision(), payload.state(), payload.taskId(), approval.getId());
    }

    private Mono<Void> terminalizeApproved(
            PendingApproval approval,
            AgentRuntimeObservation observation
    ) {
        return terminalizationService == null
                ? Mono.empty()
                : terminalizationService.terminalizeApproved(approval, observation);
    }

    private Mono<Void> terminalizeRejected(PendingApproval approval) {
        return terminalizationService == null
                ? Mono.empty()
                : terminalizationService.terminalizeRejected(approval);
    }

    private Mono<ValidatedResume> validatePendingResume(
            UUID approvalId,
            @Nullable RequestIdentity currentIdentity
    ) {
        return approvalService.readPendingRuntimeApproval(approvalId)
                .map(approval -> validateResume(approval, currentIdentity))
                .flatMap(validated -> {
                    if (!contextPacketService.enabled()) {
                        return Mono.error(new AgentContextPacketException(
                                AgentContextPacketFailureCode.CONTEXT_PACKET_KEY_NOT_CONFIGURED,
                                "Persisted approval resume requires signed ContextPacket support"
                        ));
                    }
                    return contextPacketService.claimApproval(
                                    validated.contextPacket(),
                                    approvalId,
                                    validated.taskId(),
                                    "APPROVE:" + validated.contextPacket().decisionDigest()
                            )
                            .thenReturn(validated);
                });
    }

    private ValidatedResume validateResume(
            PendingApproval approval,
            @Nullable RequestIdentity currentIdentity
    ) {
        String persistedContext = approval == null ? null : approval.getContext();
        if (persistedContext == null) {
            throw new IllegalArgumentException("Persisted approval context is required.");
        }
        Map<String, Object> persistedApprovalContext = approvalContext(approval);
        AgentRuntimeApprovalResumeContext resumeContext = AgentRuntimeApprovalResumeContext.from(persistedApprovalContext);
        WorkflowAclGrant reviewerGrant = workflowAclGrantResolver == null
                ? WorkflowAclGrant.empty()
                : workflowAclGrantResolver.resolve(currentIdentity);
        requireReviewer(approval, currentIdentity, reviewerGrant);
        InteractionMode persistedMode = resumeContext.strictAgentMode();
        AgentRuntimeDecision decision = resumeContext.decision();

        AgentCapability capability = capability(resumeContext, decision);
        CapabilityProfile profile = resumeContext.profile();
        AgentRuntimeModeSpec runtimeMode = resolveRuntimeMode(resumeContext, profile);
        AgentCapabilityCatalog catalog = new AgentCapabilityCatalog(
                0,
                profile,
                timeSource.now(),
                List.of(capability),
                List.of(capability),
                null,
                runtimeMode
        );

        UUID taskId = resumeContext.strictUuidValue("taskId");
        UUID sessionId = resumeContext.strictUuidValue("sessionId");
        if (taskId == null && sessionId == null) {
            throw new IllegalArgumentException("Контекст возобновления должен содержать taskId или sessionId.");
        }
        String modelName = resumeContext.resumeValue("modelName");
        String approvalCheckpointDigest = contextPacketService.approvalCheckpointDigest(persistedApprovalContext);
        AgentContextPacket verifiedPacket = contextPacketService.verifyApproval(
                        persistedApprovalContext.get(AgentContextPacketService.CONTEXT_KEY),
                        decision,
                        taskId,
                        sessionId,
                        modelName,
                        approvalCheckpointDigest,
                        UUID.fromString(approval.getId())
                );
        AgentRuntimeApprovalExecutionPrincipal executionPrincipal =
                AgentRuntimeApprovalExecutionPrincipal.from(
                        resumeContext.resumeMap("runtimeContext")
                                .get(AgentRuntimeApprovalExecutionPrincipal.CONTEXT_KEY)
                                instanceof Map<?, ?> raw
                                ? raw.entrySet().stream().collect(java.util.stream.Collectors.toMap(
                                        entry -> String.valueOf(entry.getKey()),
                                        Map.Entry::getValue,
                                        (left, right) -> right,
                                        LinkedHashMap::new
                                ))
                                : Map.of()
                );
        if (workflowAclGrantResolver != null && !executionPrincipal.present()) {
            throw new AccessDeniedException("Approval is missing its original execution principal.");
        }
        RequestIdentity executionIdentity = executionPrincipal.present()
                ? executionPrincipal.identity()
                : currentIdentity;
        WorkflowAclGrant executionGrant = executionPrincipal.present()
                ? executionPrincipal.effectiveGrant(workflowAclGrantResolver)
                : reviewerGrant;
        RequestIdentity effectiveExecutionIdentity = executionPrincipal.present()
                ? executionPrincipal.effectiveIdentity(executionGrant)
                : executionIdentity;
        contextPacketService.verifyCurrentAcl(verifiedPacket, executionIdentity, executionGrant);
        AgentRuntimeCorrelationSnapshot correlationSnapshot = AgentRuntimeCorrelationSnapshot.fromPersistedMap(
                resumeContext.resumeMap("runtimeCorrelation")
        );
        AgentRuntimeCorrelationIds correlationIds = correlationSnapshot == null
                ? null
                : correlationSnapshot.toCorrelationIds();
        if (correlationIds != null) {
            if (!correlationIds.taskId().equals(taskId) || !correlationIds.sessionId().equals(sessionId)) {
                throw new IllegalArgumentException("Persisted approval correlation does not match task/session coordinates.");
            }
        }
        Map<String, Object> contextPayload = AgentRuntimeApprovalResumedContextPayload
                .from(resumeContext, approval)
                .toMap();
        contextPayload = WorkflowSecurityContext.applyAuthoritativeIdentity(
                contextPayload,
                executionIdentity,
                executionGrant
        );
        contextPayload = new LinkedHashMap<>(contextPayload);
        contextPayload.put("mode", persistedMode.name());
        UniversalRequest isolationRequest = new UniversalRequest(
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
                modelName,
                persistedMode
        );
        contextPayload.put(
                AgentTurnContextBuilder.ISOLATION_ENVELOPE_KEY,
                AgentRuntimeIsolationEnvelope.from(isolationRequest, effectiveExecutionIdentity)
        );
        contextPayload = contextPacketService.attachToApprovalResumePayload(contextPayload, verifiedPacket);
        if (correlationIds != null) {
            contextPayload = new LinkedHashMap<>(contextPayload);
            contextPayload.put(AgentRuntimeCorrelationIds.CONTEXT_KEY, correlationIds);
        }
        authorizeCurrentTarget(
                decision,
                capability,
                contextPayload,
                sessionId,
                resumeContext.resumeValue("traceId")
        );
        preflightApprovedDecision(
                decision,
                catalog,
                taskId,
                sessionId,
                correlationIds,
                resumeContext,
                contextPayload,
                persistedMode,
                modelName
        );
        return new ValidatedResume(
                approval,
                resumeContext,
                decision,
                catalog,
                taskId,
                sessionId,
                correlationIds,
                modelName,
                contextPayload,
                persistedContext,
                effectiveExecutionIdentity == null
                        ? null
                        : effectiveExecutionIdentity.tenantIds().stream().findFirst().orElse(null),
                effectiveExecutionIdentity == null ? null : effectiveExecutionIdentity.userId(),
                verifiedPacket
        );
    }

    private void preflightApprovedDecision(
            AgentRuntimeDecision decision,
            AgentCapabilityCatalog catalog,
            UUID taskId,
            UUID sessionId,
            @Nullable AgentRuntimeCorrelationIds correlationIds,
            AgentRuntimeApprovalResumeContext resumeContext,
            Map<String, Object> contextPayload,
            InteractionMode mode,
            String modelName
    ) {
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
                modelName,
                mode
        );
        AgentContext context = new AgentContext(
                correlationIds == null ? sessionId == null ? taskId : sessionId : correlationIds.sessionId(),
                resumeContext.resumeValue("traceId"),
                contextPayload
        );
        AgentRuntimeState state = new AgentRuntimeState(request, context, catalog, List.of(), 0);
        executionEngine.preflightApproved(decision, state).ifPresent(failure -> {
            throw new AccessDeniedException(failure.summary());
        });
    }

    private void requireReviewer(
            PendingApproval approval,
            @Nullable RequestIdentity reviewer,
            WorkflowAclGrant reviewerGrant
    ) {
        if (workflowAclGrantResolver == null) {
            return;
        }
        if (reviewer == null || (!hasText(reviewer.userId()) && !hasText(reviewer.username()))) {
            throw new AccessDeniedException("Authenticated approval reviewer is required.");
        }
        boolean canReview = reviewerGrant.permissions().stream()
                .anyMatch("AGENT_RUNTIME_APPROVAL_REVIEW"::equalsIgnoreCase);
        if (!canReview) {
            throw new AccessDeniedException("Current principal is not allowed to review agent-runtime approvals.");
        }
        String assigned = approval == null ? null : approval.getApprover();
        if (hasText(assigned)
                && !assigned.equalsIgnoreCase(Objects.toString(reviewer.userId(), ""))
                && !assigned.equalsIgnoreCase(Objects.toString(reviewer.username(), ""))) {
            throw new AccessDeniedException("Approval requires assigned reviewer " + assigned + ".");
        }
    }

    private AgentRuntimeModeSpec resolveRuntimeMode(
            AgentRuntimeApprovalResumeContext resumeContext,
            CapabilityProfile profile
    ) {
        if (runtimeModeRegistry == null || runtimeModeFingerprintService == null) {
            return null;
        }
        Map<String, Object> runtimeContext = resumeContext.resumeMap("runtimeContext");
        String modeId = AgentRuntimeApprovalContextValues.stringValue(
                runtimeContext.get(com.svedentsov.qa.orchestration.runtime.AgentTurnContextBuilder.RUNTIME_MODE_ID_KEY)
        );
        String persistedFingerprint = AgentRuntimeApprovalContextValues.stringValue(
                runtimeContext.get(com.svedentsov.qa.orchestration.runtime.AgentTurnContextBuilder.RUNTIME_MODE_FINGERPRINT_KEY)
        );
        if (modeId == null || persistedFingerprint == null) {
            throw new IllegalArgumentException("Approval resume is missing its server-owned runtime-mode binding.");
        }
        AgentRuntimeModeSpec mode = runtimeModeRegistry.required(modeId);
        String currentFingerprint = runtimeModeFingerprintService.fingerprint(mode);
        if (!MessageDigest.isEqual(
                persistedFingerprint.getBytes(StandardCharsets.US_ASCII),
                currentFingerprint.getBytes(StandardCharsets.US_ASCII)
        ) || mode.compatibilityProfile() != profile) {
            throw new IllegalArgumentException("Approval runtime-mode policy changed after the checkpoint was created.");
        }
        return mode;
    }

    private void authorizeCurrentTarget(
            AgentRuntimeDecision decision,
            AgentCapability checkpointCapability,
            Map<String, Object> contextPayload,
            UUID sessionId,
            String traceId
    ) {
        if (authorizationGuard == null || decision == null || decision.type() == null) {
            return;
        }
        AgentContext executionContext = new AgentContext(sessionId, traceId, contextPayload);
        java.util.Optional<String> denied = switch (decision.type()) {
            case CALL_AGENT, DELEGATE_TASK -> authorizationGuard.denyAgent(
                    decision.target(),
                    executionContext,
                    checkpointCapability
            );
            case CALL_PIPELINE -> authorizationGuard.denyPipeline(
                    decision.target(),
                    executionContext,
                    checkpointCapability
            );
            default -> java.util.Optional.empty();
        };
        denied.ifPresent(reason -> {
            throw new AccessDeniedException(reason);
        });
    }

    private ResumePayload resumePayload(PendingApproval approval, ValidatedResume validated) {
        InteractionMode mode = validated.resumeContext().mode();
        UniversalRequest request = new UniversalRequest(
                validated.resumeContext().resumeValue("query"),
                validated.sessionId(),
                null,
                null,
                List.of(),
                null,
                null,
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                validated.modelName(),
                mode
        );
        Map<String, Object> contextPayload = AgentRuntimeApprovalResumedContextPayload
                .withApprovalDecision(validated.contextPayload(), approval);
        AgentRuntimeCorrelationIds correlationIds = validated.correlationIds();
        AgentContext agentContext = new AgentContext(
                correlationIds == null
                        ? validated.sessionId() == null ? validated.taskId() : validated.sessionId()
                        : correlationIds.sessionId(),
                validated.resumeContext().resumeValue("traceId"),
                contextPayload
        );
        AgentRuntimeState state = new AgentRuntimeState(request, agentContext, validated.catalog(), List.of(), 0);
        return new ResumePayload(validated.decision(), state, validated.taskId());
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

    private boolean hasText(String value) {
        return value != null && !value.isBlank();
    }

    @Nullable
    private RequestIdentity currentIdentity(ContextView contextView) {
        return contextView != null && contextView.hasKey(RequestIdentity.CONTEXT_KEY)
                ? contextView.get(RequestIdentity.CONTEXT_KEY)
                : null;
    }

    private AgentRuntimeObservation failureObservation(PendingApproval approval, String summary, Throwable error) {
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("approvalId", approval == null ? "" : approval.getId());
        details.put("approvalExecutionFailed", true);
        details.put("errorType", error == null ? "Неизвестный тип ошибки" : error.getClass().getSimpleName());
        details.put("message", AgentRuntimeLogSanitizer.errorSummary(error));
        if (error instanceof AgentContextPacketException packetError) {
            details.put("failureCode", packetError.failureCode().name());
            details.put("contextPacketRejected", true);
        }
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

    private record ApprovedExecution(
            PendingApproval approval,
            AgentRuntimeObservation observation
    ) {
        private ApprovedExecution {
            Objects.requireNonNull(approval, "approval");
            Objects.requireNonNull(observation, "observation");
        }
    }

    private record RejectionCoordinates(
            UUID taskId,
            UUID sessionId,
            String tenantId,
            String principalId
    ) {
        private RuntimeAdmissionRequest request(UUID approvalId, String ownerId) {
            return new RuntimeAdmissionRequest(
                    taskId == null ? approvalId : taskId,
                    sessionId,
                    tenantId,
                    principalId,
                    RuntimeWorkClass.INTERACTIVE,
                    ownerId);
        }
    }

    private record ValidatedResume(
            PendingApproval pendingApproval,
            AgentRuntimeApprovalResumeContext resumeContext,
            AgentRuntimeDecision decision,
            AgentCapabilityCatalog catalog,
            UUID taskId,
            UUID sessionId,
            AgentRuntimeCorrelationIds correlationIds,
            String modelName,
            Map<String, Object> contextPayload,
            String persistedContext,
            String tenantId,
            String principalId,
            AgentContextPacket contextPacket
    ) {
    }
}
