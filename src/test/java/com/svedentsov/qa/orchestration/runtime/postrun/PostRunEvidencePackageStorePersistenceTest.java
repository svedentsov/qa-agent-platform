package com.svedentsov.qa.orchestration.runtime.postrun;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.orchestration.determinism.OrchestrationIdSource;
import com.svedentsov.qa.orchestration.determinism.OrchestrationTimeSource;
import com.svedentsov.qa.orchestration.improvement.contract.CompletedRunEvidence;
import com.svedentsov.qa.orchestration.improvement.contract.ImprovementArtifactEvidence;
import com.svedentsov.qa.orchestration.improvement.contract.ImprovementArtifactVerificationPort;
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

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BiFunction;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class PostRunEvidencePackageStorePersistenceTest {

    @Test
    void freezesVerifiedEvidenceOnceThenRestoresTheSameImmutablePackageForARepeat() {
        Fixture fixture = new Fixture();

        StepVerifier.create(fixture.store.freeze(
                        fixture.claim(), fixture.review(), fixture.trajectory(), fixture.evidence(), fixture.request()))
                .assertNext(frozen -> {
                    assertThat(frozen.reviewId()).isEqualTo(fixture.reviewId);
                    assertThat(frozen.trajectoryId()).isEqualTo(fixture.trajectoryId);
                    assertThat(frozen.items()).hasSize(3);
                    assertThat(frozen.allowsProductionLearning()).isTrue();
                    assertThat(frozen.evidence().runtimeModeFingerprint()).isEqualTo("mode-fingerprint");
                })
                .verifyComplete();

        assertThat(fixture.packageWrites).isEqualTo(1);
        assertThat(fixture.itemWrites).isEqualTo(3);
        assertThat(fixture.persistedItems).hasSize(3);
        UUID packageId = fixture.persistedHeader.id();

        StepVerifier.create(fixture.store.findByPackageId(packageId))
                .assertNext(frozen -> assertThat(frozen.itemIds()).hasSize(3))
                .verifyComplete();

        StepVerifier.create(fixture.store.freeze(
                        fixture.claim(), fixture.review(), fixture.trajectory(), fixture.evidence(), fixture.request()))
                .assertNext(frozen -> assertThat(frozen.packageId()).isEqualTo(packageId))
                .verifyComplete();
        assertThat(fixture.packageWrites).isEqualTo(1);
        assertThat(fixture.itemWrites).isEqualTo(3);
    }

    @Test
    void failsClosedWhenTheReviewLeaseCannotBeBoundOrAnItemCannotBeSaved() {
        Fixture leaseLost = new Fixture();
        leaseLost.bindSucceeds = false;

        StepVerifier.create(leaseLost.store.freeze(
                        leaseLost.claim(), leaseLost.review(), leaseLost.trajectory(), leaseLost.evidence(), leaseLost.request()))
                .expectErrorSatisfies(error -> assertThat(error)
                        .isInstanceOf(PostRunReviewLeaseLostException.class)
                        .hasMessageContaining("binding lost"))
                .verify();
        assertThat(leaseLost.itemWrites).isEqualTo(3);

        Fixture failedItem = new Fixture();
        failedItem.itemRowsUpdated = 0L;
        StepVerifier.create(failedItem.store.freeze(
                        failedItem.claim(), failedItem.review(), failedItem.trajectory(), failedItem.evidence(), failedItem.request()))
                .expectError(IllegalStateException.class)
                .verify();
        assertThat(failedItem.itemWrites).isEqualTo(1);
    }

    @Test
    void rejectsMismatchedEvidenceBeforeTouchingStorageAndHandlesMissingLookupIds() {
        Fixture fixture = new Fixture();
        PostRunEvidencePackage foreignEvidence = new PostRunEvidencePackage(
                UUID.randomUUID(), fixture.sourceTaskId, "agent_runtime", "COMPLETED", false,
                "agent_runtime_completed", 1, "AGENT", "TMS_WORKER", "mode-fingerprint",
                List.of("agent_runtime_started"), List.of(), List.of(), Map.of(), PostRunEvidenceProvenance.REAL
        );

        StepVerifier.create(fixture.store.freeze(
                        fixture.claim(), fixture.review(), fixture.trajectory(), foreignEvidence, fixture.request()))
                .expectErrorSatisfies(error -> assertThat(error)
                        .isInstanceOf(IllegalArgumentException.class)
                        .hasMessageContaining("same trajectory"))
                .verify();
        verifyNoInteractions(fixture.databaseClient);

        Fixture missing = new Fixture();
        StepVerifier.create(missing.store.findByReviewId(null)).verifyComplete();
        StepVerifier.create(missing.store.findByPackageId(null)).verifyComplete();
        verifyNoInteractions(missing.databaseClient);
    }

    @Test
    void retainsIncompleteEvidenceForAuditButNeverMarksItEligibleForAutomaticLearning() {
        Fixture unresolvedArtifact = new Fixture();
        PostRunEvidencePackage artifactEvidence = new PostRunEvidencePackage(
                unresolvedArtifact.trajectoryId, unresolvedArtifact.sourceTaskId, "agent_runtime", "COMPLETED", false,
                "agent_runtime_completed", 1, "AGENT", "TMS_WORKER", "mode-fingerprint",
                List.of("agent_runtime_started"), List.of("artifact:unavailable"), List.of(), Map.of(),
                PostRunEvidenceProvenance.REAL
        );

        StepVerifier.create(unresolvedArtifact.store.freeze(
                        unresolvedArtifact.claim(), unresolvedArtifact.review(), unresolvedArtifact.trajectory(),
                        artifactEvidence, unresolvedArtifact.request()))
                .assertNext(frozen -> {
                    assertThat(frozen.items()).hasSize(4);
                    assertThat(frozen.integrityStatus()).isEqualTo("INVALID");
                    assertThat(frozen.completenessStatus()).isEqualTo("INCOMPLETE");
                    assertThat(frozen.allowsProductionLearning()).isFalse();
                    assertThat(frozen.items().get(3).integrityStatus()).isEqualTo("UNRESOLVED");
                })
                .verifyComplete();

        Fixture missingTrace = new Fixture();
        PostRunEvidencePackage noTrace = new PostRunEvidencePackage(
                missingTrace.trajectoryId, missingTrace.sourceTaskId, "agent_runtime", "COMPLETED", false,
                "agent_runtime_completed", 1, "AGENT", "TMS_WORKER", "mode-fingerprint",
                List.of(), List.of(), List.of(), Map.of(), PostRunEvidenceProvenance.REAL
        );
        StepVerifier.create(missingTrace.store.freeze(
                        missingTrace.claim(), missingTrace.review(), missingTrace.trajectory(), noTrace,
                        missingTrace.request()))
                .assertNext(frozen -> {
                    assertThat(frozen.integrityStatus()).isEqualTo("INVALID");
                    assertThat(frozen.completenessStatus()).isEqualTo("INCOMPLETE");
                    assertThat(frozen.items().get(1).integrityStatus()).isEqualTo("INCOMPLETE");
                })
                .verifyComplete();
    }

    @Test
    void failsClosedWhenScopeEvidenceIsNotBoundToTheAuthoritativeRuntimeStart() {
        Fixture fixture = new Fixture();
        PostRunReviewRequest mismatchedRequest = new PostRunReviewRequest(
                fixture.trajectoryId, fixture.sourceTaskId, "tenant-other", "project-a", "workspace-a",
                fixture.sessionId.toString(), "TMS_WORKER", "mode-fingerprint", "runtime", false
        );

        StepVerifier.create(fixture.store.freeze(
                        fixture.claim(), fixture.review(), fixture.trajectory(), fixture.evidence(), mismatchedRequest))
                .expectErrorSatisfies(error -> assertThat(error)
                        .isInstanceOfSatisfying(PostRunEvidencePackageVerificationException.class,
                                verification -> assertThat(verification.reasonCode())
                                        .isEqualTo("scope_binding_not_verified")))
                .verify();
    }

    @Test
    void validatesEveryRequiredFreezeBindingBeforeStorage() {
        Fixture fixture = new Fixture();
        PostRunReviewRecord idLess = fixture.review();
        idLess.setId(null);
        List<Mono<FrozenPostRunEvidencePackage>> invalidRequired = List.of(
                fixture.store.freeze(null, fixture.review(), fixture.trajectory(), fixture.evidence(), fixture.request()),
                fixture.store.freeze(fixture.claim(), null, fixture.trajectory(), fixture.evidence(), fixture.request()),
                fixture.store.freeze(fixture.claim(), idLess, fixture.trajectory(), fixture.evidence(), fixture.request()),
                fixture.store.freeze(fixture.claim(), fixture.review(), null, fixture.evidence(), fixture.request()),
                fixture.store.freeze(fixture.claim(), fixture.review(), fixture.trajectory(), null, fixture.request())
        );
        invalidRequired.forEach(operation -> StepVerifier.create(operation)
                .expectError(IllegalArgumentException.class)
                .verify());

        PostRunReviewRecord foreignClaimReview = fixture.review();
        PostRunReviewClaim foreignClaim = new PostRunReviewClaim(
                UUID.randomUUID(), 4L, fixture.claimToken, "worker-a", fixture.now.plusSeconds(300), 1);
        PostRunReviewRecord foreignTrajectoryReview = fixture.review();
        foreignTrajectoryReview.setTrajectoryId(UUID.randomUUID());
        PostRunReviewRequest foreignRequest = new PostRunReviewRequest(
                UUID.randomUUID(), fixture.sourceTaskId, "tenant-a", "project-a", "workspace-a",
                fixture.sessionId.toString(), "TMS_WORKER", "mode-fingerprint", "runtime", false);
        for (Mono<FrozenPostRunEvidencePackage> operation : List.of(
                fixture.store.freeze(foreignClaim, foreignClaimReview, fixture.trajectory(), fixture.evidence(), null),
                fixture.store.freeze(fixture.claim(), foreignTrajectoryReview, fixture.trajectory(), fixture.evidence(), null),
                fixture.store.freeze(fixture.claim(), fixture.review(), fixture.trajectory(), fixture.evidence(), foreignRequest))) {
            StepVerifier.create(operation).expectError(IllegalArgumentException.class).verify();
        }
        verifyNoInteractions(fixture.databaseClient);
    }

    @Test
    void classifiesResolvedMissingAndFutureArtifactsWithoutTrustInflation() {
        ImprovementArtifactVerificationPort verifier = mock(ImprovementArtifactVerificationPort.class);
        Fixture fixture = new Fixture(verifier);
        when(verifier.verify(anyString(), any())).thenAnswer(invocation -> switch (invocation.getArgument(0, String.class)) {
            case "artifact:resolved" -> new ImprovementArtifactEvidence(
                    "artifact:resolved", "REPORT", "e".repeat(64), "v1", "RESOLVED",
                    fixture.now.minusSeconds(30), fixture.now.plusSeconds(300), Map.of("safe", true));
            case "artifact:missing" -> null;
            case "artifact:future" -> new ImprovementArtifactEvidence(
                    "artifact:future", "REPORT", "f".repeat(64), "", "RESOLVED",
                    fixture.now.plusSeconds(30), fixture.now.plusSeconds(300), Map.of());
            default -> throw new AssertionError();
        });
        PostRunEvidencePackage evidence = new PostRunEvidencePackage(
                fixture.trajectoryId, fixture.sourceTaskId, "agent_runtime", "COMPLETED", false,
                "agent_runtime_completed", 1, "AGENT", "TMS_WORKER", "mode-fingerprint",
                List.of("agent_runtime_started"),
                List.of("artifact:resolved", "artifact:missing", "artifact:future"),
                List.of(), Map.of(), PostRunEvidenceProvenance.REAL);

        StepVerifier.create(fixture.store.freeze(
                        fixture.claim(), fixture.review(), fixture.trajectory(), evidence, fixture.request()))
                .assertNext(frozen -> {
                    assertThat(frozen.items()).hasSize(6);
                    assertThat(frozen.items().get(3).integrityStatus()).isEqualTo("VERIFIED");
                    assertThat(frozen.items().get(3).sourceVersion()).isEqualTo("v1");
                    assertThat(frozen.items().get(4).integrityStatus()).isEqualTo("UNRESOLVED");
                    assertThat(frozen.items().get(4).sourceVersion()).isEqualTo("unknown");
                    assertThat(frozen.items().get(5).integrityStatus()).isEqualTo("UNRESOLVED");
                    assertThat(frozen.integrityStatus()).isEqualTo("INVALID");
                    assertThat(frozen.allowsProductionLearning()).isFalse();
                })
                .verifyComplete();
    }

    @Test
    void concurrentPackageConflictFailsClosedWhenWinnerIsNotVisible() {
        Fixture fixture = new Fixture();
        fixture.packageInsertWins = false;

        StepVerifier.create(fixture.store.freeze(
                        fixture.claim(), fixture.review(), fixture.trajectory(), fixture.evidence(), fixture.request()))
                .expectErrorSatisfies(error -> assertThat(error)
                        .isInstanceOf(IllegalStateException.class)
                        .hasMessageContaining("not visible"))
                .verify();
        assertThat(fixture.itemWrites).isZero();
    }

    private static final class Fixture {

        private final Instant now = Instant.parse("2026-07-12T10:00:00Z");
        private final DatabaseClient databaseClient = mock(DatabaseClient.class);
        private final UUID reviewId = UUID.fromString("00000000-0000-0000-0000-000000000801");
        private final UUID trajectoryId = UUID.fromString("00000000-0000-0000-0000-000000000802");
        private final UUID sourceTaskId = UUID.fromString("00000000-0000-0000-0000-000000000803");
        private final UUID sessionId = UUID.fromString("00000000-0000-0000-0000-000000000804");
        private final UUID claimToken = UUID.fromString("00000000-0000-0000-0000-000000000805");
        private final List<StoredItem> persistedItems = new ArrayList<>();
        private StoredHeader persistedHeader;
        private boolean bindSucceeds = true;
        private long itemRowsUpdated = 1L;
        private int packageWrites;
        private int itemWrites;
        private boolean packageInsertWins = true;
        private final PostRunEvidencePackageStore store;

        private Fixture() {
            this(null);
        }

        private Fixture(ImprovementArtifactVerificationPort artifactVerifier) {
            AtomicInteger sequence = new AtomicInteger();
            OrchestrationIdSource ids = namespace -> UUID.nameUUIDFromBytes(
                    (namespace + "#" + sequence.incrementAndGet()).getBytes(StandardCharsets.UTF_8)
            );
            OrchestrationTimeSource clock = () -> now;
            PostRunReviewProperties properties = new PostRunReviewProperties();
            when(databaseClient.sql(anyString())).thenAnswer(this::query);
            store = new PostRunEvidencePackageStore(
                    databaseClient,
                    new ObjectMapper().findAndRegisterModules(),
                    artifactVerifier,
                    ids,
                    clock,
                    properties
            );
        }

        private PostRunReviewClaim claim() {
            return new PostRunReviewClaim(reviewId, 4L, claimToken, "worker-a", now.plusSeconds(300), 1);
        }

        private PostRunReviewRecord review() {
            PostRunReviewRecord review = new PostRunReviewRecord();
            review.setId(reviewId);
            review.setTrajectoryId(trajectoryId);
            review.setTenantId("tenant-a");
            review.setProjectId("project-a");
            review.setWorkspaceId("workspace-a");
            review.setSessionId(sessionId.toString());
            review.setRuntimeModeId("TMS_WORKER");
            review.setRuntimeModeFingerprint("mode-fingerprint");
            return review;
        }

        private CompletedRunEvidence trajectory() {
            Map<String, Object> details = Map.of(
                    "tenantId", "tenant-a",
                    "projectId", "project-a",
                    "workspaceId", "workspace-a",
                    "sessionId", sessionId.toString(),
                    "runtimeModeId", "TMS_WORKER",
                    "runtimeModeFingerprint", "mode-fingerprint"
            );
            return new CompletedRunEvidence(
                    trajectoryId, sourceTaskId, sessionId, "AGENT", "COMPLETED", 1,
                    "agent_runtime_completed", false, "u".repeat(64), "a".repeat(64),
                    now.minusSeconds(60), List.of(Map.of("event", "agent_runtime_started", "details", details)),
                    "REAL", "VERIFIED", "c".repeat(64), false, true, null, null, Map.of()
            );
        }

        private PostRunEvidencePackage evidence() {
            return new PostRunEvidencePackage(
                    trajectoryId, sourceTaskId, "agent_runtime", "COMPLETED", false,
                    "agent_runtime_completed", 1, "AGENT", "TMS_WORKER", "mode-fingerprint",
                    List.of("agent_runtime_started"), List.of(), List.of(PostRunReviewSignal.MEMORY_PROPOSED),
                    Map.of("status", "COMPLETED"), PostRunEvidenceProvenance.REAL
            );
        }

        private PostRunReviewRequest request() {
            return new PostRunReviewRequest(
                    trajectoryId, sourceTaskId, "tenant-a", "project-a", "workspace-a", sessionId.toString(),
                    "TMS_WORKER", "mode-fingerprint", "runtime", false
            );
        }

        @SuppressWarnings({"unchecked", "rawtypes"})
        private Object query(InvocationOnMock invocation) {
            String sql = invocation.getArgument(0, String.class);
            QueryState state = new QueryState(sql);
            DatabaseClient.GenericExecuteSpec spec = mock(DatabaseClient.GenericExecuteSpec.class);
            when(spec.bind(anyString(), any())).thenAnswer(bind -> {
                state.bindings.put(bind.getArgument(0), bind.getArgument(1));
                return spec;
            });
            when(spec.bindNull(anyString(), any())).thenAnswer(bind -> {
                state.bindings.put(bind.getArgument(0), null);
                return spec;
            });
            when(spec.map(any(BiFunction.class))).thenAnswer(map -> map(state, map));
            FetchSpec<?> fetch = mock(FetchSpec.class);
            when(spec.fetch()).thenReturn((FetchSpec) fetch);
            when(fetch.rowsUpdated()).thenAnswer(ignored -> rowsUpdated(state));
            return spec;
        }

        @SuppressWarnings({"unchecked", "rawtypes"})
        private Object map(QueryState state, InvocationOnMock invocation) {
            BiFunction<Row, RowMetadata, Object> mapper = invocation.getArgument(0);
            if (state.sql.contains("INSERT INTO agent_post_run_evidence_packages")) {
                packageWrites++;
                if (!packageInsertWins) {
                    return rows(List.of());
                }
                persistedHeader = StoredHeader.from(state.bindings);
                return rows(List.of(mapper.apply(row(Map.of("id", persistedHeader.id)), mock(RowMetadata.class))));
            }
            if (state.sql.contains("FROM agent_post_run_evidence_packages")) {
                if (persistedHeader == null) {
                    return rows(List.of());
                }
                return rows(List.of(mapper.apply(row(persistedHeader.values()), mock(RowMetadata.class))));
            }
            if (state.sql.contains("FROM agent_post_run_evidence_items")) {
                return rows(persistedItems.stream()
                        .map(item -> mapper.apply(row(item.values()), mock(RowMetadata.class)))
                        .toList());
            }
            throw new AssertionError("Unexpected mapped SQL: " + state.sql);
        }

        private Mono<Long> rowsUpdated(QueryState state) {
            if (state.sql.contains("INSERT INTO agent_post_run_evidence_items")) {
                itemWrites++;
                if (itemRowsUpdated == 1L) {
                    persistedItems.add(StoredItem.from(state.bindings));
                }
                return Mono.just(itemRowsUpdated);
            }
            if (state.sql.contains("UPDATE agent_post_run_reviews")) {
                return Mono.just(bindSucceeds ? 1L : 0L);
            }
            throw new AssertionError("Unexpected update SQL: " + state.sql);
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
    }

    private record QueryState(String sql, Map<String, Object> bindings) {
        private QueryState(String sql) {
            this(sql, new LinkedHashMap<>());
        }
    }

    private record StoredHeader(
            UUID id,
            UUID reviewId,
            UUID trajectoryId,
            String schemaVersion,
            String provenance,
            String integrityStatus,
            String completenessStatus,
            boolean productionEligible,
            String snapshotJson,
            String snapshotHash,
            String itemSetHash,
            Instant createdAt
    ) {
        private static StoredHeader from(Map<String, Object> bindings) {
            return new StoredHeader(
                    (UUID) bindings.get("id"), (UUID) bindings.get("reviewId"), (UUID) bindings.get("trajectoryId"),
                    (String) bindings.get("schemaVersion"), (String) bindings.get("provenance"),
                    (String) bindings.get("integrityStatus"), (String) bindings.get("completenessStatus"),
                    Boolean.TRUE.equals(bindings.get("productionEligible")), (String) bindings.get("snapshotJson"),
                    (String) bindings.get("snapshotHash"), (String) bindings.get("itemSetHash"),
                    (Instant) bindings.get("createdAt")
            );
        }

        private Map<String, Object> values() {
            Map<String, Object> values = new HashMap<>();
            values.put("id", id);
            values.put("review_id", reviewId);
            values.put("trajectory_id", trajectoryId);
            values.put("schema_version", schemaVersion);
            values.put("provenance", provenance);
            values.put("integrity_status", integrityStatus);
            values.put("completeness_status", completenessStatus);
            values.put("production_eligible", productionEligible);
            values.put("snapshot_json", snapshotJson);
            values.put("snapshot_hash", snapshotHash);
            values.put("item_set_hash", itemSetHash);
            values.put("created_at", createdAt);
            return values;
        }
    }

    private record StoredItem(Map<String, Object> values) {
        private static StoredItem from(Map<String, Object> bindings) {
            Map<String, Object> values = new HashMap<>();
            values.put("id", bindings.get("id"));
            values.put("ordinal_no", bindings.get("ordinal"));
            values.put("item_type", bindings.get("itemType"));
            values.put("source_ref", bindings.get("sourceRef"));
            values.put("source_version", bindings.get("sourceVersion"));
            values.put("content_hash", bindings.get("contentHash"));
            values.put("integrity_status", bindings.get("integrityStatus"));
            values.put("trust_level", bindings.get("trustLevel"));
            values.put("observed_at", bindings.get("observedAt"));
            values.put("expires_at", bindings.get("expiresAt"));
            values.put("payload_json", bindings.get("payloadJson"));
            values.put("payload_hash", bindings.get("payloadHash"));
            return new StoredItem(values);
        }
    }
}
