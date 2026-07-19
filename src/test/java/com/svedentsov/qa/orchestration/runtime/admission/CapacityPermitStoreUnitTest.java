package com.svedentsov.qa.orchestration.runtime.admission;

import io.r2dbc.spi.Row;
import io.r2dbc.spi.RowMetadata;
import org.junit.jupiter.api.Test;
import org.mockito.invocation.InvocationOnMock;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.r2dbc.core.FetchSpec;
import org.springframework.r2dbc.core.RowsFetchSpec;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.BiFunction;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class CapacityPermitStoreUnitTest {

    @Test
    void grantsCapacityAndAllocatesBothGlobalAndTenantBucketsInAStableOrder() {
        Fixture fixture = new Fixture();

        StepVerifier.create(fixture.store.acquire(fixture.command(RuntimeWorkClass.INTERACTIVE)))
                .assertNext(result -> {
                    assertThat(result).isInstanceOf(CapacityPermitStore.AcquireResult.Granted.class);
                    CapacityPermit permit = ((CapacityPermitStore.AcquireResult.Granted) result).permit();
                    assertThat(permit.fence().workId()).isEqualTo(fixture.workId);
                    assertThat(permit.status()).isEqualTo(RuntimeLeaseStatus.ACTIVE);
                })
                .verifyComplete();

        assertThat(fixture.bucketLocks).containsExactly("GLOBAL:deployment", "TENANT:tenant-a");
        assertThat(fixture.allocationWrites).isEqualTo(2);
    }

    @Test
    void rejectsPolicyMismatchFullBucketsAndActiveOrIncompatibleWorkWithoutReservingAgain() {
        Fixture policyMismatch = new Fixture();
        policyMismatch.globalPersistedLimit = 9;
        StepVerifier.create(policyMismatch.store.acquire(policyMismatch.command(RuntimeWorkClass.INTERACTIVE)))
                .assertNext(result -> rejected(result, RuntimeAdmissionRejectionReason.CAPACITY_POLICY_MISMATCH))
                .verifyComplete();

        Fixture globalFull = new Fixture();
        globalFull.globalActiveCount = 3L;
        StepVerifier.create(globalFull.store.acquire(globalFull.command(RuntimeWorkClass.INTERACTIVE)))
                .assertNext(result -> rejected(result, RuntimeAdmissionRejectionReason.GLOBAL_CAPACITY_EXCEEDED))
                .verifyComplete();

        Fixture tenantFull = new Fixture();
        tenantFull.tenantActiveCount = 2L;
        StepVerifier.create(tenantFull.store.acquire(tenantFull.command(RuntimeWorkClass.INTERACTIVE)))
                .assertNext(result -> rejected(result, RuntimeAdmissionRejectionReason.TENANT_CAPACITY_EXCEEDED))
                .verifyComplete();

        Fixture existingActive = new Fixture();
        existingActive.existing = new Existing(RuntimeWorkClass.INTERACTIVE, RuntimeLeaseStatus.ACTIVE,
                existingActive.now.plusSeconds(30));
        StepVerifier.create(existingActive.store.acquire(existingActive.command(RuntimeWorkClass.INTERACTIVE)))
                .assertNext(result -> rejected(result, RuntimeAdmissionRejectionReason.WORK_ALREADY_ACTIVE))
                .verifyComplete();

        Fixture incompatibleExisting = new Fixture();
        incompatibleExisting.existing = new Existing(RuntimeWorkClass.BACKGROUND, RuntimeLeaseStatus.RELEASED,
                incompatibleExisting.now.minusSeconds(1));
        StepVerifier.create(incompatibleExisting.store.acquire(incompatibleExisting.command(RuntimeWorkClass.INTERACTIVE)))
                .assertNext(result -> rejected(result, RuntimeAdmissionRejectionReason.CAPACITY_POLICY_MISMATCH))
                .verifyComplete();
    }

    @Test
    void renewsCancelsReleasesAndReconcilesOnlyWithTheCurrentFence() {
        Fixture fixture = new Fixture();
        RuntimeLeaseFence fence = fixture.fence();

        StepVerifier.create(fixture.store.renew(fence, fixture.now, fixture.now.plusSeconds(120)))
                .assertNext(permit -> assertThat(permit.expiresAt()).isAfter(fixture.now))
                .verifyComplete();

        fixture.returnedStatus = RuntimeLeaseStatus.CANCEL_REQUESTED;
        StepVerifier.create(fixture.store.requestCancel(fence, fixture.now, " user asked to stop "))
                .assertNext(permit -> assertThat(permit.status()).isEqualTo(RuntimeLeaseStatus.CANCEL_REQUESTED))
                .verifyComplete();
        assertThat(fixture.lastBinding("reason")).isEqualTo("user asked to stop");

        StepVerifier.create(fixture.store.release(fence, fixture.now))
                .expectNext(true)
                .verifyComplete();
        StepVerifier.create(fixture.store.expireIfElapsed(fence, fixture.now))
                .expectNext(true)
                .verifyComplete();
        fixture.releaseRows = 0L;
        StepVerifier.create(fixture.store.release(fence, fixture.now))
                .expectNext(false)
                .verifyComplete();

        StepVerifier.create(fixture.store.reconcileExpired(fixture.now, 5))
                .expectNext(2L)
                .verifyComplete();
        StepVerifier.create(fixture.store.findActive(fixture.workId))
                .assertNext(permit -> assertThat(permit.fence()).isEqualTo(fence))
                .verifyComplete();
    }

    @Test
    void failsClosedForCancellationConflictsAndInvalidLeaseOrBypassRequests() {
        Fixture conflict = new Fixture();
        conflict.cancelReturnsEmpty = true;
        conflict.conflictPresent = true;
        StepVerifier.create(conflict.store.requestCancel(conflict.fence(), conflict.now, "different reason"))
                .expectError(RuntimeAdmissionCancellationConflictException.class)
                .verify();

        Fixture missingReservation = new Fixture();
        missingReservation.reservePresent = false;
        StepVerifier.create(missingReservation.store.acquire(missingReservation.command(RuntimeWorkClass.INTERACTIVE)))
                .assertNext(result -> rejected(result, RuntimeAdmissionRejectionReason.WORK_ALREADY_ACTIVE))
                .verifyComplete();

        Fixture fixture = new Fixture();
        assertThatThrownBy(() -> fixture.store.renew(fixture.fence(), fixture.now, fixture.now))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("expiresAt");
        assertThatThrownBy(() -> fixture.store.reconcileExpired(fixture.now, 0))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("limit");
        assertThatThrownBy(() -> fixture.store.acquire(fixture.command(RuntimeWorkClass.STATUS)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Bypass");
    }

    private static void rejected(CapacityPermitStore.AcquireResult result, RuntimeAdmissionRejectionReason reason) {
        assertThat(result).isInstanceOf(CapacityPermitStore.AcquireResult.Rejected.class);
        assertThat(((CapacityPermitStore.AcquireResult.Rejected) result).reason()).isEqualTo(reason);
    }

    private static final class Fixture {

        private final Instant now = Instant.parse("2026-07-12T10:00:00Z");
        private final UUID workId = UUID.fromString("00000000-0000-0000-0000-000000000901");
        private final UUID claimToken = UUID.fromString("00000000-0000-0000-0000-000000000902");
        private final DatabaseClient databaseClient = mock(DatabaseClient.class);
        private final List<QueryState> queries = new ArrayList<>();
        private final List<String> bucketLocks = new ArrayList<>();
        private int globalPersistedLimit = 3;
        private int tenantPersistedLimit = 2;
        private long globalActiveCount;
        private long tenantActiveCount;
        private Existing existing;
        private boolean reservePresent = true;
        private RuntimeLeaseStatus returnedStatus = RuntimeLeaseStatus.ACTIVE;
        private boolean cancelReturnsEmpty;
        private boolean conflictPresent;
        private long releaseRows = 1L;
        private int allocationWrites;
        private final PostgresCapacityPermitStore store;

        private Fixture() {
            when(databaseClient.sql(anyString())).thenAnswer(this::query);
            store = new PostgresCapacityPermitStore(databaseClient);
        }

        private CapacityPermitStore.AcquireCommand command(RuntimeWorkClass workClass) {
            return new CapacityPermitStore.AcquireCommand(
                    workId,
                    workClass,
                    "owner-a",
                    claimToken,
                    new RuntimeCapacityScope(RuntimeCapacityScope.Type.TENANT, "tenant-a"),
                    3,
                    2,
                    now,
                    now.plusSeconds(60)
            );
        }

        private RuntimeLeaseFence fence() {
            return new RuntimeLeaseFence(workId, "owner-a", claimToken, 1L);
        }

        private Object lastBinding(String name) {
            for (int index = queries.size() - 1; index >= 0; index--) {
                if (queries.get(index).bindings.containsKey(name)) {
                    return queries.get(index).bindings.get(name);
                }
            }
            return null;
        }

        @SuppressWarnings({"unchecked", "rawtypes"})
        private Object query(InvocationOnMock invocation) {
            QueryState state = new QueryState(invocation.getArgument(0, String.class));
            queries.add(state);
            DatabaseClient.GenericExecuteSpec spec = mock(DatabaseClient.GenericExecuteSpec.class);
            when(spec.bind(anyString(), any())).thenAnswer(bind -> {
                state.bindings.put(bind.getArgument(0), bind.getArgument(1));
                return spec;
            });
            when(spec.bindNull(anyString(), any())).thenAnswer(bind -> {
                state.bindings.put(bind.getArgument(0), null);
                return spec;
            });
            when(spec.map(any(BiFunction.class))).thenAnswer(mapping -> map(state, mapping));
            FetchSpec<?> fetch = mock(FetchSpec.class);
            when(spec.fetch()).thenReturn((FetchSpec) fetch);
            when(fetch.rowsUpdated()).thenAnswer(ignored -> rowsUpdated(state));
            return spec;
        }

        @SuppressWarnings({"unchecked", "rawtypes"})
        private Object map(QueryState state, InvocationOnMock invocation) {
            BiFunction<Row, RowMetadata, Object> mapper = invocation.getArgument(0);
            if (state.sql.contains("SELECT scope_type, scope_key, work_class")) {
                String scopeType = (String) state.bindings.get("scopeType");
                String scopeKey = (String) state.bindings.get("scopeKey");
                bucketLocks.add(scopeType + ":" + scopeKey);
                int limit = "GLOBAL".equals(scopeType) ? globalPersistedLimit : tenantPersistedLimit;
                return rows(List.of(mapper.apply(row(Map.of(
                        "scope_type", scopeType,
                        "scope_key", scopeKey,
                        "work_class", state.bindings.get("workClass"),
                        "capacity_limit", limit
                )), mock(RowMetadata.class))));
            }
            if (state.sql.contains("SELECT work_class, lease_status, expires_at")) {
                if (existing == null) {
                    return rows(List.of());
                }
                return rows(List.of(mapper.apply(row(Map.of(
                        "work_class", existing.workClass.name(),
                        "lease_status", existing.status.name(),
                        "expires_at", offset(existing.expiresAt)
                )), mock(RowMetadata.class))));
            }
            if (state.sql.contains("SELECT count(*) AS active_count")) {
                String scopeType = (String) state.bindings.get("scopeType");
                long count = "GLOBAL".equals(scopeType) ? globalActiveCount : tenantActiveCount;
                return rows(List.of(mapper.apply(row(Map.of("active_count", count)), mock(RowMetadata.class))));
            }
            if (state.sql.contains("INSERT INTO runtime_capacity_admissions")) {
                if (!reservePresent) {
                    return rows(List.of());
                }
                return rows(List.of(mapper.apply(row(permitValues(state)), mock(RowMetadata.class))));
            }
            if (state.sql.contains("cancellation_conflict")) {
                return conflictPresent
                        ? rows(List.of(mapper.apply(row(Map.of("cancellation_conflict", 1)), mock(RowMetadata.class))))
                        : rows(List.of());
            }
            if (state.sql.contains("UPDATE runtime_capacity_admissions")
                    && state.sql.contains("RETURNING")) {
                if (cancelReturnsEmpty && state.sql.contains("CANCEL_REQUESTED")) {
                    return rows(List.of());
                }
                return rows(List.of(mapper.apply(row(permitValues(state)), mock(RowMetadata.class))));
            }
            if (state.sql.contains("SELECT work_id, work_class, owner_id")) {
                return rows(List.of(mapper.apply(row(permitValues(state)), mock(RowMetadata.class))));
            }
            throw new AssertionError("Unexpected mapped SQL: " + state.sql);
        }

        private Mono<Long> rowsUpdated(QueryState state) {
            if (state.sql.contains("INSERT INTO runtime_capacity_allocations")) {
                allocationWrites++;
                return Mono.just(1L);
            }
            if (state.sql.contains("WITH candidates AS")) {
                return Mono.just(2L);
            }
            if (state.sql.contains("UPDATE runtime_capacity_admissions") && !state.sql.contains("RETURNING")) {
                return Mono.just(releaseRows);
            }
            return Mono.just(1L);
        }

        private Map<String, Object> permitValues(QueryState state) {
            Map<String, Object> values = new HashMap<>();
            values.put("work_id", state.bindings.getOrDefault("workId", workId));
            values.put("work_class", state.bindings.getOrDefault("workClass", RuntimeWorkClass.INTERACTIVE.name()));
            values.put("owner_id", state.bindings.getOrDefault("ownerId", "owner-a"));
            values.put("claim_token", state.bindings.getOrDefault("claimToken", claimToken));
            values.put("claim_generation", state.bindings.getOrDefault("claimGeneration", 1L));
            values.put("lease_status", returnedStatus.name());
            values.put("claimed_at", offset(now));
            values.put("heartbeat_at", offset(now));
            Object expiry = state.bindings.get("expiresAt");
            values.put("expires_at", expiry instanceof OffsetDateTime value ? value : offset(now.plusSeconds(60)));
            values.put("cancel_requested_at", null);
            return values;
        }

        @SuppressWarnings({"unchecked", "rawtypes"})
        private RowsFetchSpec<Object> rows(List<Object> values) {
            RowsFetchSpec<Object> result = mock(RowsFetchSpec.class);
            when(result.one()).thenReturn(values.isEmpty() ? Mono.empty() : Mono.just(values.getFirst()));
            when(result.all()).thenReturn(Flux.fromIterable(values));
            return result;
        }

        private Row row(Map<String, Object> values) {
            Row row = mock(Row.class);
            when(row.get(anyString(), any())).thenAnswer(read -> values.get(read.getArgument(0)));
            return row;
        }

        private static OffsetDateTime offset(Instant instant) {
            return instant.atOffset(ZoneOffset.UTC);
        }
    }

    private record QueryState(String sql, Map<String, Object> bindings) {
        private QueryState(String sql) {
            this(sql, new LinkedHashMap<>());
        }
    }

    private record Existing(RuntimeWorkClass workClass, RuntimeLeaseStatus status, Instant expiresAt) {
    }
}
