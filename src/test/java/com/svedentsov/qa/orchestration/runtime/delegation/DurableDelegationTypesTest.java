package com.svedentsov.qa.orchestration.runtime.delegation;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.Arrays;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class DurableDelegationTypesTest {

    private static final Instant NOW = Instant.parse("2026-07-11T12:00:00Z");

    @Test
    void parallelGroupAndChildHaveDistinctDurableTopology() {
        DelegationCommand group = command(
                DelegationKind.PARALLEL_GROUP,
                DelegationTopology.parallelGroup(3));
        UUID parentHandleId = UUID.randomUUID();
        DelegationCommand child = command(
                DelegationKind.PARALLEL_CHILD,
                DelegationTopology.parallel(UUID.randomUUID(), parentHandleId, UUID.randomUUID(), 2));

        assertThat(group.topology().childExecutionId()).isNull();
        assertThat(group.topology().parallelIndex()).isNull();
        assertThat(group.topology().expectedChildCount()).isEqualTo(3);
        assertThat(group.context()).isNull();
        assertThat(child.topology().childExecutionId()).isNotNull();
        assertThat(child.topology().parallelIndex()).isEqualTo(2);
    }

    @Test
    void rejectsIncompleteParallelAndNonObjectPayloads() {
        assertThatThrownBy(() -> command(
                DelegationKind.PARALLEL_GROUP,
                new DelegationTopology(null, UUID.randomUUID(), null, null, 2)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("root-only");

        assertThatThrownBy(() -> command(
                DelegationKind.PARALLEL_CHILD,
                DelegationTopology.child(UUID.randomUUID(), null)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("PARALLEL_CHILD");

        assertThatThrownBy(() -> new DelegationResultDraft(
                DelegationOutcome.SUCCEEDED,
                UUID.randomUUID(),
                "[]",
                1,
                "b".repeat(64)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("JSON object");
    }

    @Test
    void terminalStatusIsExplicit() {
        assertThat(DelegationStatus.READY.terminal()).isFalse();
        assertThat(DelegationStatus.RUNNING.terminal()).isFalse();
        assertThat(DelegationStatus.REENTRY_PENDING.terminal()).isFalse();
        assertThat(DelegationStatus.SUCCEEDED.terminal()).isTrue();
        assertThat(DelegationStatus.CANCELLED.terminal()).isTrue();
        assertThat(DelegationStatus.OPERATOR_ACTION.terminal()).isTrue();
    }

    @Test
    void exactProjectionIsTheOnlySuccessfulReentryAcknowledgementPort() {
        assertThat(Arrays.stream(DurableDelegationStore.class.getMethods())
                .map(java.lang.reflect.Method::getName))
                .contains("deliverReentryExactlyOnce")
                .doesNotContain("acknowledgeReentry");
    }

    private DelegationCommand command(DelegationKind kind, DelegationTopology topology) {
        UUID turnId = UUID.randomUUID();
        return new DelegationCommand(
                "delegation:test:" + UUID.randomUUID(),
                "a".repeat(64),
                kind,
                new DelegationParentCoordinates(
                        UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(),
                        turnId, turnId, UUID.randomUUID(), UUID.randomUUID()),
                topology,
                kind == DelegationKind.PARALLEL_GROUP ? null : "qa-specialist",
                "{\"schemaVersion\":1}",
                1,
                "b".repeat(64),
                kind == DelegationKind.PARALLEL_GROUP ? null : new DelegationContextEnvelope(
                        "{\"schemaVersion\":\"1.0\",\"keyId\":\"test-key\","
                                + "\"expiresAt\":\"2026-07-12T12:00:00Z\","
                                + "\"integritySignature\":\"signature\",\"allowScopeExpansion\":false}",
                        "c".repeat(64),
                        "test-key",
                        NOW.plusSeconds(86_400),
                        "1.0"),
                NOW,
                4);
    }
}
