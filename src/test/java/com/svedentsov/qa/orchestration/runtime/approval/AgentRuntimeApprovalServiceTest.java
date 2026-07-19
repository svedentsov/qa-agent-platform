package com.svedentsov.qa.orchestration.runtime.approval;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.agent.orchestration.model.ApprovalStatus;
import com.svedentsov.qa.agent.orchestration.model.PendingApproval;
import com.svedentsov.qa.agent.orchestration.repository.PendingApprovalRepository;
import com.svedentsov.qa.orchestration.dto.InteractionMode;
import com.svedentsov.qa.orchestration.dto.UniversalRequest;
import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecision;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeIsolationEnvelope;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeState;
import com.svedentsov.qa.orchestration.runtime.AgentTurnContextBuilder;
import com.svedentsov.qa.orchestration.runtime.CapabilityProfile;
import com.svedentsov.qa.orchestration.runtime.capability.AgentCapability;
import com.svedentsov.qa.orchestration.runtime.capability.AgentCapabilityType;
import com.svedentsov.qa.orchestration.runtime.capability.CapabilityAvailability;
import com.svedentsov.qa.orchestration.runtime.contextpacket.AgentContextPacket;
import com.svedentsov.qa.orchestration.runtime.contextpacket.AgentContextPacketException;
import com.svedentsov.qa.orchestration.runtime.contextpacket.AgentContextPacketFailureCode;
import com.svedentsov.qa.orchestration.runtime.contextpacket.AgentContextPacketService;
import com.svedentsov.qa.shared.exception.AccessDeniedException;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class AgentRuntimeApprovalServiceTest {

    private static final TypeReference<Map<String, Object>> MAP_TYPE = new TypeReference<>() {
    };

    @Test
    void productionApprovalDoesNotPersistUnsignedContextWhenPacketBoundaryIsDisabled() {
        PendingApprovalRepository repository = mock(PendingApprovalRepository.class);
        AgentContextPacketService packets = mock(AgentContextPacketService.class);
        when(packets.enabled()).thenReturn(false);
        AgentRuntimeApprovalService service = new AgentRuntimeApprovalService(
                repository,
                new ObjectMapper(),
                packets
        );

        StepVerifier.create(service.createPendingApproval(
                        pipeline("knowledge-ci-cd-pipeline"),
                        AgentRuntimeDecision.callPipeline(
                                "knowledge-ci-cd-pipeline",
                                Map.of("query", "run gated pipeline"),
                                "explicit"
                        ),
                        null,
                        UUID.randomUUID()
                ))
                .expectErrorSatisfies(error -> {
                    assertThat(error).isInstanceOf(AgentContextPacketException.class);
                    assertThat(((AgentContextPacketException) error).failureCode())
                            .isEqualTo(AgentContextPacketFailureCode.CONTEXT_PACKET_KEY_NOT_CONFIGURED);
                })
                .verify();
    }

    @Test
    void createPendingApprovalUsesInjectedTimeAndIdentifier() throws Exception {
        PendingApprovalRepository repository = mock(PendingApprovalRepository.class);
        Instant fixedNow = Instant.parse("2026-07-12T08:15:30Z");
        UUID fixedApprovalId = UUID.fromString("6bb27594-7f92-4ed2-b714-581d1c5d780d");
        AgentRuntimeApprovalService service = new AgentRuntimeApprovalService(
                repository,
                new ObjectMapper(),
                signedPackets(),
                () -> fixedNow,
                namespace -> {
                    assertThat(namespace).isEqualTo("agent-runtime-approval");
                    return fixedApprovalId;
                }
        );
        stubRuntimeInsert(repository, null);

        AtomicReference<PendingApproval> created = new AtomicReference<>();
        StepVerifier.create(service.createPendingApproval(
                        pipeline("knowledge-ci-cd-pipeline"),
                        AgentRuntimeDecision.callPipeline(
                                "knowledge-ci-cd-pipeline",
                                Map.of("query", "run gated pipeline"),
                                "explicit"
                        ),
                        null,
                        UUID.fromString("94dd812c-f9b0-4662-ae5f-f90058f12b87")
                ))
                .assertNext(approval -> {
                    created.set(approval);
                    assertThat(approval.getId()).isEqualTo(fixedApprovalId.toString());
                    assertThat(approval.getCreatedAt()).isEqualTo(fixedNow);
                    assertThat(approval.getExpiresAt()).isEqualTo(fixedNow.plusSeconds(3600));
                })
                .verifyComplete();

        Map<String, Object> context = new ObjectMapper().readValue(created.get().getContext(), MAP_TYPE);
        @SuppressWarnings("unchecked")
        Map<String, Object> checkpoint = (Map<String, Object>) context.get("sideEffectCheckpoint");
        @SuppressWarnings("unchecked")
        Map<String, Object> provenance = (Map<String, Object>) context.get("approvalProvenance");
        assertThat(checkpoint).containsEntry("createdAt", fixedNow.toString());
        assertThat(provenance).containsEntry("requestedAt", fixedNow.toString());
        assertThat(context.toString()).doesNotContain("2026-07-12T08:15:31");
    }

    @Test
    void createPendingApprovalPreallocatesUuidBeforeSigningAndInsert() {
        PendingApprovalRepository repository = mock(PendingApprovalRepository.class);
        AgentRuntimeApprovalService service = service(repository);
        AtomicBoolean preallocated = new AtomicBoolean(false);
        stubRuntimeInsert(repository, preallocated);

        StepVerifier.create(service.createPendingApproval(
                        pipeline("knowledge-ci-cd-pipeline"),
                        AgentRuntimeDecision.callPipeline(
                                "knowledge-ci-cd-pipeline",
                                Map.of("query", "run gated pipeline"),
                                "explicit"
                        ),
                        null,
                        UUID.randomUUID()
                ))
                .assertNext(approval -> {
                    assertThat(preallocated).isTrue();
                    assertThat(approval.getStatus()).isEqualTo(ApprovalStatus.PENDING);
                    assertThat(approval.getActionToApprove()).isEqualTo("выполнение конвейера knowledge-ci-cd-pipeline");
                    assertThat(approval.getContext())
                            .contains("\"sideEffectBlocked\":true")
                            .contains("\"sideEffectCheckpointPersisted\":true")
                            .contains("\"checkpointType\":\"pre_side_effect\"")
                            .contains("\"persistedBeforeMutation\":true")
                            .contains("\"storage\":\"pending_approvals.context\"");
                })
                .verifyComplete();
    }

    @Test
    void createPendingApprovalUsesRequestedTtlSeconds() {
        PendingApprovalRepository repository = mock(PendingApprovalRepository.class);
        AgentRuntimeApprovalService service = service(repository);

        stubRuntimeInsert(repository, null);

        StepVerifier.create(service.createPendingApproval(
                        pipeline("knowledge-ci-cd-pipeline"),
                        AgentRuntimeDecision.callPipeline(
                                "knowledge-ci-cd-pipeline",
                                Map.of("query", "run gated pipeline", "approvalTtlSeconds", 2),
                                "explicit"
                        ),
                        null,
                        UUID.randomUUID()
                ))
                .assertNext(approval -> {
                    assertThat(approval.getStatus()).isEqualTo(ApprovalStatus.PENDING);
                    assertThat(java.time.Duration.between(approval.getCreatedAt(), approval.getExpiresAt()).getSeconds())
                            .isEqualTo(2);
                })
                .verifyComplete();
    }

    @Test
    void createPendingApprovalUsesRequestedApprover() {
        PendingApprovalRepository repository = mock(PendingApprovalRepository.class);
        AgentRuntimeApprovalService service = service(repository);

        stubRuntimeInsert(repository, null);

        StepVerifier.create(service.createPendingApproval(
                        pipeline("knowledge-ci-cd-pipeline"),
                        AgentRuntimeDecision.callPipeline(
                                "knowledge-ci-cd-pipeline",
                                Map.of("query", "run gated pipeline", "approver", "qa-lead"),
                                "explicit"
                        ),
                        null,
                        UUID.randomUUID()
                ))
                .assertNext(approval -> {
                    assertThat(approval.getStatus()).isEqualTo(ApprovalStatus.PENDING);
                    assertThat(approval.getApprover()).isEqualTo("qa-lead");
                })
                .verifyComplete();
    }

    @Test
    @SuppressWarnings("unchecked")
    void createPendingApprovalStoresProvenanceScopeDiffPreviewAndSensitivePathDecision() throws Exception {
        PendingApprovalRepository repository = mock(PendingApprovalRepository.class);
        ObjectMapper objectMapper = new ObjectMapper();
        AgentRuntimeApprovalService service = service(repository, objectMapper);
        UUID sessionId = UUID.randomUUID();
        AgentRuntimeIsolationEnvelope envelope = new AgentRuntimeIsolationEnvelope(
                sessionId,
                "qa@example.test",
                "user-42",
                List.of("QA"),
                List.of("AGENT_RUNTIME"),
                "tenant-a",
                "project-a",
                List.of("tenant-a"),
                List.of("project-a"),
                InteractionMode.AGENT,
                CapabilityProfile.AGENT,
                "chat"
        );
        UniversalRequest request = new UniversalRequest(
                "approve edit",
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
                "gpt-oss:20b",
                InteractionMode.AGENT
        );
        AgentRuntimeState state = new AgentRuntimeState(
                request,
                new AgentContext(sessionId, "trace-approval", Map.of(
                        AgentTurnContextBuilder.ISOLATION_ENVELOPE_KEY, envelope,
                        "requestSource", "chat"
                )),
                null,
                List.of(),
                0
        );

        stubRuntimeInsert(repository, null);

        StepVerifier.create(service.createPendingApproval(
                        pipeline("knowledge-ci-cd-pipeline"),
                        AgentRuntimeDecision.callPipeline(
                                "knowledge-ci-cd-pipeline",
                                Map.of(
                                        "query", "run gated pipeline",
                                        "approvalScope", "workspace",
                                        "path", "C:/repo/.env",
                                        "diff", "+ password=SECRET_APPROVAL_DIFF_123"
                                ),
                                "explicit"
                        ),
                        state,
                        UUID.randomUUID()
                ))
                .assertNext(approval -> {
                    Map<String, Object> context;
                    try {
                        context = objectMapper.readValue(approval.getContext(), MAP_TYPE);
                    } catch (Exception error) {
                        throw new AssertionError(error);
                    }
                    assertThat(context).containsEntry("approvalScope", "workspace");
                    Map<String, Object> provenance = (Map<String, Object>) context.get("approvalProvenance");
                    assertThat(provenance)
                            .containsEntry("schema", "agent-runtime-approval-provenance-v1")
                            .containsEntry("sourceSurface", "chat")
                            .containsEntry("requestor", "user-42")
                            .containsEntry("exactResumeRequired", true)
                            .containsEntry("rawPayloadIncluded", false);
                    Map<String, Object> resume = (Map<String, Object>) context.get("resume");
                    assertThat(resume)
                            .containsEntry("modelName", "gpt-oss:20b");
                    Map<String, Object> sensitivePath = (Map<String, Object>) provenance.get("sensitivePathDecision");
                    assertThat(sensitivePath)
                            .containsEntry("pathProvided", true)
                            .containsEntry("sensitivePathDetected", true)
                            .containsEntry("autoApprovalAllowed", false)
                            .containsEntry("autoApprovalBypassed", true);
                    Map<String, Object> diffPreview = (Map<String, Object>) provenance.get("diffPreview");
                    assertThat(diffPreview)
                            .containsEntry("available", true)
                            .containsEntry("rawPayloadIncluded", false);
                    assertThat(diffPreview.toString()).doesNotContain("SECRET_APPROVAL_DIFF_123");
                })
                .verifyComplete();
    }

    @Test
    void approveUsesUuidStringLookupAndMarksRuntimeApprovalApproved() {
        PendingApprovalRepository repository = mock(PendingApprovalRepository.class);
        AgentRuntimeApprovalService service = service(repository);
        UUID approvalId = UUID.randomUUID();
        PendingApproval pending = pendingRuntimeApproval(approvalId, ApprovalStatus.PENDING);
        pending.setApprover("reviewer-1");

        PendingApproval approved = pendingRuntimeApproval(approvalId, ApprovalStatus.APPROVED);
        approved.setApprovedBy("reviewer-1");
        approved.setApprovedAt(Instant.now());
        approved.setComment("Approved from UI");

        when(repository.findByIdAsUuid(approvalId.toString())).thenReturn(Mono.just(pending));
        when(repository.approveByUuid(
                eq(approvalId.toString()),
                eq(ApprovalStatus.APPROVED.name()),
                eq("reviewer-1"),
                any(Instant.class),
                eq("Approved from UI")
        )).thenReturn(Mono.just(approved));

        StepVerifier.create(service.approve(approvalId, "reviewer-1", "Approved from UI"))
                .assertNext(approval -> {
                    assertThat(approval.getStatus()).isEqualTo(ApprovalStatus.APPROVED);
                    assertThat(approval.getApprovedBy()).isEqualTo("reviewer-1");
                    assertThat(approval.getApprovedAt()).isNotNull();
                    assertThat(approval.getComment()).isEqualTo("Approved from UI");
                })
                .verifyComplete();

        verify(repository).findByIdAsUuid(approvalId.toString());
    }

    @Test
    void runtimeApprovalCasPassesExactPersistedContextToRepository() {
        PendingApprovalRepository repository = mock(PendingApprovalRepository.class);
        AgentRuntimeApprovalService service = service(repository);
        UUID approvalId = UUID.randomUUID();
        PendingApproval pending = pendingRuntimeApproval(approvalId, ApprovalStatus.PENDING);
        pending.setApprover("reviewer-1");
        String exactContext = pending.getContext();
        PendingApproval approved = pendingRuntimeApproval(approvalId, ApprovalStatus.APPROVED);
        approved.setApprovedBy("reviewer-1");

        when(repository.findByIdAsUuid(approvalId.toString())).thenReturn(Mono.just(pending));
        when(repository.approveRuntimeByUuidAndContext(
                eq(approvalId.toString()),
                eq(ApprovalStatus.APPROVED.name()),
                eq("reviewer-1"),
                any(Instant.class),
                eq("exact-context approval"),
                eq(exactContext)
        )).thenReturn(Mono.just(approved));

        StepVerifier.create(service.approveRuntimeExactContext(
                        approvalId,
                        "reviewer-1",
                        "exact-context approval",
                        exactContext
                ))
                .expectNext(approved)
                .verifyComplete();

        verify(repository).approveRuntimeByUuidAndContext(
                eq(approvalId.toString()),
                eq(ApprovalStatus.APPROVED.name()),
                eq("reviewer-1"),
                any(Instant.class),
                eq("exact-context approval"),
                eq(exactContext)
        );
        verify(repository, never()).approveByUuid(any(), any(), any(), any(), any());
    }

    @Test
    void runtimeApprovalRepositoryCasContractIncludesExactContextPredicate() throws Exception {
        var method = PendingApprovalRepository.class.getMethod(
                "approveRuntimeByUuidAndContext",
                String.class,
                String.class,
                String.class,
                Instant.class,
                String.class,
                String.class
        );
        var query = method.getAnnotation(org.springframework.data.r2dbc.repository.Query.class);

        assertThat(query).isNotNull();
        assertThat(query.value())
                .contains("AND status = 'PENDING'")
                .contains("AND context = :expectedContext")
                .contains("expires_at > CURRENT_TIMESTAMP")
                .contains("approved_at = CURRENT_TIMESTAMP");
    }

    @Test
    void expirationRepositoryTransitionIsAtomicAndCannotOverwriteApprovedStatus() throws Exception {
        var method = PendingApprovalRepository.class.getMethod("expirePendingByUuid", String.class);
        var query = method.getAnnotation(org.springframework.data.r2dbc.repository.Query.class);

        assertThat(query).isNotNull();
        assertThat(query.value())
                .contains("AND status = 'PENDING'")
                .contains("expires_at <= CURRENT_TIMESTAMP")
                .contains("RETURNING *");
    }

    @Test
    void readOnlyResumePreflightNeverMutatesExpiredApprovalStatus() {
        PendingApprovalRepository repository = mock(PendingApprovalRepository.class);
        AgentRuntimeApprovalService service = service(repository);
        UUID approvalId = UUID.randomUUID();
        PendingApproval expired = pendingRuntimeApproval(approvalId, ApprovalStatus.PENDING);
        expired.setExpiresAt(Instant.now().minusSeconds(1));
        when(repository.findByIdAsUuid(approvalId.toString())).thenReturn(Mono.just(expired));

        StepVerifier.create(service.readPendingRuntimeApproval(approvalId))
                .expectErrorSatisfies(error -> assertThat(error)
                        .isInstanceOf(IllegalStateException.class)
                        .hasMessageContaining("expired"))
                .verify();

        verify(repository, never()).expirePendingByUuid(any());
        verify(repository, never()).approveByUuid(any(), any(), any(), any(), any());
    }

    @Test
    void approveRejectsActorThatDoesNotMatchAssignedApprover() {
        PendingApprovalRepository repository = mock(PendingApprovalRepository.class);
        AgentRuntimeApprovalService service = service(repository);
        UUID approvalId = UUID.randomUUID();
        PendingApproval pending = pendingRuntimeApproval(approvalId, ApprovalStatus.PENDING);
        pending.setApprover("qa-lead");

        when(repository.findByIdAsUuid(approvalId.toString())).thenReturn(Mono.just(pending));

        StepVerifier.create(service.approve(approvalId, "developer-1", "Looks safe"))
                .expectErrorMatches(error -> error instanceof AccessDeniedException
                        && error.getMessage().contains("Подтверждение требует согласующего qa-lead."))
                .verify();

        verify(repository, never()).approveByUuid(
                eq(approvalId.toString()),
                eq(ApprovalStatus.APPROVED.name()),
                eq("developer-1"),
                any(Instant.class),
                eq("Looks safe")
        );
    }

    @Test
    void rejectMarksRuntimeApprovalRejected() {
        PendingApprovalRepository repository = mock(PendingApprovalRepository.class);
        AgentRuntimeApprovalService service = service(repository);
        UUID approvalId = UUID.randomUUID();
        PendingApproval pending = pendingRuntimeApproval(approvalId, ApprovalStatus.PENDING);

        PendingApproval rejected = pendingRuntimeApproval(approvalId, ApprovalStatus.REJECTED);
        rejected.setRejectedBy("reviewer-2");
        rejected.setRejectedAt(Instant.now());
        rejected.setRejectionReason("Missing context");

        when(repository.findByIdAsUuid(approvalId.toString())).thenReturn(Mono.just(pending));
        when(repository.rejectByUuid(
                eq(approvalId.toString()),
                eq(ApprovalStatus.REJECTED.name()),
                eq("reviewer-2"),
                any(Instant.class),
                eq("Missing context")
        )).thenReturn(Mono.just(rejected));

        StepVerifier.create(service.reject(approvalId, "reviewer-2", "Missing context"))
                .assertNext(approval -> {
                    assertThat(approval.getStatus()).isEqualTo(ApprovalStatus.REJECTED);
                    assertThat(approval.getRejectedBy()).isEqualTo("reviewer-2");
                    assertThat(approval.getRejectedAt()).isNotNull();
                    assertThat(approval.getRejectionReason()).isEqualTo("Missing context");
                })
                .verifyComplete();
    }

    @Test
    void rejectRejectsActorThatDoesNotMatchAssignedApprover() {
        PendingApprovalRepository repository = mock(PendingApprovalRepository.class);
        AgentRuntimeApprovalService service = service(repository);
        UUID approvalId = UUID.randomUUID();
        PendingApproval pending = pendingRuntimeApproval(approvalId, ApprovalStatus.PENDING);
        pending.setApprover("qa-lead");

        when(repository.findByIdAsUuid(approvalId.toString())).thenReturn(Mono.just(pending));

        StepVerifier.create(service.reject(approvalId, "developer-1", "No"))
                .expectErrorMatches(error -> error instanceof AccessDeniedException
                        && error.getMessage().contains("Подтверждение требует согласующего qa-lead."))
                .verify();

        verify(repository, never()).rejectByUuid(
                eq(approvalId.toString()),
                eq(ApprovalStatus.REJECTED.name()),
                eq("developer-1"),
                any(Instant.class),
                eq("No")
        );
    }

    @Test
    void approveRejectsNonRuntimeApproval() {
        PendingApprovalRepository repository = mock(PendingApprovalRepository.class);
        AgentRuntimeApprovalService service = service(repository);
        UUID approvalId = UUID.randomUUID();
        PendingApproval pending = pendingRuntimeApproval(approvalId, ApprovalStatus.PENDING);
        pending.setContext("{\"source\":\"tms\"}");

        when(repository.findByIdAsUuid(approvalId.toString())).thenReturn(Mono.just(pending));

        StepVerifier.create(service.approve(approvalId, "reviewer-1", null))
                .expectErrorMatches(error -> error instanceof IllegalArgumentException
                        && error.getMessage().contains("Подтверждение не относится к агентскому режиму"))
                .verify();
    }

    @Test
    void rejectRejectsAlreadyClosedApproval() {
        PendingApprovalRepository repository = mock(PendingApprovalRepository.class);
        AgentRuntimeApprovalService service = service(repository);
        UUID approvalId = UUID.randomUUID();

        when(repository.findByIdAsUuid(approvalId.toString()))
                .thenReturn(Mono.just(pendingRuntimeApproval(approvalId, ApprovalStatus.APPROVED)));

        StepVerifier.create(service.reject(approvalId, "reviewer-2", "Too late"))
                .expectErrorMatches(error -> error instanceof IllegalStateException
                        && error.getMessage().contains("Подтверждение уже не ожидает решения"))
                .verify();
    }

    @Test
    void getExpiresPendingRuntimeApprovalAfterTtl() {
        PendingApprovalRepository repository = mock(PendingApprovalRepository.class);
        AgentRuntimeApprovalService service = service(repository);
        UUID approvalId = UUID.randomUUID();
        PendingApproval pending = pendingRuntimeApproval(approvalId, ApprovalStatus.PENDING);
        pending.setExpiresAt(Instant.now().minusSeconds(1));
        PendingApproval expired = pendingRuntimeApproval(approvalId, ApprovalStatus.EXPIRED);
        expired.setExpiresAt(pending.getExpiresAt());

        when(repository.findByIdAsUuid(approvalId.toString())).thenReturn(Mono.just(pending));
        when(repository.expirePendingByUuid(approvalId.toString()))
                .thenReturn(Mono.just(expired));

        StepVerifier.create(service.get(approvalId))
                .assertNext(approval -> assertThat(approval.getStatus()).isEqualTo(ApprovalStatus.EXPIRED))
                .verifyComplete();

        verify(repository).expirePendingByUuid(approvalId.toString());
    }

    @Test
    void approveRejectsExpiredRuntimeApprovalWithoutExecutingApprovalUpdate() {
        PendingApprovalRepository repository = mock(PendingApprovalRepository.class);
        AgentRuntimeApprovalService service = service(repository);
        UUID approvalId = UUID.randomUUID();
        PendingApproval pending = pendingRuntimeApproval(approvalId, ApprovalStatus.PENDING);
        pending.setExpiresAt(Instant.now().minusSeconds(1));
        PendingApproval expired = pendingRuntimeApproval(approvalId, ApprovalStatus.EXPIRED);
        expired.setExpiresAt(pending.getExpiresAt());

        when(repository.findByIdAsUuid(approvalId.toString())).thenReturn(Mono.just(pending));
        when(repository.expirePendingByUuid(approvalId.toString()))
                .thenReturn(Mono.just(expired));

        StepVerifier.create(service.approve(approvalId, "reviewer-1", "Too late"))
                .expectErrorMatches(error -> error instanceof IllegalStateException
                        && error.getMessage().contains("Подтверждение уже не ожидает решения: EXPIRED"))
                .verify();

        verify(repository, never()).approveByUuid(
                eq(approvalId.toString()),
                eq(ApprovalStatus.APPROVED.name()),
                eq("reviewer-1"),
                any(Instant.class),
                eq("Too late")
        );
    }

    @Test
    void getReturnsClosedRuntimeApprovalForUiRefresh() {
        PendingApprovalRepository repository = mock(PendingApprovalRepository.class);
        AgentRuntimeApprovalService service = service(repository);
        UUID approvalId = UUID.randomUUID();

        when(repository.findByIdAsUuid(approvalId.toString()))
                .thenReturn(Mono.just(pendingRuntimeApproval(approvalId, ApprovalStatus.REJECTED)));

        StepVerifier.create(service.get(approvalId))
                .assertNext(approval -> assertThat(approval.getStatus()).isEqualTo(ApprovalStatus.REJECTED))
                .verifyComplete();
    }

    private AgentRuntimeApprovalService service(PendingApprovalRepository repository) {
        return service(repository, new ObjectMapper());
    }

    private AgentRuntimeApprovalService service(
            PendingApprovalRepository repository,
            ObjectMapper objectMapper
    ) {
        return new AgentRuntimeApprovalService(repository, objectMapper, signedPackets());
    }

    private AgentContextPacketService signedPackets() {
        AgentContextPacketService packets = mock(AgentContextPacketService.class);
        when(packets.enabled()).thenReturn(true);
        when(packets.approvalCheckpointDigest(any())).thenReturn("a".repeat(64));
        when(packets.issueForApproval(any(), any(), any(), any(), anyString()))
                .thenReturn(Mono.just(mock(AgentContextPacket.class)));
        return packets;
    }

    private AgentCapability pipeline(String name) {
        return new AgentCapability(
                name,
                AgentCapabilityType.PIPELINE,
                "Pipeline",
                CapabilityProfile.AGENT,
                false,
                true,
                true,
                CapabilityAvailability.available(),
                Map.of(),
                List.of("pipeline")
        );
    }

    private void stubRuntimeInsert(
            PendingApprovalRepository repository,
            AtomicBoolean preallocated
    ) {
        when(repository.insertRuntimeApproval(
                any(), any(), any(), any(), any(), any(), any(), any()
        )).thenAnswer(invocation -> {
            String id = invocation.getArgument(0);
            if (preallocated != null) {
                preallocated.set(id != null && !id.isBlank());
            }
            return Mono.just(PendingApproval.builder()
                    .id(id)
                    .actionToApprove(invocation.getArgument(1))
                    .approver(invocation.getArgument(2))
                    .context(invocation.getArgument(3))
                    .status(ApprovalStatus.valueOf((String) invocation.getArgument(4)))
                    .createdAt(invocation.getArgument(5))
                    .expiresAt(invocation.getArgument(6))
                    .comment(invocation.getArgument(7))
                    .build());
        });
    }

    private PendingApproval pendingRuntimeApproval(UUID approvalId, ApprovalStatus status) {
        Instant now = Instant.now();
        return PendingApproval.builder()
                .id(approvalId.toString())
                .actionToApprove("CALL_PIPELINE knowledge-ci-cd-pipeline")
                .context("{\"source\":\"agent-runtime\",\"sideEffectBlocked\":true}")
                .status(status)
                .createdAt(now)
                .expiresAt(now.plusSeconds(3600))
                .build();
    }
}
