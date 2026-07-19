package com.svedentsov.qa.orchestration.runtime.contextpacket;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.agent.orchestration.security.WorkflowAclGrant;
import com.svedentsov.qa.orchestration.config.AgentWorkflowProperties;
import com.svedentsov.qa.orchestration.dto.InteractionMode;
import com.svedentsov.qa.orchestration.dto.UniversalRequest;
import com.svedentsov.qa.orchestration.runtime.AgentDelegationPolicy;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeBudget;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeCorrelationIds;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeIsolationEnvelope;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeObservation;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeState;
import com.svedentsov.qa.orchestration.runtime.AgentTurnContextBuilder;
import com.svedentsov.qa.orchestration.runtime.CapabilityProfile;
import com.svedentsov.qa.orchestration.runtime.capability.AgentCapability;
import com.svedentsov.qa.orchestration.runtime.capability.AgentCapabilityCatalog;
import com.svedentsov.qa.orchestration.runtime.capability.AgentCapabilityType;
import com.svedentsov.qa.orchestration.runtime.capability.CapabilityAvailability;
import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecision;
import com.svedentsov.qa.orchestration.runtime.evidence.AgentRuntimeEvidenceLedgerService;
import com.svedentsov.qa.orchestration.runtime.evidence.AgentRuntimeEvidenceRecord;
import com.svedentsov.qa.orchestration.runtime.evidence.AgentRuntimeGroundedEvidenceCoordinator;
import com.svedentsov.qa.orchestration.runtime.evidence.EvidenceRetrievalMethod;
import com.svedentsov.qa.orchestration.runtime.grounding.GroundingAssessment;
import com.svedentsov.qa.orchestration.runtime.source.AcceptedTurnSourceContext;
import com.svedentsov.qa.orchestration.runtime.source.SourceHandle;
import com.svedentsov.qa.orchestration.runtime.source.SourceLifecycleStatus;
import com.svedentsov.qa.shared.security.RequestIdentity;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class AgentContextPacketServiceTest {

    @Test
    void productionConstructorIsAnExplicitSpringInjectionPoint() throws NoSuchMethodException {
        var constructor = AgentContextPacketService.class.getConstructor(
                AgentWorkflowProperties.class,
                ObjectMapper.class,
                java.util.Optional.class,
                com.svedentsov.qa.orchestration.determinism.OrchestrationIdSource.class,
                ContextPacketConsumptionPort.class
        );

        assertThat(constructor.isAnnotationPresent(Autowired.class)).isTrue();
    }

    @Test
    void enabledPacketBoundaryRefusesStartupWithoutDurableConsumptionReceipts() {
        assertThatThrownBy(service::validateConfiguration)
                .isInstanceOf(AgentContextPacketException.class)
                .extracting(error -> ((AgentContextPacketException) error).failureCode())
                .isEqualTo(AgentContextPacketFailureCode.CONTEXT_PACKET_REPLAY_PROTECTION_UNAVAILABLE);

        service.configureConsumptionPort(claim -> Mono.empty());

        service.validateConfiguration();
        assertThat(service.replayProtectionReady()).isTrue();
    }

    private static final Instant NOW = Instant.parse("2026-07-10T08:00:00Z");
    private static final String KEY_ID = "runtime-context-2026-07";
    private static final String SECRET = "restart-stable-context-packet-secret-0001";
    private static final String HASH = "a".repeat(64);
    private static final TypeReference<Map<String, Object>> MAP = new TypeReference<>() { };

    private ObjectMapper objectMapper;
    private AgentWorkflowProperties properties;
    private AgentRuntimeEvidenceLedgerService ledger;
    private AgentContextPacketService service;

    @BeforeEach
    void setUp() {
        objectMapper = new ObjectMapper().findAndRegisterModules()
                .disable(com.fasterxml.jackson.databind.SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);
        properties = properties(KEY_ID, SECRET);
        ledger = mock(AgentRuntimeEvidenceLedgerService.class);
        service = new AgentContextPacketService(
                properties,
                objectMapper,
                ledger,
                Clock.fixed(NOW, ZoneOffset.UTC)
        );
    }

    @Test
    void issuesCanonicalRestartSafePacketWithBoundSourceEvidenceAndNoInternalStorageFields() throws Exception {
        Fixture fixture = fixture(true);
        when(ledger.evidenceForSelection(any(AgentRuntimeCorrelationIds.class), anyList()))
                .thenReturn(Mono.just(List.of(fixture.evidence())));

        AgentContextPacket packet = service.issueForDelegation(
                fixture.decision(), fixture.state(), fixture.correlation().taskId(),
                fixture.childExecutionId(), "summarize the pinned source"
        ).block();

        assertThat(packet).isNotNull();
        assertThat(packet.allowedSources()).extracting(AgentContextPacket.SourceGrant::versionId)
                .containsExactly(fixture.source().versionId());
        assertThat(packet.evidence()).extracting(AgentContextPacket.EvidenceGrant::evidenceId)
                .containsExactly(fixture.evidence().evidenceId());
        assertThat(packet.parentToolCallId()).isEqualTo(fixture.correlation().toolCallId());
        assertThat(packet.allowScopeExpansion()).isFalse();

        String persisted = objectMapper.writeValueAsString(packet);
        AgentContextPacket reloaded = service.parse(objectMapper.readValue(persisted, MAP));
        assertThat(service.verify(reloaded, NOW)).isEqualTo(packet);
        assertThat(persisted)
                .doesNotContain("storageUri")
                .doesNotContain("filePath")
                .doesNotContain("ownerId")
                .doesNotContain(SECRET);

        assertThatThrownBy(() -> packet.allowedSources().add(packet.allowedSources().getFirst()))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> packet.aclScope().roles().add("ADMIN"))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @ParameterizedTest
    @MethodSource("tamperMutations")
    void rejectsAnyTamperOfSourceEvidenceAclOrParentCoordinates(Consumer<Map<String, Object>> tamper) {
        Fixture fixture = fixture(true);
        when(ledger.evidenceForSelection(any(AgentRuntimeCorrelationIds.class), anyList()))
                .thenReturn(Mono.just(List.of(fixture.evidence())));
        AgentContextPacket packet = service.issueForDelegation(
                fixture.decision(), fixture.state(), fixture.correlation().taskId(),
                fixture.childExecutionId(), "summarize"
        ).block();
        Map<String, Object> serialized = objectMapper.convertValue(packet, MAP);
        tamper.accept(serialized);

        assertThatThrownBy(() -> service.verify(service.parse(serialized), NOW))
                .isInstanceOf(AgentContextPacketException.class)
                .extracting(error -> ((AgentContextPacketException) error).failureCode())
                .isEqualTo(AgentContextPacketFailureCode.CONTEXT_PACKET_INVALID_SIGNATURE);
    }

    static Stream<Consumer<Map<String, Object>>> tamperMutations() {
        return Stream.of(
                map -> firstMap(map, "allowedSources").put("sourceId", UUID.randomUUID().toString()),
                map -> firstMap(map, "allowedSources").put("versionId", UUID.randomUUID().toString()),
                map -> firstMap(map, "evidence").put("excerpt", "tampered excerpt"),
                map -> nestedMap(map, "aclScope").put("roles", List.of("READER", "ADMIN")),
                map -> map.put("parentRunId", UUID.randomUUID().toString()),
                map -> map.put("parentToolCallId", UUID.randomUUID().toString())
        );
    }

    @Test
    void rejectsExpiredPacketWrongKeyAndMissingStableSigningSecret() {
        Fixture fixture = fixture(false);
        AgentContextPacket packet = service.issueForDelegation(
                fixture.decision(), fixture.state(), fixture.correlation().taskId(),
                fixture.childExecutionId(), "summarize"
        ).block();

        assertThatThrownBy(() -> service.verify(packet, packet.expiresAt()))
                .isInstanceOf(AgentContextPacketException.class)
                .extracting(error -> ((AgentContextPacketException) error).failureCode())
                .isEqualTo(AgentContextPacketFailureCode.CONTEXT_PACKET_EXPIRED);

        AgentContextPacketService wrongKeyService = new AgentContextPacketService(
                properties("another-key", "another-restart-stable-secret-value-0002"),
                objectMapper, ledger, Clock.fixed(NOW, ZoneOffset.UTC)
        );
        assertThatThrownBy(() -> wrongKeyService.verify(packet, NOW))
                .isInstanceOf(AgentContextPacketException.class)
                .extracting(error -> ((AgentContextPacketException) error).failureCode())
                .isEqualTo(AgentContextPacketFailureCode.CONTEXT_PACKET_UNKNOWN_KEY);

        AgentWorkflowProperties missingSecret = properties(KEY_ID, "");
        AgentContextPacketService missingSecretService = new AgentContextPacketService(
                missingSecret, objectMapper, ledger, Clock.fixed(NOW, ZoneOffset.UTC)
        );
        StepVerifier.create(missingSecretService.issueForDelegation(
                        fixture.decision(), fixture.state(), fixture.correlation().taskId(),
                        fixture.childExecutionId(), "summarize"
                ))
                .expectErrorSatisfies(error -> {
                    assertThat(error).isInstanceOf(AgentContextPacketException.class);
                    assertThat(((AgentContextPacketException) error).failureCode())
                            .isEqualTo(AgentContextPacketFailureCode.CONTEXT_PACKET_KEY_NOT_CONFIGURED);
                })
                .verify();
    }

    @Test
    void childValidationForbidsAclSourceAndCapabilityScopeExpansion() {
        Fixture fixture = fixture(false);
        AgentContextPacket packet = service.issueForDelegation(
                fixture.decision(), fixture.state(), fixture.correlation().taskId(),
                fixture.childExecutionId(), "summarize"
        ).block();
        Map<String, Object> childPayload = new LinkedHashMap<>(
                service.attachToChildPayload(fixture.state().context().payload(), packet)
        );
        AgentRuntimeCorrelationIds childCorrelation = fixture.correlation().withExecutionId(
                new AgentRuntimeCorrelationIds.ExecutionId(fixture.childExecutionId())
        );
        childPayload.put(AgentRuntimeCorrelationIds.CONTEXT_KEY, childCorrelation);
        childPayload.put("authorizedProjectIds", List.of("project-a", "project-admin"));
        AgentContext expanded = new AgentContext(packet.sessionId(), "trace-child", childPayload);

        assertThatThrownBy(() -> service.verifyChildContext(expanded, fixture.decision().target()))
                .isInstanceOf(AgentContextPacketException.class)
                .extracting(error -> ((AgentContextPacketException) error).failureCode())
                .isEqualTo(AgentContextPacketFailureCode.CONTEXT_PACKET_SCOPE_EXPANSION);

        Map<String, Object> sourceExpandedPayload = new LinkedHashMap<>(
                service.attachToChildPayload(fixture.state().context().payload(), packet)
        );
        sourceExpandedPayload.put(AgentRuntimeCorrelationIds.CONTEXT_KEY, childCorrelation);
        sourceExpandedPayload.put(AcceptedTurnSourceContext.CONTEXT_BOUND_SOURCES,
                List.of(fixture.source(), source(UUID.randomUUID(), UUID.randomUUID(), "b".repeat(64))));
        AgentContext sourceExpanded = new AgentContext(packet.sessionId(), "trace-child", sourceExpandedPayload);
        assertThatThrownBy(() -> service.verifyChildContext(sourceExpanded, fixture.decision().target()))
                .isInstanceOf(AgentContextPacketException.class)
                .extracting(error -> ((AgentContextPacketException) error).failureCode())
                .isEqualTo(AgentContextPacketFailureCode.CONTEXT_PACKET_SCOPE_EXPANSION);

        assertThatThrownBy(() -> service.verifyChildContext(
                new AgentContext(packet.sessionId(), "trace-child", Map.of()),
                fixture.decision().target()
        )).isInstanceOf(AgentContextPacketException.class)
                .extracting(error -> ((AgentContextPacketException) error).failureCode())
                .isEqualTo(AgentContextPacketFailureCode.CONTEXT_PACKET_MISSING);

        AgentCapability extra = new AgentCapability(
                "dangerous-write", AgentCapabilityType.SYSTEM_AGENT, "must be removed",
                CapabilityProfile.AGENT, true, false, false,
                CapabilityAvailability.available(), Map.of(), List.of()
        );
        AgentCapabilityCatalog expandedCatalog = new AgentCapabilityCatalog(
                2, CapabilityProfile.AGENT, NOW,
                List.of(fixture.state().catalog().visible().getFirst(), extra), List.of()
        );
        AgentContext signedContext = new AgentContext(packet.sessionId(), "trace-child",
                service.attachToChildPayload(fixture.state().context().payload(), packet));
        assertThat(AgentContextPacketScopeLimiter.limitCatalog(expandedCatalog, signedContext)
                .allCapabilityNames()).containsExactly(fixture.decision().target());
    }

    @Test
    void childValidationSeparatesParentAndChildRunCoordinatesWithoutBreakingLegacyPackets() {
        Fixture fixture = fixture(false);
        AgentContextPacket packet = service.issueForDelegation(
                fixture.decision(), fixture.state(), fixture.correlation().taskId(),
                fixture.childExecutionId(), "summarize"
        ).block();
        AgentRuntimeCorrelationIds independentChild = AgentRuntimeCorrelationIds.forAcceptedTurn(
                new AgentRuntimeCorrelationIds.AcceptedTurnCoordinates(
                        new AgentRuntimeCorrelationIds.SessionId(fixture.correlation().sessionId()),
                        new AgentRuntimeCorrelationIds.BranchId(fixture.correlation().branchId()),
                        new AgentRuntimeCorrelationIds.TurnId(fixture.correlation().turnId())),
                new AgentRuntimeCorrelationIds.TaskId(fixture.correlation().taskId()),
                new AgentRuntimeCorrelationIds.RunId(UUID.randomUUID()),
                new AgentRuntimeCorrelationIds.ExecutionId(fixture.childExecutionId()),
                fixture.correlation().workspaceId() == null ? null
                        : new AgentRuntimeCorrelationIds.WorkspaceId(fixture.correlation().workspaceId()));

        AgentContext independentContext = childContext(fixture, packet, independentChild);
        assertThat(service.verifyChildContext(independentContext, fixture.decision().target()))
                .isEqualTo(packet);

        AgentRuntimeCorrelationIds legacySameRun = fixture.correlation().withExecutionId(
                new AgentRuntimeCorrelationIds.ExecutionId(fixture.childExecutionId()));
        assertThat(service.verifyChildContext(
                childContext(fixture, packet, legacySameRun), fixture.decision().target()))
                .isEqualTo(packet);

        AgentRuntimeCorrelationIds wrongExecution = independentChild.withExecutionId(
                new AgentRuntimeCorrelationIds.ExecutionId(UUID.randomUUID()));
        assertCoordinateMismatch(() -> service.verifyChildContext(
                childContext(fixture, packet, wrongExecution), fixture.decision().target()));

        AgentRuntimeCorrelationIds wrongWorkspace = AgentRuntimeCorrelationIds.forAcceptedTurn(
                new AgentRuntimeCorrelationIds.AcceptedTurnCoordinates(
                        new AgentRuntimeCorrelationIds.SessionId(fixture.correlation().sessionId()),
                        new AgentRuntimeCorrelationIds.BranchId(fixture.correlation().branchId()),
                        new AgentRuntimeCorrelationIds.TurnId(fixture.correlation().turnId())),
                new AgentRuntimeCorrelationIds.TaskId(fixture.correlation().taskId()),
                new AgentRuntimeCorrelationIds.RunId(independentChild.runId()),
                new AgentRuntimeCorrelationIds.ExecutionId(fixture.childExecutionId()),
                new AgentRuntimeCorrelationIds.WorkspaceId(UUID.randomUUID()));
        assertCoordinateMismatch(() -> service.verifyChildContext(
                childContext(fixture, packet, wrongWorkspace), fixture.decision().target()));
        assertCoordinateMismatch(() -> service.verifyChildContext(
                childContext(fixture, packet, independentChild.withNewToolCallId()),
                fixture.decision().target()));
        assertCoordinateMismatch(() -> service.verifyChildContext(
                independentContext, "another-agent"));
    }

    @Test
    void approvalResumeRequiresSameSignedDecisionDigestAndCoordinates() {
        Fixture fixture = fixture(false);
        AgentContextPacket packet = service.issueForApproval(
                fixture.decision(), fixture.state(), fixture.correlation().taskId()
        ).block();

        assertThat(packet.schemaVersion()).isEqualTo(AgentContextPacket.MODEL_BOUND_APPROVAL_SCHEMA_VERSION);
        assertThat(packet.requestModelName()).isEqualTo("gpt-oss:20b");
        assertThat(service.verifyApproval(
                objectMapper.convertValue(packet, MAP),
                fixture.decision(), fixture.correlation().taskId(), fixture.correlation().sessionId(),
                "gpt-oss:20b"
        )).isEqualTo(packet);
        service.verifyCurrentAcl(packet, new RequestIdentity(
                "user@example.test", "user-1", List.of("READER"),
                List.of("SOURCE_READ"), List.of("project-a"), List.of("tenant-a")
        ));

        assertThatThrownBy(() -> service.verifyCurrentAcl(packet, new RequestIdentity(
                "user@example.test", "USER-1", List.of("READER"),
                List.of("SOURCE_READ"), List.of("project-a"), List.of("tenant-a")
        ))).isInstanceOf(AgentContextPacketException.class)
                .extracting(error -> ((AgentContextPacketException) error).failureCode())
                .isEqualTo(AgentContextPacketFailureCode.CONTEXT_PACKET_ACL_REVALIDATION_REQUIRED);

        assertThatThrownBy(() -> service.verifyCurrentAcl(packet, new RequestIdentity(
                "user@example.test", "user-1", List.of("READER"),
                List.of("SOURCE_READ"), List.of(), List.of("tenant-a")
        ))).isInstanceOf(AgentContextPacketException.class)
                .extracting(error -> ((AgentContextPacketException) error).failureCode())
                .isEqualTo(AgentContextPacketFailureCode.CONTEXT_PACKET_ACL_REVALIDATION_REQUIRED);

        AgentRuntimeDecision expandedDecision = AgentRuntimeDecision.delegateTask(
                fixture.decision().target(), Map.of("subtask", "expanded after approval"), "changed"
        );
        assertThatThrownBy(() -> service.verifyApproval(
                packet,
                expandedDecision,
                fixture.correlation().taskId(),
                fixture.correlation().sessionId(),
                "gpt-oss:20b"
        )).isInstanceOf(AgentContextPacketException.class)
                .extracting(error -> ((AgentContextPacketException) error).failureCode())
                .isEqualTo(AgentContextPacketFailureCode.CONTEXT_PACKET_COORDINATE_MISMATCH);

        assertThatThrownBy(() -> service.verifyApproval(
                packet,
                fixture.decision(),
                fixture.correlation().taskId(),
                fixture.correlation().sessionId(),
                "gpt-oss:13b"
        )).isInstanceOf(AgentContextPacketException.class)
                .extracting(error -> ((AgentContextPacketException) error).failureCode())
                .isEqualTo(AgentContextPacketFailureCode.CONTEXT_PACKET_COORDINATE_MISMATCH);

        Map<String, Object> tamperedPacket = objectMapper.convertValue(packet, MAP);
        tamperedPacket.put("requestModelName", "gpt-oss:13b");
        assertThatThrownBy(() -> service.verify(service.parse(tamperedPacket), NOW))
                .isInstanceOf(AgentContextPacketException.class)
                .extracting(error -> ((AgentContextPacketException) error).failureCode())
                .isEqualTo(AgentContextPacketFailureCode.CONTEXT_PACKET_INVALID_SIGNATURE);
    }

    @Test
    void authorityBoundApprovalRejectsAnyPersistedCheckpointChange() {
        Fixture fixture = fixture(false);
        Map<String, Object> checkpoint = new LinkedHashMap<>();
        checkpoint.put("resume", Map.of(
                "mode", "AGENT",
                "target", fixture.decision().target(),
                "runtimeContext", Map.of(
                        "executionPrincipal", Map.of("username", "user@example.test"),
                        AgentTurnContextBuilder.RUNTIME_MODE_ID_KEY, "agent-default",
                        AgentTurnContextBuilder.RUNTIME_MODE_FINGERPRINT_KEY, "f".repeat(64)
                )
        ));
        String checkpointDigest = service.approvalCheckpointDigest(checkpoint);
        AgentContextPacket packet = service.issueForApproval(
                fixture.decision(), fixture.state(), fixture.correlation().taskId(), checkpointDigest
        ).block();

        assertThat(packet.schemaVersion()).isEqualTo(AgentContextPacket.AUTHORITY_BOUND_SCHEMA_VERSION);
        assertThat(service.verifyApproval(
                packet,
                fixture.decision(),
                fixture.correlation().taskId(),
                fixture.correlation().sessionId(),
                "gpt-oss:20b",
                checkpointDigest
        )).isEqualTo(packet);

        Map<String, Object> changed = new LinkedHashMap<>(checkpoint);
        changed.put("resume", Map.of(
                "mode", "CHAT",
                "target", fixture.decision().target(),
                "runtimeContext", Map.of("executionPrincipal", Map.of("username", "admin@example.test"))
        ));
        assertThatThrownBy(() -> service.verifyApproval(
                packet,
                fixture.decision(),
                fixture.correlation().taskId(),
                fixture.correlation().sessionId(),
                "gpt-oss:20b",
                service.approvalCheckpointDigest(changed)
        )).isInstanceOf(AgentContextPacketException.class)
                .extracting(error -> ((AgentContextPacketException) error).failureCode())
                .isEqualTo(AgentContextPacketFailureCode.CONTEXT_PACKET_COORDINATE_MISMATCH);
    }

    @Test
    @SuppressWarnings("unchecked")
    void authorityBoundDelegationPreservesBaseAndWorkflowPermissionProvenance() {
        Fixture fixture = fixture(false);
        Map<String, Object> payload = new LinkedHashMap<>(fixture.state().context().payload());
        payload.put("requestIdentity", Map.of(
                "username", "user@example.test",
                "userId", "user-1",
                "trustLevel", RequestIdentity.TrustLevel.SERVER_INTERNAL.name(),
                "roles", List.of("READER"),
                "basePermissions", List.of("SOURCE_READ"),
                "workflowGrantPermissions", List.of("MASKING_APPROVE"),
                "permissions", List.of("SOURCE_READ", "MASKING_APPROVE"),
                "workflowAclGrantProvenance", List.of("local-data-masking"),
                "projectIds", List.of("project-a"),
                "tenantIds", List.of("tenant-a")
        ));
        payload.put("authorizedReadScopes", List.of("source:read"));
        AgentRuntimeState state = new AgentRuntimeState(
                fixture.state().request(),
                new AgentContext(fixture.state().context().sessionId(), fixture.state().context().traceId(), payload),
                fixture.state().catalog(),
                fixture.state().observations(),
                fixture.state().iteration()
        );
        AgentContextPacket packet = service.issueForDelegation(
                fixture.decision(), state, fixture.correlation().taskId(), fixture.childExecutionId(), "summarize"
        ).block();

        assertThat(packet.schemaVersion()).isEqualTo(AgentContextPacket.HARDENED_SCHEMA_VERSION);
        assertThat(packet.aclScope().basePermissions()).containsExactly("SOURCE_READ");
        assertThat(packet.aclScope().workflowGrantPermissions()).containsExactly("MASKING_APPROVE");
        Map<String, Object> child = service.attachToChildPayload(payload, packet);
        Map<String, Object> childIdentity = (Map<String, Object>) child.get("requestIdentity");
        assertThat(childIdentity)
                .containsEntry("basePermissions", List.of("SOURCE_READ"))
                .containsEntry("workflowGrantPermissions", List.of("MASKING_APPROVE"))
                .containsEntry("workflowAclGrantProvenance", List.of("local-data-masking"));

        RequestIdentity baseIdentity = new RequestIdentity(
                "user@example.test", "user-1", List.of("READER"), List.of("SOURCE_READ"),
                List.of("project-a"), List.of("tenant-a")
        );
        service.verifyCurrentAcl(packet, baseIdentity, new WorkflowAclGrant(
                List.of("MASKING_APPROVE"), List.of("source:read"), List.of(),
                List.of("local-data-masking")
        ));
        assertThatThrownBy(() -> service.verifyCurrentAcl(
                packet, baseIdentity, WorkflowAclGrant.empty()
        )).isInstanceOf(AgentContextPacketException.class)
                .extracting(error -> ((AgentContextPacketException) error).failureCode())
                .isEqualTo(AgentContextPacketFailureCode.CONTEXT_PACKET_ACL_REVALIDATION_REQUIRED);
    }

    @Test
    void durableSnapshotDetectsJsonDigestAndIdentityTamperingAcrossRestart() {
        Fixture fixture = fixture(false);
        AgentContextPacket packet = service.issueForDelegation(
                fixture.decision(), fixture.state(), fixture.correlation().taskId(),
                fixture.childExecutionId(), "summarize"
        ).block();
        AgentDurableContextPacketSnapshot snapshot = service.durableSnapshot(packet);

        assertThat(service.verifyDurableSnapshot(snapshot)).isEqualTo(packet);

        AgentDurableContextPacketSnapshot tamperedJson = new AgentDurableContextPacketSnapshot(
                snapshot.canonicalJson().replace("summarize", "expanded"),
                snapshot.digest(), snapshot.keyId(), snapshot.schemaVersion(), snapshot.expiresAt()
        );
        assertThatThrownBy(() -> service.verifyDurableSnapshot(tamperedJson))
                .isInstanceOf(AgentContextPacketException.class)
                .extracting(error -> ((AgentContextPacketException) error).failureCode())
                .isEqualTo(AgentContextPacketFailureCode.CONTEXT_PACKET_INVALID_SIGNATURE);

        AgentDurableContextPacketSnapshot wrongIdentity = new AgentDurableContextPacketSnapshot(
                snapshot.canonicalJson(), snapshot.digest(), "another-key",
                snapshot.schemaVersion(), snapshot.expiresAt()
        );
        assertThatThrownBy(() -> service.verifyDurableSnapshot(wrongIdentity))
                .isInstanceOf(AgentContextPacketException.class)
                .extracting(error -> ((AgentContextPacketException) error).failureCode())
                .isEqualTo(AgentContextPacketFailureCode.CONTEXT_PACKET_COORDINATE_MISMATCH);
    }

    @Test
    void verifiesRetiredKeyDuringRotationAndRejectsUnknownKey() {
        Fixture fixture = fixture(false);
        AgentContextPacket oldPacket = service.issueForDelegation(
                fixture.decision(), fixture.state(), fixture.correlation().taskId(),
                fixture.childExecutionId(), "summarize"
        ).block();

        AgentWorkflowProperties rotated = properties(
                "runtime-context-2026-08",
                "new-restart-stable-context-packet-secret-0002"
        );
        rotated.setSignedContextPacketVerificationKeys(Map.of(KEY_ID, SECRET));
        AgentContextPacketService rotatedService = new AgentContextPacketService(
                rotated, objectMapper, ledger, Clock.fixed(NOW, ZoneOffset.UTC));

        assertThat(rotatedService.verify(oldPacket, NOW)).isEqualTo(oldPacket);
        rotated.setSignedContextPacketVerificationKeys(Map.of());
        AgentContextPacketService withoutRetiredKey = new AgentContextPacketService(
                rotated, objectMapper, ledger, Clock.fixed(NOW, ZoneOffset.UTC));
        assertThatThrownBy(() -> withoutRetiredKey.verify(oldPacket, NOW))
                .isInstanceOf(AgentContextPacketException.class)
                .extracting(error -> ((AgentContextPacketException) error).failureCode())
                .isEqualTo(AgentContextPacketFailureCode.CONTEXT_PACKET_UNKNOWN_KEY);
    }

    @Test
    void rejectsBlankAndNormalizedDuplicateVerificationKeyIds() {
        AgentWorkflowProperties blankKey = properties(KEY_ID, SECRET);
        blankKey.setSignedContextPacketVerificationKeys(Map.of("   ", SECRET));
        assertThatThrownBy(() -> new AgentContextPacketService(
                blankKey, objectMapper, ledger, Clock.fixed(NOW, ZoneOffset.UTC)))
                .isInstanceOf(AgentContextPacketException.class)
                .extracting(error -> ((AgentContextPacketException) error).failureCode())
                .isEqualTo(AgentContextPacketFailureCode.CONTEXT_PACKET_KEY_NOT_CONFIGURED);

        Map<String, String> duplicateIds = new LinkedHashMap<>();
        duplicateIds.put("retired-key", SECRET);
        duplicateIds.put(" retired-key ", "another-restart-stable-secret-value-0002");
        AgentWorkflowProperties duplicateKey = properties(KEY_ID, SECRET);
        duplicateKey.setSignedContextPacketVerificationKeys(duplicateIds);
        assertThatThrownBy(() -> new AgentContextPacketService(
                duplicateKey, objectMapper, ledger, Clock.fixed(NOW, ZoneOffset.UTC)))
                .isInstanceOf(AgentContextPacketException.class)
                .extracting(error -> ((AgentContextPacketException) error).failureCode())
                .isEqualTo(AgentContextPacketFailureCode.CONTEXT_PACKET_KEY_NOT_CONFIGURED);
    }

    @Test
    void strictCodecRejectsUnknownMissingNonCanonicalOversizedDeepAndWideContent() throws Exception {
        Fixture fixture = fixture(false);
        AgentContextPacket packet = service.issueForDelegation(
                fixture.decision(), fixture.state(), fixture.correlation().taskId(),
                fixture.childExecutionId(), "summarize"
        ).block();
        Map<String, Object> unknown = objectMapper.convertValue(packet, MAP);
        unknown.put("futureAuthority", "must-not-be-ignored");
        assertInvalidPayload(() -> service.parse(unknown));

        Map<String, Object> nestedUnknown = objectMapper.convertValue(packet, MAP);
        nestedMap(nestedUnknown, "aclScope").put("adminOverride", true);
        assertInvalidPayload(() -> service.parse(nestedUnknown));

        Map<String, Object> incomplete = objectMapper.convertValue(packet, MAP);
        incomplete.remove("decisionDigest");
        assertInvalidPayload(() -> service.parse(incomplete));

        AgentDurableContextPacketSnapshot snapshot = service.durableSnapshot(packet);
        String pretty = objectMapper.writerWithDefaultPrettyPrinter()
                .writeValueAsString(objectMapper.readTree(snapshot.canonicalJson()));
        AgentDurableContextPacketSnapshot nonCanonical = new AgentDurableContextPacketSnapshot(
                pretty,
                sha256(pretty),
                snapshot.keyId(),
                snapshot.schemaVersion(),
                snapshot.expiresAt()
        );
        assertInvalidPayload(() -> service.verifyDurableSnapshot(nonCanonical));

        assertInvalidPayload(() -> service.parse("x".repeat(ContextPacketCodec.MAX_PACKET_BYTES + 1)));

        Map<String, Object> deep = new LinkedHashMap<>();
        Map<String, Object> cursor = deep;
        for (int depth = 0; depth < ContextPacketCodec.MAX_DEPTH + 2; depth++) {
            Map<String, Object> next = new LinkedHashMap<>();
            cursor.put("nested", next);
            cursor = next;
        }
        assertInvalidPayload(() -> service.parse(deep));

        Map<String, Object> wide = new LinkedHashMap<>();
        for (int index = 0; index < ContextPacketCodec.MAX_CONTAINER_WIDTH + 1; index++) {
            wide.put("field" + index, index);
        }
        assertInvalidPayload(() -> service.parse(wide));
    }

    @Test
    void strictWireMatrixRejectsDuplicateFieldUnknownSchemaAndNonCanonicalBase64Url() {
        Fixture fixture = fixture(false);
        AgentContextPacket packet = service.issueForDelegation(
                fixture.decision(), fixture.state(), fixture.correlation().taskId(),
                fixture.childExecutionId(), "summarize"
        ).block();
        AgentDurableContextPacketSnapshot snapshot = service.durableSnapshot(packet);
        String duplicate = snapshot.canonicalJson().replace(
                "\"schemaVersion\":\"4.0\"",
                "\"schemaVersion\":\"4.0\",\"schemaVersion\":\"4.0\"");
        assertInvalidPayload(() -> service.parse(duplicate));

        Map<String, Object> unsupported = objectMapper.convertValue(packet, MAP);
        unsupported.put("schemaVersion", "99.0");
        assertThatThrownBy(() -> service.verify(service.parse(unsupported), NOW))
                .isInstanceOf(AgentContextPacketException.class)
                .extracting(error -> ((AgentContextPacketException) error).failureCode())
                .isEqualTo(AgentContextPacketFailureCode.CONTEXT_PACKET_UNSUPPORTED_VERSION);

        Map<String, Object> padded = objectMapper.convertValue(packet, MAP);
        padded.put("integritySignature", packet.integritySignature() + "=");
        assertThatThrownBy(() -> service.verify(service.parse(padded), NOW))
                .isInstanceOf(AgentContextPacketException.class)
                .extracting(error -> ((AgentContextPacketException) error).failureCode())
                .isEqualTo(AgentContextPacketFailureCode.CONTEXT_PACKET_INVALID_SIGNATURE);

        Map<String, Object> badAlphabet = objectMapper.convertValue(packet, MAP);
        badAlphabet.put("integritySignature", "+".repeat(43));
        assertThatThrownBy(() -> service.verify(service.parse(badAlphabet), NOW))
                .isInstanceOf(AgentContextPacketException.class)
                .extracting(error -> ((AgentContextPacketException) error).failureCode())
                .isEqualTo(AgentContextPacketFailureCode.CONTEXT_PACKET_INVALID_SIGNATURE);
    }

    @Test
    void processBoundaryClaimUsesDatabaseReceiptInsteadOfLocalClock() {
        Fixture fixture = fixture(false);
        AgentContextPacket packet = service.issueForDelegation(
                fixture.decision(), fixture.state(), fixture.correlation().taskId(),
                fixture.childExecutionId(), "summarize"
        ).block();
        AgentDurableContextPacketSnapshot snapshot = service.durableSnapshot(packet);
        UUID handleId = UUID.randomUUID();

        AgentContextPacketService fastNode = new AgentContextPacketService(
                properties(KEY_ID, SECRET), objectMapper, ledger,
                Clock.fixed(NOW.plusSeconds(86_400), ZoneOffset.UTC));
        AgentContextPacketService slowNode = new AgentContextPacketService(
                properties(KEY_ID, SECRET), objectMapper, ledger,
                Clock.fixed(NOW.minusSeconds(86_400), ZoneOffset.UTC));
        ContextPacketConsumptionPort databaseReceipt = claim -> Mono.empty();
        fastNode.configureConsumptionPort(databaseReceipt);
        slowNode.configureConsumptionPort(databaseReceipt);

        StepVerifier.create(fastNode.claimDurableDelegation(
                        snapshot, fixture.childExecutionId(), handleId, "EXECUTE:" + HASH))
                .expectNext(packet)
                .verifyComplete();
        StepVerifier.create(slowNode.claimDurableDelegation(
                        snapshot, fixture.childExecutionId(), handleId, "EXECUTE:" + HASH))
                .expectNext(packet)
                .verifyComplete();
    }

    @Test
    void hardenedApprovalIsBoundToPreallocatedApprovalId() {
        Fixture fixture = fixture(false);
        UUID approvalId = UUID.randomUUID();
        Map<String, Object> checkpoint = Map.of("resume", Map.of("target", fixture.decision().target()));
        String checkpointDigest = service.approvalCheckpointDigest(checkpoint);
        AgentContextPacket packet = service.issueForApproval(
                fixture.decision(), fixture.state(), fixture.correlation().taskId(),
                approvalId, checkpointDigest
        ).block();

        assertThat(packet.schemaVersion()).isEqualTo(AgentContextPacket.HARDENED_SCHEMA_VERSION);
        assertThat(packet.delegationParentId()).isEqualTo(approvalId);
        assertThat(service.verifyApproval(
                packet, fixture.decision(), fixture.correlation().taskId(),
                fixture.correlation().sessionId(), "gpt-oss:20b", checkpointDigest, approvalId
        )).isEqualTo(packet);
        assertThatThrownBy(() -> service.verifyApproval(
                packet, fixture.decision(), fixture.correlation().taskId(),
                fixture.correlation().sessionId(), "gpt-oss:20b", checkpointDigest, UUID.randomUUID()
        )).isInstanceOf(AgentContextPacketException.class)
                .extracting(error -> ((AgentContextPacketException) error).failureCode())
                .isEqualTo(AgentContextPacketFailureCode.CONTEXT_PACKET_COORDINATE_MISMATCH);
    }

    @Test
    void childOuterSessionAndExhaustedSignedTokenBudgetFailClosed() {
        Fixture fixture = fixture(false);
        Map<String, Object> exhaustedPayload = new LinkedHashMap<>(fixture.state().context().payload());
        exhaustedPayload.put(AgentTurnContextBuilder.RUNTIME_BUDGET_KEY,
                new AgentRuntimeBudget(5, 5, 120, 1_000, 1_000));
        AgentRuntimeState exhausted = new AgentRuntimeState(
                fixture.state().request(),
                new AgentContext(fixture.correlation().sessionId(), "trace-parent", exhaustedPayload),
                fixture.state().catalog(), fixture.state().observations(), fixture.state().iteration());
        AgentContextPacket packet = service.issueForDelegation(
                fixture.decision(), exhausted, fixture.correlation().taskId(),
                fixture.childExecutionId(), "summarize"
        ).block();
        Map<String, Object> childPayload = new LinkedHashMap<>(
                service.attachToChildPayload(exhaustedPayload, packet));
        childPayload.put(AgentRuntimeCorrelationIds.CONTEXT_KEY,
                fixture.correlation().withExecutionId(
                        new AgentRuntimeCorrelationIds.ExecutionId(fixture.childExecutionId())));

        AgentContext wrongOuterSession = new AgentContext(UUID.randomUUID(), "trace-child", childPayload);
        assertThatThrownBy(() -> service.verifyChildContext(
                wrongOuterSession, fixture.decision().target()))
                .isInstanceOf(AgentContextPacketException.class)
                .extracting(error -> ((AgentContextPacketException) error).failureCode())
                .isEqualTo(AgentContextPacketFailureCode.CONTEXT_PACKET_COORDINATE_MISMATCH);

        AgentContext correct = new AgentContext(packet.sessionId(), "trace-child", childPayload);
        assertThatThrownBy(() -> AgentContextPacketScopeLimiter.limitBudget(
                new AgentRuntimeBudget(5, 5, 120, 5_000, 100), correct, NOW))
                .isInstanceOf(AgentContextPacketException.class)
                .extracting(error -> ((AgentContextPacketException) error).failureCode())
                .isEqualTo(AgentContextPacketFailureCode.CONTEXT_PACKET_BUDGET_EXHAUSTED);
    }

    private AgentContext childContext(
            Fixture fixture,
            AgentContextPacket packet,
            AgentRuntimeCorrelationIds correlation
    ) {
        Map<String, Object> payload = new LinkedHashMap<>(
                service.attachToChildPayload(fixture.state().context().payload(), packet));
        payload.put(AgentRuntimeCorrelationIds.CONTEXT_KEY, correlation);
        return new AgentContext(packet.sessionId(), "trace-child", payload);
    }

    private void assertCoordinateMismatch(org.assertj.core.api.ThrowableAssert.ThrowingCallable operation) {
        assertThatThrownBy(operation)
                .isInstanceOf(AgentContextPacketException.class)
                .extracting(error -> ((AgentContextPacketException) error).failureCode())
                .isEqualTo(AgentContextPacketFailureCode.CONTEXT_PACKET_COORDINATE_MISMATCH);
    }

    private void assertInvalidPayload(org.assertj.core.api.ThrowableAssert.ThrowingCallable operation) {
        assertThatThrownBy(operation)
                .isInstanceOf(AgentContextPacketException.class)
                .extracting(error -> ((AgentContextPacketException) error).failureCode())
                .isEqualTo(AgentContextPacketFailureCode.CONTEXT_PACKET_INVALID_PAYLOAD);
    }

    private String sha256(String value) throws Exception {
        return java.util.HexFormat.of().formatHex(
                MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8)));
    }

    private Fixture fixture(boolean withEvidence) {
        UUID sessionId = UUID.randomUUID();
        UUID branchId = UUID.randomUUID();
        UUID turnId = UUID.randomUUID();
        UUID taskId = UUID.randomUUID();
        UUID runId = UUID.randomUUID();
        UUID executionId = UUID.randomUUID();
        UUID workspaceId = UUID.randomUUID();
        UUID toolCallId = UUID.randomUUID();
        UUID childExecutionId = UUID.randomUUID();
        AgentRuntimeCorrelationIds correlation = AgentRuntimeCorrelationIds.forAcceptedTurn(
                new AgentRuntimeCorrelationIds.AcceptedTurnCoordinates(
                        new AgentRuntimeCorrelationIds.SessionId(sessionId),
                        new AgentRuntimeCorrelationIds.BranchId(branchId),
                        new AgentRuntimeCorrelationIds.TurnId(turnId)
                ),
                new AgentRuntimeCorrelationIds.TaskId(taskId),
                new AgentRuntimeCorrelationIds.RunId(runId),
                new AgentRuntimeCorrelationIds.ExecutionId(executionId),
                new AgentRuntimeCorrelationIds.WorkspaceId(workspaceId)
        ).withToolCallId(new AgentRuntimeCorrelationIds.ToolCallId(toolCallId));
        SourceHandle source = source(UUID.randomUUID(), UUID.randomUUID(), HASH);
        AgentRuntimeEvidenceRecord evidence = new AgentRuntimeEvidenceRecord(
                UUID.randomUUID(), runId, sessionId, branchId, turnId, toolCallId, 1,
                source.sourceId(), source.versionId(), "chunk-1", source.contentHash(),
                "bounded authorized excerpt", "c".repeat(64), EvidenceRetrievalMethod.VECTOR,
                0.93, Map.of("sourceDisplayName", source.displayName()), NOW,
                GroundingAssessment.legacyUnknown(NOW)
        );
        AgentRuntimeDecision decision = AgentRuntimeDecision.delegateTask(
                "read-only-checklist",
                Map.of("subtask", "summarize the source"),
                "delegate to a specialist"
        );
        AgentCapability capability = new AgentCapability(
                decision.target(), AgentCapabilityType.SYSTEM_AGENT, "read only child",
                CapabilityProfile.AGENT, true, false, false,
                CapabilityAvailability.available(), Map.of(), List.of("read-only")
        );
        AgentCapabilityCatalog catalog = new AgentCapabilityCatalog(
                1, CapabilityProfile.AGENT, NOW, List.of(capability), List.of()
        );
        AgentRuntimeIsolationEnvelope isolation = new AgentRuntimeIsolationEnvelope(
                sessionId, "user@example.test", "user-1", List.of("READER"),
                List.of("SOURCE_READ"), "tenant-a", "project-a",
                List.of("tenant-a"), List.of("project-a"), InteractionMode.AGENT,
                CapabilityProfile.AGENT, "chat"
        );
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put(AgentRuntimeCorrelationIds.CONTEXT_KEY, correlation);
        payload.put(AcceptedTurnSourceContext.CONTEXT_BOUND_SOURCES, List.of(source));
        payload.put(AgentTurnContextBuilder.ISOLATION_ENVELOPE_KEY, isolation);
        payload.put("authorizedReadScopes", List.of("source:read"));
        payload.put("authorizedWriteScopes", List.of());
        payload.put("authorizedProjectIds", List.of("project-a"));
        payload.put("authorizedTenantIds", List.of("tenant-a"));
        payload.put("requestIdentity", Map.of(
                "username", "user@example.test",
                "userId", "user-1",
                "trustLevel", RequestIdentity.TrustLevel.SERVER_INTERNAL.name(),
                "roles", List.of("READER"),
                "permissions", List.of("SOURCE_READ"),
                "basePermissions", List.of("SOURCE_READ"),
                "workflowGrantPermissions", List.of(),
                "workflowAclGrantProvenance", List.of(),
                "projectIds", List.of("project-a"),
                "tenantIds", List.of("tenant-a")
        ));
        payload.put(AgentTurnContextBuilder.RUNTIME_BUDGET_KEY,
                new AgentRuntimeBudget(5, 5, 120, 8_000, 1_000));
        List<AgentRuntimeObservation> observations = withEvidence
                ? List.of(new AgentRuntimeObservation(
                        "CALL_RAG", AgentRuntimeObservation.Status.SUCCESS, "retrieved",
                        Map.of(AgentRuntimeGroundedEvidenceCoordinator.OBSERVATION_COMMITTED_EVIDENCE_IDS,
                                List.of(evidence.evidenceId().toString()))
                ))
                : List.of();
        UniversalRequest request = new UniversalRequest(
                "summarize", sessionId, null, null, List.of(), null, null,
                List.of(), List.of(), List.of(), List.of(),
                "gpt-oss:20b", InteractionMode.AGENT
        );
        AgentRuntimeState state = new AgentRuntimeState(
                request, new AgentContext(sessionId, "trace-parent", payload), catalog,
                observations, 1
        );
        return new Fixture(state, decision, correlation, source, evidence, childExecutionId);
    }

    private static AgentWorkflowProperties properties(String keyId, String secret) {
        AgentWorkflowProperties properties = new AgentWorkflowProperties();
        properties.setAgentRuntimeV2Enabled(true);
        properties.setSourceRegistryEnabled(true);
        properties.setSignedContextPacketEnabled(true);
        properties.setSignedContextPacketKeyId(keyId);
        properties.setSignedContextPacketSecret(secret);
        properties.setSignedContextPacketTtlSeconds(300);
        properties.setSignedContextPacketMaxEvidence(8);
        properties.setSignedContextPacketMaxExcerptChars(512);
        return properties;
    }

    private static SourceHandle source(UUID sourceId, UUID versionId, String hash) {
        return new SourceHandle(
                sourceId, versionId, "requirements.txt", List.of("requirements"), hash,
                "text/plain", 256, SourceLifecycleStatus.READY, null, null,
                NOW.minusSeconds(60), NOW.minusSeconds(30)
        );
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> nestedMap(Map<String, Object> root, String key) {
        return (Map<String, Object>) root.get(key);
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> firstMap(Map<String, Object> root, String key) {
        return (Map<String, Object>) ((List<?>) root.get(key)).getFirst();
    }

    private record Fixture(
            AgentRuntimeState state,
            AgentRuntimeDecision decision,
            AgentRuntimeCorrelationIds correlation,
            SourceHandle source,
            AgentRuntimeEvidenceRecord evidence,
            UUID childExecutionId
    ) { }
}
