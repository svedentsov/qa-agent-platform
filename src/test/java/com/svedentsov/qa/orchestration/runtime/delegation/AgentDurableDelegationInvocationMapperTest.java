package com.svedentsov.qa.orchestration.runtime.delegation;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.agent.orchestration.security.WorkflowAclGrant;
import com.svedentsov.qa.agent.orchestration.security.WorkflowAclGrantResolver;
import com.svedentsov.qa.orchestration.dto.InteractionMode;
import com.svedentsov.qa.orchestration.dto.UniversalRequest;
import com.svedentsov.qa.orchestration.durability.QueueLease;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeContextKeys;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeCorrelationIds;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeIsolationEnvelope;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeState;
import com.svedentsov.qa.orchestration.runtime.AgentSubtaskService;
import com.svedentsov.qa.orchestration.runtime.AgentTurnContextBuilder;
import com.svedentsov.qa.orchestration.runtime.CapabilityProfile;
import com.svedentsov.qa.orchestration.runtime.contextpacket.AgentContextPacket;
import com.svedentsov.qa.orchestration.runtime.contextpacket.AgentContextPacketService;
import com.svedentsov.qa.orchestration.runtime.contextpacket.AgentDurableContextPacketSnapshot;
import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecision;
import com.svedentsov.qa.iam.domain.IamPermissionCatalog;
import com.svedentsov.qa.iam.security.AuthorizationResourceScope;
import com.svedentsov.qa.iam.security.BackgroundAuthorizationLease;
import com.svedentsov.qa.iam.security.BackgroundAuthorizationSnapshot;
import com.svedentsov.qa.shared.security.RequestIdentity;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import reactor.core.publisher.Mono;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AgentDurableDelegationInvocationMapperTest {

    private static final Instant NOW = Instant.parse("2026-07-14T06:00:00Z");

    @Test
    void stableCoordinatesAreDeterministicKindAndSlotSpecific() {
        Fixture fixture = fixture(true);

        AgentDurableDelegationInvocationMapper.StableInvocationCoordinates direct =
                fixture.mapper().stableCoordinates(fixture.state(), DelegationKind.DIRECT_CHILD, null);
        AgentDurableDelegationInvocationMapper.StableInvocationCoordinates repeated =
                fixture.mapper().stableCoordinates(fixture.state(), DelegationKind.DIRECT_CHILD, null);
        AgentDurableDelegationInvocationMapper.StableInvocationCoordinates background =
                fixture.mapper().stableCoordinates(fixture.state(), DelegationKind.BACKGROUND_CHILD, null);
        AgentDurableDelegationInvocationMapper.StableInvocationCoordinates parallel0 =
                fixture.mapper().stableCoordinates(fixture.state(), DelegationKind.PARALLEL_CHILD, 0);
        AgentDurableDelegationInvocationMapper.StableInvocationCoordinates parallel1 =
                fixture.mapper().stableCoordinates(fixture.state(), DelegationKind.PARALLEL_CHILD, 1);
        AgentDurableDelegationInvocationMapper.StableInvocationCoordinates group =
                fixture.mapper().stableCoordinates(fixture.state(), DelegationKind.PARALLEL_GROUP, null);

        assertThat(direct).isEqualTo(repeated);
        assertThat(List.of(direct.stableKey(), background.stableKey(), parallel0.stableKey(),
                parallel1.stableKey(), group.stableKey())).doesNotHaveDuplicates();
        assertThat(List.of(direct.childExecutionId(), background.childExecutionId(),
                parallel0.childExecutionId(), parallel1.childExecutionId())).doesNotHaveDuplicates();
        assertThat(List.of(direct.childRunId(), background.childRunId(),
                parallel0.childRunId(), parallel1.childRunId())).doesNotHaveDuplicates();
        assertThat(List.of(direct, background, parallel0, parallel1))
                .allSatisfy(coordinates -> {
                    assertThat(coordinates.childRunId()).isNotEqualTo(coordinates.childExecutionId());
                    assertThat(coordinates.childRunId()).isNotEqualTo(fixture.correlation().runId());
                });
        assertThat(group.childRunId()).isNull();
        assertThat(group.childExecutionId()).isNull();
        assertThat(direct.stableKey()).startsWith("delegation:v1:").endsWith(":DIRECT_CHILD:single");
        assertThat(parallel1.stableKey()).endsWith(":PARALLEL_CHILD:1");
    }

    @Test
    void stableCoordinatesRejectMissingOrAmbiguousCoordinates() {
        Fixture fixture = fixture(true);
        AgentRuntimeState noCorrelation = new AgentRuntimeState(null, new AgentContext(Map.of()), null, List.of(), 0);
        AgentRuntimeCorrelationIds withoutToolCall = AgentRuntimeCorrelationIds.forAcceptedTurn(
                new AgentRuntimeCorrelationIds.AcceptedTurnCoordinates(
                        new AgentRuntimeCorrelationIds.SessionId(id("session-no-tool")),
                        new AgentRuntimeCorrelationIds.BranchId(id("branch-no-tool")),
                        new AgentRuntimeCorrelationIds.TurnId(id("turn-no-tool"))),
                new AgentRuntimeCorrelationIds.TaskId(id("task-no-tool")),
                new AgentRuntimeCorrelationIds.RunId(id("run-no-tool")),
                new AgentRuntimeCorrelationIds.ExecutionId(id("execution-no-tool")),
                null);
        AgentRuntimeState missingTool = new AgentRuntimeState(null,
                new AgentContext(Map.of(AgentRuntimeCorrelationIds.CONTEXT_KEY, withoutToolCall)),
                null, List.of(), 0);

        assertThatThrownBy(() -> fixture.mapper().stableCoordinates(null, DelegationKind.DIRECT_CHILD, null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("typed execution and tool-call");
        assertThatThrownBy(() -> fixture.mapper().stableCoordinates(noCorrelation, DelegationKind.DIRECT_CHILD, null))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> fixture.mapper().stableCoordinates(missingTool, DelegationKind.DIRECT_CHILD, null))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> fixture.mapper().stableCoordinates(fixture.state(), null, null))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> fixture.mapper().stableCoordinates(
                fixture.state(), DelegationKind.PARALLEL_CHILD, null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("non-negative index");
        assertThatThrownBy(() -> fixture.mapper().stableCoordinates(
                fixture.state(), DelegationKind.PARALLEL_CHILD, -1))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> fixture.mapper().stableCoordinates(
                fixture.state(), DelegationKind.DIRECT_CHILD, 0))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("reserved");
    }

    @Test
    void directChildCommandRoundTripsThroughTheDurableClaim() {
        Fixture fixture = fixture(true);
        AgentDurableDelegationInvocationMapper.StableInvocationCoordinates stable =
                fixture.mapper().stableCoordinates(fixture.state(), DelegationKind.DIRECT_CHILD, null);
        AgentContext childContext = childContext(
                fixture, stable.childRunId(), stable.childExecutionId(), true);
        AgentContextPacket packet = packet(fixture, stable.childExecutionId(), new AgentContextPacket.RemainingBudget(
                12, 8, 9_000, 4_000, true, NOW.plusSeconds(90)));
        AgentDurableContextPacketSnapshot snapshot = snapshot(packet);
        when(fixture.packetService().verifyChildContext(childContext, fixture.target())).thenReturn(packet);
        when(fixture.packetService().durableSnapshot(packet)).thenReturn(snapshot);
        when(fixture.packetService().verifyClaimedDurableSnapshot(any())).thenReturn(packet);
        when(fixture.packetService().attachClaimedToChildPayload(anyMap(), eq(packet)))
                .thenAnswer(invocation -> Map.copyOf(invocation.getArgument(0)));
        when(fixture.packetService().verifyClaimedChildContext(any(AgentContext.class), eq(fixture.target())))
                .thenReturn(packet);

        DelegationCommand command = fixture.mapper().childCommand(
                DelegationKind.DIRECT_CHILD,
                fixture.decision(),
                fixture.state(),
                fixture.correlation().executionId(),
                stable.childExecutionId(),
                childContext,
                " runtime query ",
                " request context ",
                " delegated subtask ",
                id("parent-handle"),
                null,
                null,
                NOW,
                4);

        assertThat(command.delegationKey()).isEqualTo(stable.stableKey());
        assertThat(command.kind()).isEqualTo(DelegationKind.DIRECT_CHILD);
        assertThat(command.context()).isEqualTo(new DelegationContextEnvelope(
                snapshot.canonicalJson(), snapshot.digest(), snapshot.keyId(), snapshot.expiresAt(),
                snapshot.schemaVersion()));
        assertThat(command.commandJson()).doesNotContain("plain-secret");
        assertThat(command.commandJson())
                .contains("\"schemaVersion\":\"3.0\"")
                .contains("\"childRunId\":\"" + stable.childRunId() + "\"");
        assertThat(command.commandSchemaVersion()).isEqualTo(3);
        assertThat(command.requestFingerprint()).hasSize(64);

        DelegationClaim claim = claim(command);
        AgentDurableDelegationInvocationMapper.RestoredInvocation restored = fixture.mapper().restore(claim);

        assertThat(restored.handleId()).isEqualTo(claim.handleId());
        assertThat(restored.target()).isEqualTo(fixture.target());
        assertThat(restored.parentExecutionId()).isEqualTo(fixture.correlation().executionId());
        assertThat(restored.childRunId()).isEqualTo(stable.childRunId());
        assertThat(restored.childExecutionId()).isEqualTo(stable.childExecutionId());
        assertThat(AgentRuntimeCorrelationIds.from(restored.context()).runId())
                .isEqualTo(stable.childRunId());
        assertThat(restored.request().query()).isEqualTo("runtime query");
        assertThat(restored.request().context()).isEqualTo("request context");
        assertThat(restored.request().ragOptions()).isEqualTo(new UniversalRequest.RagOptions(null, 4, 0.73));
        assertThat(restored.decision().target()).isEqualTo(fixture.target());
        assertThat(restored.accessLease()).isEqualTo(
                fixture.state().context().payload().get(AgentTurnContextBuilder.IAM_ACCESS_LEASE_KEY));
        assertThat(restored.context().payload())
                .containsEntry("safe", "value")
                .containsEntry(AgentSubtaskService.DELEGATED_APPROVAL_SATISFIED_KEY, true)
                .containsEntry(AgentSubtaskService.DELEGATED_APPROVAL_TARGET_KEY, fixture.target())
                .containsEntry(AgentRuntimeContextKeys.SUBTASK, "delegated subtask");
    }

    @Test
    void claimedRestoreRevalidatesAclBeforeReconstructingTheInvocation() {
        Fixture fixture = fixture(true);
        AgentDurableDelegationInvocationMapper.StableInvocationCoordinates stable =
                fixture.mapper().stableCoordinates(fixture.state(), DelegationKind.BACKGROUND_CHILD, null);
        AgentContext childContext = childContext(
                fixture, stable.childRunId(), stable.childExecutionId(), false);
        AgentContextPacket packet = packet(fixture, stable.childExecutionId(), new AgentContextPacket.RemainingBudget(
                2, 3, 4_000, 0, false, NOW.plusSeconds(60)));
        AgentDurableContextPacketSnapshot snapshot = snapshot(packet);
        when(fixture.packetService().verifyChildContext(childContext, fixture.target())).thenReturn(packet);
        when(fixture.packetService().durableSnapshot(packet)).thenReturn(snapshot);
        when(fixture.packetService().claimDurableDelegation(
                any(), eq(stable.childExecutionId()), any(), any())).thenReturn(Mono.just(packet));
        when(fixture.packetService().verifyClaimedDurableSnapshot(any())).thenReturn(packet);
        when(fixture.packetService().attachClaimedToChildPayload(anyMap(), eq(packet)))
                .thenAnswer(invocation -> Map.copyOf(invocation.getArgument(0)));
        when(fixture.packetService().verifyClaimedChildContext(any(), eq(fixture.target()))).thenReturn(packet);

        DelegationCommand command = fixture.mapper().childCommand(
                DelegationKind.BACKGROUND_CHILD, fixture.decision(), fixture.state(),
                fixture.correlation().executionId(), stable.childExecutionId(), childContext,
                "query", "context", "subtask", null, null, null, NOW, 2);

        AgentDurableDelegationInvocationMapper.RestoredInvocation restored =
                fixture.mapper().restoreClaimed(claim(command)).block();

        assertThat(restored).isNotNull();
        verify(fixture.packetService()).revalidateCurrentAcl(packet, fixture.aclResolver());
    }

    @Test
    void childAndGroupCommandsRejectTamperedCoordinatesBeforePersistence() {
        Fixture fixture = fixture(true);
        AgentDurableDelegationInvocationMapper.StableInvocationCoordinates stable =
                fixture.mapper().stableCoordinates(fixture.state(), DelegationKind.DIRECT_CHILD, null);
        AgentContext exactChild = childContext(
                fixture, stable.childRunId(), stable.childExecutionId(), false);

        assertThatThrownBy(() -> fixture.mapper().childCommand(
                DelegationKind.PARALLEL_GROUP, fixture.decision(), fixture.state(),
                fixture.correlation().executionId(), stable.childExecutionId(), exactChild,
                "q", "c", "s", null, null, null, NOW, 1))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("does not support");
        assertThatThrownBy(() -> fixture.mapper().childCommand(
                DelegationKind.DIRECT_CHILD, fixture.decision(), fixture.state(), id("wrong-parent"),
                stable.childExecutionId(), exactChild, "q", "c", "s", null, null, null, NOW, 1))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("parent execution differs");
        assertThatThrownBy(() -> fixture.mapper().childCommand(
                DelegationKind.DIRECT_CHILD, fixture.decision(), fixture.state(),
                fixture.correlation().executionId(), id("wrong-child"), exactChild,
                "q", "c", "s", null, null, null, NOW, 1))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("stable invocation identity");

        DelegationCommand group = fixture.mapper().parallelGroupCommand(
                fixture.state(), fixture.correlation().executionId(), 3, NOW, 5);
        assertThat(group.kind()).isEqualTo(DelegationKind.PARALLEL_GROUP);
        assertThat(group.target()).isNull();
        assertThat(group.context()).isNull();
        assertThat(group.topology().expectedChildCount()).isEqualTo(3);
        assertThat(group.requestFingerprint()).hasSize(64);

        assertThatThrownBy(() -> fixture.mapper().parallelGroupCommand(
                fixture.state(), id("wrong-parent-2"), 1, NOW, 1))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> fixture.mapper().parallelGroupCommand(
                fixture.state(), fixture.correlation().executionId(), 0, NOW, 1))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("expectedChildCount");
    }

    @Test
    void restoreRejectsVersionFingerprintAndCoordinateTampering() {
        Fixture fixture = fixture(true);
        AgentDurableDelegationInvocationMapper.StableInvocationCoordinates stable =
                fixture.mapper().stableCoordinates(fixture.state(), DelegationKind.DIRECT_CHILD, null);
        AgentContext childContext = childContext(
                fixture, stable.childRunId(), stable.childExecutionId(), false);
        AgentContextPacket packet = packet(fixture, stable.childExecutionId(), new AgentContextPacket.RemainingBudget(
                1, 1, 1_000, 1, true, NOW.plusSeconds(30)));
        AgentDurableContextPacketSnapshot snapshot = snapshot(packet);
        when(fixture.packetService().verifyChildContext(childContext, fixture.target())).thenReturn(packet);
        when(fixture.packetService().durableSnapshot(packet)).thenReturn(snapshot);
        DelegationCommand command = fixture.mapper().childCommand(
                DelegationKind.DIRECT_CHILD, fixture.decision(), fixture.state(),
                fixture.correlation().executionId(), stable.childExecutionId(), childContext,
                "q", "c", "s", null, null, null, NOW, 2);
        DelegationClaim exact = claim(command);

        DelegationClaim wrongVersion = new DelegationClaim(
                exact.handleId(), exact.delegationKey(), exact.kind(), exact.parent(), exact.topology(), exact.target(),
                exact.commandJson(), exact.commandSchemaVersion() + 1, exact.commandFingerprint(),
                exact.context(), exact.lease(), null, 1, 2);
        DelegationClaim wrongFingerprint = new DelegationClaim(
                exact.handleId(), exact.delegationKey(), exact.kind(), exact.parent(), exact.topology(), exact.target(),
                exact.commandJson(), exact.commandSchemaVersion(), "0".repeat(64), exact.context(), exact.lease(), null, 1, 2);
        DelegationParentCoordinates wrongParent = new DelegationParentCoordinates(
                exact.parent().parentExecutionId(), exact.parent().sessionId(), exact.parent().branchId(),
                exact.parent().turnId(), exact.parent().turnId(), id("tampered-run"), exact.parent().taskId());
        DelegationClaim wrongCoordinates = new DelegationClaim(
                exact.handleId(), exact.delegationKey(), exact.kind(), wrongParent, exact.topology(), exact.target(),
                exact.commandJson(), exact.commandSchemaVersion(), exact.commandFingerprint(), exact.context(),
                exact.lease(), null, 1, 2);

        assertThatThrownBy(() -> fixture.mapper().restore(wrongVersion))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("unsupported");
        assertThatThrownBy(() -> fixture.mapper().restore(wrongFingerprint))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("fingerprint mismatch");
        assertThatThrownBy(() -> fixture.mapper().restore(wrongCoordinates))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("coordinates mismatch");
    }

    @Test
    void authorityEquivalenceComparesSignedAuthorityAndBudgets() {
        Fixture fixture = fixture(true);
        AgentDurableDelegationInvocationMapper.StableInvocationCoordinates stable =
                fixture.mapper().stableCoordinates(fixture.state(), DelegationKind.DIRECT_CHILD, null);
        AgentContext childContext = childContext(
                fixture, stable.childRunId(), stable.childExecutionId(), false);
        AgentContextPacket packet = packet(fixture, stable.childExecutionId(), new AgentContextPacket.RemainingBudget(
                4, 5, 6_000, 7_000, true, NOW.plusSeconds(60)));
        AgentDurableContextPacketSnapshot snapshot = snapshot(packet);
        when(fixture.packetService().verifyChildContext(childContext, fixture.target())).thenReturn(packet);
        when(fixture.packetService().durableSnapshot(packet)).thenReturn(snapshot);
        DelegationCommand command = fixture.mapper().childCommand(
                DelegationKind.DIRECT_CHILD, fixture.decision(), fixture.state(),
                fixture.correlation().executionId(), stable.childExecutionId(), childContext,
                "q", "c", "s", null, null, null, NOW, 2);
        DelegationCommandSnapshot existing = snapshot(command);

        when(fixture.packetService().verifyDurableSnapshot(any())).thenReturn(packet);
        assertThat(fixture.mapper().authorityEquivalent(command, existing)).isTrue();
        assertThat(fixture.mapper().authorityEquivalent(null, existing)).isFalse();
        assertThat(fixture.mapper().authorityEquivalent(command, null)).isFalse();
        DelegationCommandSnapshot contextFree = mock(DelegationCommandSnapshot.class);
        when(contextFree.handle()).thenReturn(existing.handle());
        when(contextFree.context()).thenReturn(null);
        assertThat(fixture.mapper().authorityEquivalent(command, contextFree)).isFalse();

        DelegationHandle differentKeyHandle = new DelegationHandle(
                existing.handle().handleId(), "different-key", existing.handle().requestFingerprint(),
                existing.handle().kind(), existing.handle().parent(), existing.handle().topology(),
                existing.handle().target(), existing.handle().commandFingerprint(), existing.handle().status(),
                existing.handle().availableAt(), existing.handle().attemptCount(), existing.handle().maxAttempts(),
                existing.handle().createdAt(), existing.handle().updatedAt(), existing.handle().completedAt(),
                existing.handle().optimisticVersion());
        assertThat(fixture.mapper().authorityEquivalent(command,
                new DelegationCommandSnapshot(differentKeyHandle, existing.commandJson(), 1, existing.context())))
                .isFalse();

        AgentContextPacket smallerBudget = packet(fixture, stable.childExecutionId(),
                new AgentContextPacket.RemainingBudget(3, 5, 6_000, 7_000, true, NOW.plusSeconds(60)));
        when(fixture.packetService().verifyDurableSnapshot(any())).thenReturn(packet, smallerBudget);
        assertThat(fixture.mapper().authorityEquivalent(command, existing)).isFalse();
    }

    @Test
    void authorityEquivalenceRejectsEveryIndependentCommandAndSignedAuthorityMismatch() {
        Fixture fixture = fixture(true);
        AgentDurableDelegationInvocationMapper.StableInvocationCoordinates stable =
                fixture.mapper().stableCoordinates(fixture.state(), DelegationKind.DIRECT_CHILD, null);
        AgentContext childContext = childContext(
                fixture, stable.childRunId(), stable.childExecutionId(), false);
        AgentContextPacket packet = packet(fixture, stable.childExecutionId(), new AgentContextPacket.RemainingBudget(
                4, 5, 6_000, 7_000, true, NOW.plusSeconds(60)));
        when(fixture.packetService().verifyChildContext(childContext, fixture.target())).thenReturn(packet);
        when(fixture.packetService().durableSnapshot(packet)).thenReturn(snapshot(packet));
        DelegationCommand command = fixture.mapper().childCommand(
                DelegationKind.DIRECT_CHILD, fixture.decision(), fixture.state(),
                fixture.correlation().executionId(), stable.childExecutionId(), childContext,
                "q", "c", "s", null, null, null, NOW, 2);
        DelegationCommandSnapshot existing = snapshot(command);

        DelegationCommandSnapshot handleFree = mock(DelegationCommandSnapshot.class);
        when(handleFree.handle()).thenReturn(null);
        assertThat(fixture.mapper().authorityEquivalent(command, handleFree)).isFalse();
        DelegationCommand contextFreeCommand = spy(command);
        doReturn(null).when(contextFreeCommand).context();
        assertThat(fixture.mapper().authorityEquivalent(contextFreeCommand, existing)).isFalse();
        assertHandleAuthorityMismatch(fixture, command, existing,
                changed -> doReturn(DelegationKind.BACKGROUND_CHILD).when(changed).kind());
        assertHandleAuthorityMismatch(fixture, command, existing, changed -> {
            DelegationParentCoordinates exact = changed.parent();
            DelegationParentCoordinates parent = new DelegationParentCoordinates(
                    UUID.randomUUID(), exact.sessionId(), exact.branchId(), exact.turnId(),
                    exact.parentMessageId(), exact.parentRunId(), exact.taskId());
            doReturn(parent).when(changed).parent();
        });
        assertHandleAuthorityMismatch(fixture, command, existing,
                changed -> doReturn("other-agent").when(changed).target());
        assertHandleAuthorityMismatch(fixture, command, existing,
                changed -> doReturn("c".repeat(64)).when(changed).commandFingerprint());
        DelegationCommandSnapshot differentJson = new DelegationCommandSnapshot(
                existing.handle(), "{\"different\":true}", existing.commandSchemaVersion(), existing.context());
        assertThat(fixture.mapper().authorityEquivalent(command, differentJson)).isFalse();

        assertPersistedAuthorityMismatch(fixture, command, existing, packet,
                changed -> doReturn(AgentContextPacket.Purpose.APPROVAL_RESUME).when(changed).purpose());
        assertPersistedAuthorityMismatch(fixture, command, existing, packet,
                changed -> doReturn(UUID.randomUUID()).when(changed).sessionId());
        assertPersistedAuthorityMismatch(fixture, command, existing, packet,
                changed -> doReturn(UUID.randomUUID()).when(changed).branchId());
        assertPersistedAuthorityMismatch(fixture, command, existing, packet,
                changed -> doReturn(UUID.randomUUID()).when(changed).turnId());
        assertPersistedAuthorityMismatch(fixture, command, existing, packet,
                changed -> doReturn(UUID.randomUUID()).when(changed).taskId());
        assertPersistedAuthorityMismatch(fixture, command, existing, packet,
                changed -> doReturn(UUID.randomUUID()).when(changed).parentRunId());
        assertPersistedAuthorityMismatch(fixture, command, existing, packet,
                changed -> doReturn(UUID.randomUUID()).when(changed).parentExecutionId());
        assertPersistedAuthorityMismatch(fixture, command, existing, packet,
                changed -> doReturn(UUID.randomUUID()).when(changed).delegationParentId());
        assertPersistedAuthorityMismatch(fixture, command, existing, packet,
                changed -> doReturn(UUID.randomUUID()).when(changed).parentToolCallId());
        assertPersistedAuthorityMismatch(fixture, command, existing, packet,
                changed -> doReturn(UUID.randomUUID()).when(changed).childExecutionId());
        assertPersistedAuthorityMismatch(fixture, command, existing, packet,
                changed -> doReturn(UUID.randomUUID()).when(changed).workspaceId());
        assertPersistedAuthorityMismatch(fixture, command, existing, packet,
                changed -> doReturn("other-agent").when(changed).delegatedTarget());
        assertPersistedAuthorityMismatch(fixture, command, existing, packet,
                changed -> doReturn(List.of(mock(AgentContextPacket.SourceGrant.class)))
                        .when(changed).allowedSources());
        assertPersistedAuthorityMismatch(fixture, command, existing, packet,
                changed -> doReturn(List.of(mock(AgentContextPacket.EvidenceGrant.class)))
                        .when(changed).evidence());
        assertPersistedAuthorityMismatch(fixture, command, existing, packet,
                changed -> doReturn(mock(AgentContextPacket.AclScope.class)).when(changed).aclScope());
        assertPersistedAuthorityMismatch(fixture, command, existing, packet,
                changed -> doReturn(List.of("other-capability")).when(changed).capabilityScope());
        assertPersistedAuthorityMismatch(fixture, command, existing, packet,
                changed -> doReturn(List.of("other-tool")).when(changed).toolsetScope());
        assertPersistedAuthorityMismatch(fixture, command, existing, packet,
                changed -> doReturn(new AgentContextPacket.RemainingBudget(
                        4, 4, 6_000, 7_000, true, NOW.plusSeconds(60))).when(changed).remainingBudget());
        assertPersistedAuthorityMismatch(fixture, command, existing, packet,
                changed -> doReturn(new AgentContextPacket.RemainingBudget(
                        4, 5, 5_999, 7_000, true, NOW.plusSeconds(60))).when(changed).remainingBudget());
        assertPersistedAuthorityMismatch(fixture, command, existing, packet,
                changed -> doReturn(new AgentContextPacket.RemainingBudget(
                        4, 5, 6_000, 6_999, true, NOW.plusSeconds(60))).when(changed).remainingBudget());
        assertFreshAuthorityMismatch(fixture, command, existing, packet,
                changed -> doReturn(true).when(changed).allowScopeExpansion());
        assertPersistedAuthorityMismatch(fixture, command, existing, packet,
                changed -> doReturn(true).when(changed).allowScopeExpansion());
    }

    @Test
    void existingAuthorityRevalidationReconstructsIdentityAndWorkflowGrant() {
        Fixture fixture = fixture(true);
        AgentDurableDelegationInvocationMapper.StableInvocationCoordinates stable =
                fixture.mapper().stableCoordinates(fixture.state(), DelegationKind.DIRECT_CHILD, null);
        AgentContextPacket packet = packet(fixture, stable.childExecutionId(), new AgentContextPacket.RemainingBudget(
                1, 1, 1_000, 1_000, true, NOW.plusSeconds(60)));
        AgentDurableContextPacketSnapshot context = snapshot(packet);
        DelegationCommandSnapshot existing = bareSnapshot(fixture, stable.childExecutionId(), context);
        when(fixture.packetService().verifyDurableSnapshot(any())).thenReturn(packet);

        Map<String, Object> identity = new LinkedHashMap<>();
        identity.put("username", " qa-user ");
        identity.put("userId", " 42 ");
        identity.put("roles", List.of("qa", "reviewer"));
        identity.put("basePermissions", "assistant:run");
        identity.put("projectIds", List.of("project-a"));
        identity.put("tenantIds", List.of("tenant-a"));
        identity.put("trustLevel", "NOT_A_LEVEL");
        identity.put("workflowGrantPermissions", List.of("assistant:approve"));
        identity.put("workflowAclGrantProvenance", List.of("ticket:1"));
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("requestIdentity", identity);
        payload.put("authorizedReadScopes", "workspace:read");
        payload.put("authorizedWriteScopes", List.of("workspace:write"));
        AgentRuntimeState state = new AgentRuntimeState(null, new AgentContext(payload), null, List.of(), 0);

        fixture.mapper().verifyExistingAuthority(existing, state);

        ArgumentCaptor<RequestIdentity> identityCaptor = ArgumentCaptor.forClass(RequestIdentity.class);
        ArgumentCaptor<WorkflowAclGrant> grantCaptor = ArgumentCaptor.forClass(WorkflowAclGrant.class);
        verify(fixture.packetService()).verifyCurrentAcl(eq(packet), identityCaptor.capture(), grantCaptor.capture());
        assertThat(identityCaptor.getValue().username()).isEqualTo("qa-user");
        assertThat(identityCaptor.getValue().permissions()).containsExactly("assistant:run");
        assertThat(identityCaptor.getValue().trustLevel()).isEqualTo(RequestIdentity.TrustLevel.CLIENT_ASSERTED);
        assertThat(grantCaptor.getValue().permissions()).containsExactly("assistant:approve");
        assertThat(grantCaptor.getValue().readScopes()).containsExactly("workspace:read");
        assertThat(grantCaptor.getValue().writeScopes()).containsExactly("workspace:write");

        assertThatThrownBy(() -> fixture.mapper().verifyExistingAuthority(null, state))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("no signed context");
    }

    @Test
    void constructorsRejectMissingMandatoryCollaborators() {
        AgentContextPacketService packetService = mock(AgentContextPacketService.class);
        assertThatThrownBy(() -> new AgentDurableDelegationInvocationMapper(null, packetService))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> new AgentDurableDelegationInvocationMapper(new ObjectMapper(), null))
                .isInstanceOf(NullPointerException.class);
    }

    @Test
    void scalarContextSerializationAndRecordHelpersCoverNullFallbackRedactionAndInvalidValues() {
        Fixture fixture = fixture(true);
        AgentDurableDelegationInvocationMapper mapper = fixture.mapper();
        AgentRuntimeIsolationEnvelope envelope = new AgentRuntimeIsolationEnvelope(
                UUID.randomUUID(), "user", "id", List.of("QA"), List.of("assistant:run"),
                "tenant", "project", List.of("tenant"), List.of("project"), InteractionMode.AGENT,
                CapabilityProfile.AGENT, "source", "mode", "a".repeat(64), "USER");
        AgentContext context = new AgentContext(Map.of(
                AgentTurnContextBuilder.ISOLATION_ENVELOPE_KEY, envelope,
                "number", -2,
                "stringNumber", "4",
                "badNumber", "bad",
                "boolean", true,
                "stringBoolean", "true",
                "text", " secret=abc "));

        assertThat((Object) invokeStatic("isolation", new Class<?>[]{AgentContext.class}, (Object) null)).isNull();
        assertThat((Object) invokeStatic("isolation", new Class<?>[]{AgentContext.class}, context)).isEqualTo(envelope);
        assertThat((Object) invokeStatic("value", new Class<?>[]{AgentContext.class, String.class}, null, "x")).isNull();
        assertThat((Object) invokeStatic("value", new Class<?>[]{AgentContext.class, String.class}, context, "number"))
                .isEqualTo(-2);

        assertThat(this.<Map<String, Object>>invokeStatic("map", new Class<?>[]{Object.class}, "bad")).isEmpty();
        assertThat(this.<Map<String, Object>>invokeStatic("map", new Class<?>[]{Object.class},
                Map.of(7, "value", "password", "plain-secret")))
                .containsEntry("7", "value")
                .doesNotContainValue("plain-secret");
        assertThat(this.<Map<String, Object>>invokeStatic("stringMap", new Class<?>[]{Object.class}, "bad"))
                .isEmpty();
        assertThat(this.<Map<String, Object>>invokeStatic("stringMap", new Class<?>[]{Object.class},
                Map.of(7, "value"))).containsEntry("7", "value");

        assertThat(this.<List<String>>invokeStatic("strings", new Class<?>[]{Object.class}, (Object) null)).isEmpty();
        assertThat(this.<List<String>>invokeStatic("strings", new Class<?>[]{Object.class}, 3))
                .containsExactly("3");
        List<Object> collection = new java.util.ArrayList<>();
        collection.add(null);
        collection.add(" ");
        collection.add("x");
        assertThat(this.<List<String>>invokeStatic("strings", new Class<?>[]{Object.class}, collection))
                .containsExactly("x");
        assertThat((String) invokeStatic("nullableText", new Class<?>[]{Object.class}, (Object) null)).isNull();
        assertThat((String) invokeStatic("nullableText", new Class<?>[]{Object.class}, " ")).isNull();
        assertThat((String) invokeStatic("nullableText", new Class<?>[]{Object.class}, " value ")).isEqualTo("value");

        assertThat((Object) invokeStatic("trustLevel", new Class<?>[]{Object.class}, (Object) null))
                .isEqualTo(RequestIdentity.TrustLevel.CLIENT_ASSERTED);
        assertThat((Object) invokeStatic("trustLevel", new Class<?>[]{Object.class}, "SERVER_INTERNAL"))
                .isEqualTo(RequestIdentity.TrustLevel.SERVER_INTERNAL);
        assertThat((Object) invokeStatic("trustLevel", new Class<?>[]{Object.class}, "BAD"))
                .isEqualTo(RequestIdentity.TrustLevel.CLIENT_ASSERTED);
        assertThat((Integer) invokeStatic("integer",
                new Class<?>[]{AgentContext.class, String.class, int.class}, context, "number", 9)).isZero();
        assertThat((Integer) invokeStatic("integer",
                new Class<?>[]{AgentContext.class, String.class, int.class}, context, "stringNumber", 9)).isEqualTo(4);
        assertThat((Integer) invokeStatic("integer",
                new Class<?>[]{AgentContext.class, String.class, int.class}, context, "badNumber", 9)).isEqualTo(9);
        assertThat((Integer) invokeStatic("integer",
                new Class<?>[]{AgentContext.class, String.class, int.class}, context, "missing", 9)).isEqualTo(9);
        assertThat((Boolean) invokeStatic("bool", new Class<?>[]{AgentContext.class, String.class}, context, "boolean"))
                .isTrue();
        assertThat((Boolean) invokeStatic("bool", new Class<?>[]{AgentContext.class, String.class}, context,
                "stringBoolean")).isTrue();
        assertThat((Boolean) invokeStatic("bool", new Class<?>[]{AgentContext.class, String.class}, context, "missing"))
                .isFalse();
        assertThat((String) invokeStatic("text", new Class<?>[]{AgentContext.class, String.class}, context, "missing"))
                .isNull();
        assertThat((String) invokeStatic("text", new Class<?>[]{AgentContext.class, String.class}, context, "text"))
                .doesNotContain("abc");

        assertThat((String) invokeStatic("requireText",
                new Class<?>[]{String.class, String.class}, " value ", "field")).isEqualTo("value");
        assertThatThrownBy(() -> invokeStatic("requireText",
                new Class<?>[]{String.class, String.class}, " ", "field")).isInstanceOf(IllegalArgumentException.class);
        Map<String, Object> values = new LinkedHashMap<>();
        invokeStatic("putIfText", new Class<?>[]{Map.class, String.class, String.class}, values, "a", " ");
        invokeStatic("putIfText", new Class<?>[]{Map.class, String.class, String.class}, values, "b", "value");
        assertThat(values).containsOnly(Map.entry("b", "value"));
        assertThat((Object) invokeStatic("enumValue", new Class<?>[]{Class.class, String.class}, DelegationKind.class, null))
                .isNull();
        assertThat((Object) invokeStatic("enumValue", new Class<?>[]{Class.class, String.class},
                DelegationKind.class, "DIRECT_CHILD")).isEqualTo(DelegationKind.DIRECT_CHILD);
        assertThat((Object) invokeStatic("enumValue", new Class<?>[]{Class.class, String.class}, DelegationKind.class, "BAD"))
                .isNull();

        assertThat((String) invokeStatic("sha256", new Class<?>[]{String.class}, "value")).hasSize(64);
        assertThat((String) invoke(mapper, "write", new Class<?>[]{Object.class}, Map.of("a", 1)))
                .isEqualTo("{\"a\":1}");
        assertThat(this.<Map<String, Object>>invoke(mapper, "read",
                new Class<?>[]{String.class, Class.class}, "{\"a\":1}", Map.class)).containsEntry("a", 1);
        assertThatThrownBy(() -> invoke(mapper, "read",
                new Class<?>[]{String.class, Class.class}, "{", Map.class)).isInstanceOf(IllegalArgumentException.class);

        assertThatThrownBy(() -> new AgentDurableDelegationInvocationMapper.StableInvocationCoordinates(
                " ", null, null))
                .isInstanceOf(IllegalArgumentException.class);
        UUID conflated = UUID.randomUUID();
        assertThatThrownBy(() -> new AgentDurableDelegationInvocationMapper.StableInvocationCoordinates(
                "stable", conflated, conflated))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("independent");
    }

    @Test
    void packetChildAndDurableClaimCoordinatesRejectEveryIndependentMismatch() {
        Fixture fixture = fixture(true);
        AgentDurableDelegationInvocationMapper.StableInvocationCoordinates stable =
            fixture.mapper().stableCoordinates(fixture.state(), DelegationKind.DIRECT_CHILD, null);
        UUID childExecutionId = stable.childExecutionId();
        AgentContext childContext = childContext(
                fixture, stable.childRunId(), childExecutionId, false);
        AgentRuntimeCorrelationIds childCorrelation = AgentRuntimeCorrelationIds.from(childContext);
        AgentContextPacket packet = packet(fixture, childExecutionId,
            new AgentContextPacket.RemainingBudget(2, 3, 4_000, 5_000, true, NOW.plusSeconds(60)));

        invokeStatic("validatePacket", new Class<?>[]{
            AgentContextPacket.class, AgentRuntimeCorrelationIds.class,
            UUID.class, UUID.class, String.class
        }, packet, fixture.correlation(), fixture.correlation().executionId(),
            childExecutionId, fixture.target());
        assertPacketRejected(fixture, packet, childExecutionId,
            changed -> doReturn(AgentContextPacket.Purpose.APPROVAL_RESUME).when(changed).purpose());
        assertPacketRejected(fixture, packet, childExecutionId,
            changed -> doReturn(UUID.randomUUID()).when(changed).sessionId());
        assertPacketRejected(fixture, packet, childExecutionId,
            changed -> doReturn(UUID.randomUUID()).when(changed).branchId());
        assertPacketRejected(fixture, packet, childExecutionId,
            changed -> doReturn(UUID.randomUUID()).when(changed).turnId());
        assertPacketRejected(fixture, packet, childExecutionId,
            changed -> doReturn(UUID.randomUUID()).when(changed).taskId());
        assertPacketRejected(fixture, packet, childExecutionId,
            changed -> doReturn(UUID.randomUUID()).when(changed).parentRunId());
        assertPacketRejected(fixture, packet, childExecutionId,
            changed -> doReturn(UUID.randomUUID()).when(changed).parentExecutionId());
        assertPacketRejected(fixture, packet, childExecutionId,
            changed -> doReturn(UUID.randomUUID()).when(changed).delegationParentId());
        assertPacketRejected(fixture, packet, childExecutionId,
            changed -> doReturn(UUID.randomUUID()).when(changed).parentToolCallId());
        assertPacketRejected(fixture, packet, childExecutionId,
            changed -> doReturn(UUID.randomUUID()).when(changed).childExecutionId());
        assertPacketRejected(fixture, packet, childExecutionId,
            changed -> doReturn(UUID.randomUUID()).when(changed).workspaceId());
        assertPacketRejected(fixture, packet, childExecutionId,
            changed -> doReturn("other-agent").when(changed).delegatedTarget());
        assertPacketRejected(fixture, packet, childExecutionId,
            changed -> doReturn(true).when(changed).allowScopeExpansion());

        invokeStatic("validateChildCorrelation", new Class<?>[]{
            AgentRuntimeCorrelationIds.class, AgentRuntimeCorrelationIds.class, UUID.class, UUID.class
        }, fixture.correlation(), childCorrelation, stable.childRunId(), childExecutionId);
        assertChildRejected(fixture, null, stable.childRunId(), childExecutionId);
        assertChildRejected(fixture, childCorrelation, stable.childRunId(), childExecutionId,
            changed -> doReturn(UUID.randomUUID()).when(changed).sessionId());
        assertChildRejected(fixture, childCorrelation, stable.childRunId(), childExecutionId,
            changed -> doReturn(UUID.randomUUID()).when(changed).branchId());
        assertChildRejected(fixture, childCorrelation, stable.childRunId(), childExecutionId,
            changed -> doReturn(UUID.randomUUID()).when(changed).turnId());
        assertChildRejected(fixture, childCorrelation, stable.childRunId(), childExecutionId,
            changed -> doReturn(UUID.randomUUID()).when(changed).taskId());
        assertChildRejected(fixture, childCorrelation, stable.childRunId(), childExecutionId,
            changed -> doReturn(UUID.randomUUID()).when(changed).runId());
        assertChildRejected(fixture, childCorrelation, stable.childRunId(), childExecutionId,
            changed -> doReturn(UUID.randomUUID()).when(changed).workspaceId());
        assertChildRejected(fixture, childCorrelation, stable.childRunId(), childExecutionId,
            changed -> doReturn(UUID.randomUUID()).when(changed).executionId());
        assertChildRejected(fixture, childCorrelation, stable.childRunId(), childExecutionId,
            changed -> doReturn(UUID.randomUUID()).when(changed).toolCallId());

        AgentDurableContextPacketSnapshot snapshot = snapshot(packet);
        when(fixture.packetService().verifyChildContext(childContext, fixture.target())).thenReturn(packet);
        when(fixture.packetService().durableSnapshot(packet)).thenReturn(snapshot);
        DelegationCommand command = fixture.mapper().childCommand(
            DelegationKind.DIRECT_CHILD, fixture.decision(), fixture.state(),
            fixture.correlation().executionId(), childExecutionId, childContext,
            "q", "c", "s", null, null, null, NOW, 2);
        DelegationClaim exact = claim(command);
        Class<?> payloadType = nested("InvocationPayload");
        Object payload = invoke(fixture.mapper(), "read", new Class<?>[]{String.class, Class.class},
            command.commandJson(), payloadType);
        invoke(fixture.mapper(), "validatePayloadAgainstClaim",
            new Class<?>[]{payloadType, DelegationClaim.class}, payload, exact);

        assertClaimRejected(fixture.mapper(), payloadType, payload, exact,
            changed -> doReturn(DelegationKind.BACKGROUND_CHILD).when(changed).kind());
        assertClaimRejected(fixture.mapper(), payloadType, payload, exact,
            changed -> doReturn("other-agent").when(changed).target());
        assertClaimRejected(fixture.mapper(), payloadType, payload, exact, changed -> {
            DelegationTopology topology = spy(changed.topology());
            doReturn(0).when(topology).parallelIndex();
            doReturn(topology).when(changed).topology();
        });
        assertClaimRejected(fixture.mapper(), payloadType, payload, exact, changed -> {
            DelegationTopology topology = spy(changed.topology());
            doReturn(UUID.randomUUID()).when(topology).childExecutionId();
            doReturn(topology).when(changed).topology();
        });
        assertParentRejected(fixture.mapper(), payloadType, payload, exact,
            parent -> doReturn(UUID.randomUUID()).when(parent).parentExecutionId());
        assertParentRejected(fixture.mapper(), payloadType, payload, exact,
            parent -> doReturn(UUID.randomUUID()).when(parent).sessionId());
        assertParentRejected(fixture.mapper(), payloadType, payload, exact,
            parent -> doReturn(UUID.randomUUID()).when(parent).branchId());
        assertParentRejected(fixture.mapper(), payloadType, payload, exact,
            parent -> doReturn(UUID.randomUUID()).when(parent).turnId());
        assertParentRejected(fixture.mapper(), payloadType, payload, exact,
            parent -> doReturn(UUID.randomUUID()).when(parent).parentMessageId());
        assertParentRejected(fixture.mapper(), payloadType, payload, exact,
            parent -> doReturn(UUID.randomUUID()).when(parent).parentRunId());
        assertParentRejected(fixture.mapper(), payloadType, payload, exact,
            parent -> doReturn(UUID.randomUUID()).when(parent).taskId());
    }

    private static Fixture fixture(boolean withAclResolver) {
        AgentContextPacketService packetService = mock(AgentContextPacketService.class);
        WorkflowAclGrantResolver resolver = withAclResolver ? mock(WorkflowAclGrantResolver.class) : null;
        AgentDurableDelegationInvocationMapper mapper = new AgentDurableDelegationInvocationMapper(
                new ObjectMapper().findAndRegisterModules(), packetService, resolver);
        AgentRuntimeCorrelationIds correlation = AgentRuntimeCorrelationIds.forAcceptedTurn(
                        new AgentRuntimeCorrelationIds.AcceptedTurnCoordinates(
                                new AgentRuntimeCorrelationIds.SessionId(id("session")),
                                new AgentRuntimeCorrelationIds.BranchId(id("branch")),
                                new AgentRuntimeCorrelationIds.TurnId(id("turn"))),
                        new AgentRuntimeCorrelationIds.TaskId(id("task")),
                        new AgentRuntimeCorrelationIds.RunId(id("run")),
                        new AgentRuntimeCorrelationIds.ExecutionId(id("parent-execution")),
                        new AgentRuntimeCorrelationIds.WorkspaceId(id("workspace")))
                .withToolCallId(new AgentRuntimeCorrelationIds.ToolCallId(id("parent-tool")));
        BackgroundAuthorizationLease accessLease = BackgroundAuthorizationLease.local(
                new BackgroundAuthorizationSnapshot(
                        id("iam-user"),
                        "authorization-stamp",
                        IamPermissionCatalog.PLATFORM_USE,
                        AuthorizationResourceScope.instance("assistant-turn:" + correlation.sessionId()),
                        NOW));
        Map<String, Object> parentPayload = Map.of(
                AgentRuntimeCorrelationIds.CONTEXT_KEY, correlation,
                AgentTurnContextBuilder.IAM_ACCESS_LEASE_KEY, accessLease);
        UniversalRequest request = new UniversalRequest(
                "parent query", correlation.sessionId(), correlation.turnId(), "parent context", null,
                new UniversalRequest.RagOptions(null, 4, 0.73), null, null, null, null, null,
                "model-test", InteractionMode.AGENT, id("client-turn"));
        AgentRuntimeState state = new AgentRuntimeState(
                request, new AgentContext(correlation.sessionId(), "parent-trace", parentPayload),
                null, List.of(), 0);
        AgentRuntimeDecision decision = AgentRuntimeDecision.delegateTask(
                "child-agent", Map.of("safe", "value", "password", "plain-secret"), "delegate safely");
        return new Fixture(mapper, packetService, resolver, state, correlation, decision, "child-agent");
    }

    private void assertPacketRejected(
        Fixture fixture,
        AgentContextPacket packet,
        UUID childExecutionId,
        Consumer<AgentContextPacket> mutation
    ) {
        AgentContextPacket changed = spy(packet);
        mutation.accept(changed);
        assertThatThrownBy(() -> invokeStatic("validatePacket", new Class<?>[]{
            AgentContextPacket.class, AgentRuntimeCorrelationIds.class,
            UUID.class, UUID.class, String.class
        }, changed, fixture.correlation(), fixture.correlation().executionId(),
            childExecutionId, fixture.target()))
            .isInstanceOf(IllegalArgumentException.class);
    }

    private void assertHandleAuthorityMismatch(
            Fixture fixture,
            DelegationCommand command,
            DelegationCommandSnapshot existing,
            Consumer<DelegationHandle> mutation
    ) {
        DelegationHandle changed = spy(existing.handle());
        mutation.accept(changed);
        DelegationCommandSnapshot snapshot = new DelegationCommandSnapshot(
                changed, existing.commandJson(), existing.commandSchemaVersion(), existing.context());
        assertThat(fixture.mapper().authorityEquivalent(command, snapshot)).isFalse();
    }

    private void assertPersistedAuthorityMismatch(
            Fixture fixture,
            DelegationCommand command,
            DelegationCommandSnapshot existing,
            AgentContextPacket packet,
            Consumer<AgentContextPacket> mutation
    ) {
        AgentContextPacket changed = spy(packet);
        mutation.accept(changed);
        when(fixture.packetService().verifyDurableSnapshot(any())).thenReturn(packet, changed);
        assertThat(fixture.mapper().authorityEquivalent(command, existing)).isFalse();
    }

    private void assertFreshAuthorityMismatch(
            Fixture fixture,
            DelegationCommand command,
            DelegationCommandSnapshot existing,
            AgentContextPacket packet,
            Consumer<AgentContextPacket> mutation
    ) {
        AgentContextPacket changed = spy(packet);
        mutation.accept(changed);
        when(fixture.packetService().verifyDurableSnapshot(any())).thenReturn(changed, packet);
        assertThat(fixture.mapper().authorityEquivalent(command, existing)).isFalse();
    }

    private void assertChildRejected(
        Fixture fixture,
        AgentRuntimeCorrelationIds child,
        UUID childRunId,
        UUID childExecutionId,
        Consumer<AgentRuntimeCorrelationIds> mutation
    ) {
        AgentRuntimeCorrelationIds changed = spy(child);
        mutation.accept(changed);
        assertChildRejected(fixture, changed, childRunId, childExecutionId);
    }

    private void assertChildRejected(
        Fixture fixture,
        AgentRuntimeCorrelationIds child,
        UUID childRunId,
        UUID childExecutionId
    ) {
        assertThatThrownBy(() -> invokeStatic("validateChildCorrelation", new Class<?>[]{
            AgentRuntimeCorrelationIds.class, AgentRuntimeCorrelationIds.class, UUID.class, UUID.class
        }, fixture.correlation(), child, childRunId, childExecutionId))
            .isInstanceOf(IllegalArgumentException.class);
    }

    private void assertClaimRejected(
        AgentDurableDelegationInvocationMapper mapper,
        Class<?> payloadType,
        Object payload,
        DelegationClaim claim,
        Consumer<DelegationClaim> mutation
    ) {
        DelegationClaim changed = spy(claim);
        mutation.accept(changed);
        assertThatThrownBy(() -> invoke(mapper, "validatePayloadAgainstClaim",
            new Class<?>[]{payloadType, DelegationClaim.class}, payload, changed))
            .isInstanceOf(IllegalArgumentException.class);
    }

    private void assertParentRejected(
        AgentDurableDelegationInvocationMapper mapper,
        Class<?> payloadType,
        Object payload,
        DelegationClaim claim,
        Consumer<DelegationParentCoordinates> mutation
    ) {
        assertClaimRejected(mapper, payloadType, payload, claim, changed -> {
            DelegationParentCoordinates parent = spy(changed.parent());
            mutation.accept(parent);
            doReturn(parent).when(changed).parent();
        });
    }

    @SuppressWarnings("unchecked")
    private <T> T invoke(AgentDurableDelegationInvocationMapper target, String methodName,
                         Class<?>[] parameterTypes, Object... arguments) {
        return (T) invokeReflectively(target, methodName, parameterTypes, arguments);
    }

    @SuppressWarnings("unchecked")
    private <T> T invokeStatic(String methodName, Class<?>[] parameterTypes, Object... arguments) {
        return (T) invokeReflectively(null, methodName, parameterTypes, arguments);
    }

    private Object invokeReflectively(Object target, String methodName,
                                      Class<?>[] parameterTypes, Object... arguments) {
        try {
            Method method = AgentDurableDelegationInvocationMapper.class.getDeclaredMethod(methodName, parameterTypes);
            method.setAccessible(true);
            return method.invoke(target, arguments);
        } catch (InvocationTargetException error) {
            if (error.getCause() instanceof RuntimeException runtimeException) {
                throw runtimeException;
            }
            throw new AssertionError(error.getCause());
        } catch (ReflectiveOperationException error) {
            throw new AssertionError(error);
        }
    }

    private Class<?> nested(String name) {
        for (Class<?> candidate : AgentDurableDelegationInvocationMapper.class.getDeclaredClasses()) {
            if (candidate.getSimpleName().equals(name)) {
                return candidate;
            }
        }
        throw new AssertionError("Missing nested class " + name);
    }

    private static AgentContext childContext(
            Fixture fixture,
            UUID childRunId,
            UUID childExecutionId,
            boolean withApproval
    ) {
        AgentRuntimeCorrelationIds childCorrelation = AgentRuntimeCorrelationIds.forAcceptedTurn(
                new AgentRuntimeCorrelationIds.AcceptedTurnCoordinates(
                        new AgentRuntimeCorrelationIds.SessionId(fixture.correlation().sessionId()),
                        new AgentRuntimeCorrelationIds.BranchId(fixture.correlation().branchId()),
                        new AgentRuntimeCorrelationIds.TurnId(fixture.correlation().turnId())),
                new AgentRuntimeCorrelationIds.TaskId(fixture.correlation().taskId()),
                new AgentRuntimeCorrelationIds.RunId(childRunId),
                new AgentRuntimeCorrelationIds.ExecutionId(childExecutionId),
                new AgentRuntimeCorrelationIds.WorkspaceId(fixture.correlation().workspaceId()));
        AgentRuntimeIsolationEnvelope isolation = new AgentRuntimeIsolationEnvelope(
                fixture.correlation().sessionId(), "qa", "user-1", List.of("QA"),
                List.of("assistant:run"), "tenant-a", "project-a", List.of("tenant-a"),
                List.of("project-a"), InteractionMode.AGENT, CapabilityProfile.AGENT,
                "test", "mode-a", "f".repeat(64), "USER");
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put(AgentRuntimeCorrelationIds.CONTEXT_KEY, childCorrelation);
        payload.put(AgentTurnContextBuilder.ISOLATION_ENVELOPE_KEY, isolation);
        payload.put(AgentSubtaskService.DELEGATION_DEPTH_KEY, -3);
        payload.put(AgentSubtaskService.MAX_DELEGATION_DEPTH_KEY, "5");
        payload.put(AgentSubtaskService.DELEGATED_APPROVAL_SATISFIED_KEY, withApproval ? "true" : false);
        if (withApproval) {
            payload.put(AgentSubtaskService.DELEGATED_APPROVAL_ID_KEY, " approval-1 ");
        }
        payload.put("inputRefs", List.of("artifact:1"));
        payload.put("subagentBudget", Map.of("steps", 3, "password", "plain-secret"));
        return new AgentContext(fixture.correlation().sessionId(), "child-trace", payload);
    }

    private static AgentContextPacket packet(
            Fixture fixture,
            UUID childExecutionId,
            AgentContextPacket.RemainingBudget budget
    ) {
        return new AgentContextPacket(
                AgentContextPacket.CURRENT_SCHEMA_VERSION,
                id("packet-" + childExecutionId),
                AgentContextPacket.Purpose.DELEGATION,
                "key-1",
                NOW.minusSeconds(1),
                NOW.plusSeconds(120),
                fixture.correlation().sessionId(),
                fixture.correlation().branchId(),
                fixture.correlation().turnId(),
                fixture.correlation().taskId(),
                fixture.correlation().runId(),
                fixture.correlation().executionId(),
                fixture.correlation().executionId(),
                fixture.correlation().toolCallId(),
                childExecutionId,
                fixture.correlation().workspaceId(),
                fixture.target(),
                "delegated deliverable",
                "model-test",
                "a".repeat(64),
                "",
                List.of(),
                List.of(),
                new AgentContextPacket.AclScope(
                        "qa", "user-1", "AUTHENTICATED", List.of("QA"),
                        List.of("assistant:run"), List.of("assistant:run"),
                        List.of(), List.of(), List.of("workspace:read"),
                        List.of("workspace:write"), List.of("project-a"), List.of("tenant-a")),
                List.of(fixture.target()),
                List.of("source-read"),
                budget,
                false,
                "signed");
    }

    private static AgentDurableContextPacketSnapshot snapshot(AgentContextPacket packet) {
        return new AgentDurableContextPacketSnapshot(
                "{\"schemaVersion\":\"1.0\"}", "b".repeat(64), packet.keyId(),
                packet.schemaVersion(), packet.expiresAt());
    }

    private static DelegationClaim claim(DelegationCommand command) {
        UUID handleId = id("handle-" + command.delegationKey());
        QueueLease lease = new QueueLease(
                handleId, "worker-1", new QueueLease.Fence(id("claim-token"), 1),
                NOW, NOW, NOW.plusSeconds(30));
        return new DelegationClaim(
                handleId, command.delegationKey(), command.kind(), command.parent(), command.topology(),
                command.target(), command.commandJson(), command.commandSchemaVersion(),
                command.commandFingerprint(), command.context(), lease, null, 1, command.maxAttempts());
    }

    private static DelegationCommandSnapshot snapshot(DelegationCommand command) {
        DelegationHandle handle = new DelegationHandle(
                id("snapshot-handle"), command.delegationKey(), command.requestFingerprint(), command.kind(),
                command.parent(), command.topology(), command.target(), command.commandFingerprint(),
                DelegationStatus.READY, command.availableAt(), 0, command.maxAttempts(),
                NOW, NOW, null, 0);
        return new DelegationCommandSnapshot(
                handle, command.commandJson(), command.commandSchemaVersion(), command.context());
    }

    private static DelegationCommandSnapshot bareSnapshot(
            Fixture fixture,
            UUID childExecutionId,
            AgentDurableContextPacketSnapshot context
    ) {
        DelegationParentCoordinates parent = new DelegationParentCoordinates(
                fixture.correlation().executionId(), fixture.correlation().sessionId(),
                fixture.correlation().branchId(), fixture.correlation().turnId(),
                fixture.correlation().turnId(), fixture.correlation().runId(), fixture.correlation().taskId());
        DelegationHandle handle = new DelegationHandle(
                id("bare-handle"), "bare-key", "c".repeat(64), DelegationKind.DIRECT_CHILD,
                parent, DelegationTopology.child(childExecutionId, null), fixture.target(),
                "d".repeat(64), DelegationStatus.READY, NOW, 0, 1, NOW, NOW, null, 0);
        return new DelegationCommandSnapshot(
                handle, "{\"kind\":\"DIRECT_CHILD\"}", 1,
                new DelegationContextEnvelope(context.canonicalJson(), context.digest(), context.keyId(),
                        context.expiresAt(), context.schemaVersion()));
    }

    private static UUID id(String value) {
        return UUID.nameUUIDFromBytes(value.getBytes(StandardCharsets.UTF_8));
    }

    private record Fixture(
            AgentDurableDelegationInvocationMapper mapper,
            AgentContextPacketService packetService,
            WorkflowAclGrantResolver aclResolver,
            AgentRuntimeState state,
            AgentRuntimeCorrelationIds correlation,
            AgentRuntimeDecision decision,
            String target
    ) {
    }
}
