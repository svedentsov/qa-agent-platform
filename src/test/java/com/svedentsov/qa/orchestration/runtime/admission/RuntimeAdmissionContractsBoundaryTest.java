package com.svedentsov.qa.orchestration.runtime.admission;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class RuntimeAdmissionContractsBoundaryTest {

    @Test
    void acquireCommandEnforcesScopeLimitsOwnerAndExpiry() {
        Instant now = Instant.now();
        RuntimeCapacityScope scope = new RuntimeCapacityScope(RuntimeCapacityScope.Type.TENANT, "tenant");
        assertThat(command(RuntimeWorkClass.SYSTEM, null, 1, 1, now, now.plusSeconds(1)).scope()).isNull();
        assertThat(command(RuntimeWorkClass.INTERACTIVE, scope, 1, 1, now, now.plusSeconds(1)).scope())
                .isEqualTo(scope);

        assertInvalidCommand(RuntimeWorkClass.SYSTEM, scope, 1, 1, now, now.plusSeconds(1));
        assertInvalidCommand(RuntimeWorkClass.INTERACTIVE, null, 1, 1, now, now.plusSeconds(1));
        assertInvalidCommand(RuntimeWorkClass.INTERACTIVE, scope, 0, 1, now, now.plusSeconds(1));
        assertInvalidCommand(RuntimeWorkClass.INTERACTIVE, scope, 1, 0, now, now.plusSeconds(1));
        assertInvalidCommand(RuntimeWorkClass.INTERACTIVE, scope, 1, 1, now, now);
        assertThatThrownBy(() -> new CapacityPermitStore.AcquireCommand(
                UUID.randomUUID(), RuntimeWorkClass.INTERACTIVE, " ", UUID.randomUUID(),
                scope, 1, 1, now, now.plusSeconds(1)))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new CapacityPermitStore.AcquireCommand(
                UUID.randomUUID(), RuntimeWorkClass.INTERACTIVE, "x".repeat(256), UUID.randomUUID(),
                scope, 1, 1, now, now.plusSeconds(1)))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void admissionLeaseRequiresExactCapacityAndOptionalSessionFence() {
        UUID workId = UUID.randomUUID();
        CapacityPermit capacity = capacity(workId, "owner", RuntimeWorkClass.INTERACTIVE);
        RuntimeAdmissionLease withoutSession = new RuntimeAdmissionLease(
                workId, RuntimeWorkClass.INTERACTIVE, null, capacity);
        assertThat(withoutSession.sessionLease()).isEmpty();

        assertThatThrownBy(() -> new RuntimeAdmissionLease(
                UUID.randomUUID(), RuntimeWorkClass.INTERACTIVE, Optional.empty(), capacity))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("another work");
        assertThatThrownBy(() -> new RuntimeAdmissionLease(
                workId, RuntimeWorkClass.BACKGROUND, Optional.empty(), capacity))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("work class mismatch");

        SessionTurnLease validSession = session(workId, "owner");
        assertThat(new RuntimeAdmissionLease(
                workId, RuntimeWorkClass.INTERACTIVE, Optional.of(validSession), capacity)
                .sessionLease()).contains(validSession);
        CapacityPermit backgroundCapacity = capacity(workId, "owner", RuntimeWorkClass.BACKGROUND);
        assertThatThrownBy(() -> new RuntimeAdmissionLease(
                workId, RuntimeWorkClass.BACKGROUND, Optional.of(validSession), backgroundCapacity))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("non-interactive");
        assertThatThrownBy(() -> new RuntimeAdmissionLease(
                workId, RuntimeWorkClass.INTERACTIVE,
                Optional.of(session(UUID.randomUUID(), "owner")), capacity))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("does not match");
        assertThatThrownBy(() -> new RuntimeAdmissionLease(
                workId, RuntimeWorkClass.INTERACTIVE,
                Optional.of(session(workId, "other-owner")), capacity))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("owners do not match");

        SessionTurnLease wrongClass = mock(SessionTurnLease.class);
        when(wrongClass.fence()).thenReturn(new RuntimeLeaseFence(workId, "owner", UUID.randomUUID(), 1));
        when(wrongClass.workClass()).thenReturn(RuntimeWorkClass.BACKGROUND);
        assertThatThrownBy(() -> new RuntimeAdmissionLease(
                workId, RuntimeWorkClass.INTERACTIVE, Optional.of(wrongClass), capacity))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("does not match");
    }

    @Test
    void acquireResultVariantsRequireTheirValues() {
        CapacityPermit permit = capacity(UUID.randomUUID(), "owner", RuntimeWorkClass.SYSTEM);
        assertThat(new CapacityPermitStore.AcquireResult.Granted(permit).permit()).isEqualTo(permit);
        assertThat(new CapacityPermitStore.AcquireResult.Rejected(
                RuntimeAdmissionRejectionReason.GLOBAL_CAPACITY_EXCEEDED).reason())
                .isEqualTo(RuntimeAdmissionRejectionReason.GLOBAL_CAPACITY_EXCEEDED);
        assertThatThrownBy(() -> new CapacityPermitStore.AcquireResult.Granted(null))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> new CapacityPermitStore.AcquireResult.Rejected(null))
                .isInstanceOf(NullPointerException.class);
    }

    private void assertInvalidCommand(
            RuntimeWorkClass workClass,
            RuntimeCapacityScope scope,
            int global,
            int scoped,
            Instant now,
            Instant expires
    ) {
        assertThatThrownBy(() -> command(workClass, scope, global, scoped, now, expires))
                .isInstanceOf(IllegalArgumentException.class);
    }

    private CapacityPermitStore.AcquireCommand command(
            RuntimeWorkClass workClass,
            RuntimeCapacityScope scope,
            int global,
            int scoped,
            Instant now,
            Instant expires
    ) {
        return new CapacityPermitStore.AcquireCommand(
                UUID.randomUUID(), workClass, " owner ", UUID.randomUUID(),
                scope, global, scoped, now, expires);
    }

    private CapacityPermit capacity(UUID workId, String owner, RuntimeWorkClass workClass) {
        Instant now = Instant.now();
        return new CapacityPermit(
                workClass, new RuntimeLeaseFence(workId, owner, UUID.randomUUID(), 1),
                RuntimeLeaseStatus.ACTIVE, now, now, now.plusSeconds(60), null);
    }

    private SessionTurnLease session(UUID workId, String owner) {
        Instant now = Instant.now();
        return new SessionTurnLease(
                UUID.randomUUID(), RuntimeWorkClass.INTERACTIVE,
                new RuntimeLeaseFence(workId, owner, UUID.randomUUID(), 1),
                RuntimeLeaseStatus.ACTIVE, now, now, now.plusSeconds(60), null);
    }
}
