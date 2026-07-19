package com.svedentsov.qa.orchestration.runtime.postrun;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PostRunEvidencePackageStoreVerificationTest {

    @Test
    void restoresOneIntactImmutablePackage() {
        Fixture fixture = fixture(
                Instant.parse("2026-07-03T00:00:00Z"),
                Instant.parse("2026-07-10T00:00:00Z")
        );

        FrozenPostRunEvidencePackage restored = fixture.store().restore(fixture.stored(), fixture.items());

        assertThat(restored.allowsProductionLearning()).isTrue();
        assertThat(restored.evidence()).isEqualTo(fixture.evidence());
        assertThatThrownBy(() -> restored.items().add(fixture.items().getFirst()))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> restored.evidence().summary().put("changed", true))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void rejectsTamperedSnapshotAndHeaderProvenance() {
        Fixture fixture = fixture(
                Instant.parse("2026-07-03T00:00:00Z"),
                Instant.parse("2026-07-10T00:00:00Z")
        );
        PostRunEvidencePackageStore.StoredPackage changedSnapshot = copy(
                fixture.stored(), fixture.stored().snapshotJson() + " ", fixture.stored().provenance());
        PostRunEvidencePackageStore.StoredPackage changedProvenance = copy(
                fixture.stored(), fixture.stored().snapshotJson(), "SYNTHETIC");

        assertReason(fixture, changedSnapshot, "snapshot_hash_mismatch");
        assertReason(fixture, changedProvenance, "snapshot_provenance_mismatch");
    }

    @Test
    void rejectsMissingOrForeignRequiredItems() {
        Fixture fixture = fixture(
                Instant.parse("2026-07-03T00:00:00Z"),
                Instant.parse("2026-07-10T00:00:00Z")
        );
        List<PostRunEvidenceItem> missing = fixture.items().subList(0, 2);
        List<PostRunEvidenceItem> foreign = new ArrayList<>(fixture.items());
        PostRunEvidenceItem scope = foreign.get(2);
        foreign.set(2, new PostRunEvidenceItem(
                scope.id(), scope.ordinal(), scope.itemType(), "foreign#scope", scope.sourceVersion(),
                scope.contentHash(), scope.integrityStatus(), scope.trustLevel(), scope.observedAt(),
                scope.expiresAt(), scope.payload(), scope.payloadHash()
        ));

        assertThatThrownBy(() -> fixture.store().restore(fixture.stored(), missing))
                .isInstanceOfSatisfying(PostRunEvidencePackageVerificationException.class,
                        error -> assertThat(error.reasonCode()).isEqualTo("required_items_missing"));
        assertThatThrownBy(() -> fixture.store().restore(fixture.stored(), foreign))
                .isInstanceOfSatisfying(PostRunEvidencePackageVerificationException.class,
                        error -> assertThat(error.reasonCode()).isEqualTo("item_set_hash_mismatch"));
    }

    @Test
    void expiredPackageIsIntactButNotEligibleForLearning() {
        Fixture fixture = fixture(
                Instant.parse("2026-07-05T00:00:00Z"),
                Instant.parse("2026-07-04T00:00:00Z")
        );

        FrozenPostRunEvidencePackage restored = fixture.store().restore(fixture.stored(), fixture.items());

        assertThat(restored.usableNow()).isFalse();
        assertThat(restored.allowsProductionLearning()).isFalse();
    }

    @Test
    void rejectsIncompleteHeadersAndInvalidRequiredItemStructure() {
        Fixture fixture = fixture(
                Instant.parse("2026-07-03T00:00:00Z"),
                Instant.parse("2026-07-10T00:00:00Z")
        );

        assertThatThrownBy(() -> fixture.store().restore(null, fixture.items()))
                .isInstanceOfSatisfying(PostRunEvidencePackageVerificationException.class,
                        error -> assertThat(error.reasonCode()).isEqualTo("package_header_incomplete"));
        PostRunEvidencePackageStore.StoredPackage unsupportedSchema = new PostRunEvidencePackageStore.StoredPackage(
                fixture.stored().id(), fixture.stored().reviewId(), fixture.stored().trajectoryId(),
                "unsupported-schema", fixture.stored().provenance(), fixture.stored().integrityStatus(),
                fixture.stored().completenessStatus(), fixture.stored().productionEligible(), fixture.stored().snapshotJson(),
                fixture.stored().snapshotHash(), fixture.stored().itemSetHash(), fixture.stored().createdAt()
        );
        assertReason(fixture, unsupportedSchema, fixture.items(), "package_schema_mismatch");
        PostRunEvidencePackageStore.StoredPackage invalidHash = new PostRunEvidencePackageStore.StoredPackage(
                fixture.stored().id(), fixture.stored().reviewId(), fixture.stored().trajectoryId(),
                fixture.stored().schemaVersion(), fixture.stored().provenance(), fixture.stored().integrityStatus(),
                fixture.stored().completenessStatus(), fixture.stored().productionEligible(), fixture.stored().snapshotJson(),
                "f".repeat(63), fixture.stored().itemSetHash(), fixture.stored().createdAt()
        );
        assertReason(fixture, invalidHash, fixture.items(), "package_hash_invalid");

        List<PostRunEvidenceItem> wrongType = new ArrayList<>(fixture.items());
        wrongType.set(0, copyItem(fixture.store(), wrongType.getFirst(), 0, "ARTIFACT", null, null, null));
        assertReason(fixture, storedFor(fixture, wrongType, "VERIFIED", "COMPLETE", true), wrongType,
                "item_type_invalid");

        List<PostRunEvidenceItem> foreignTrajectory = new ArrayList<>(fixture.items());
        foreignTrajectory.set(0, copyItem(fixture.store(), foreignTrajectory.getFirst(), 0, null, "foreign-trajectory", null, null));
        assertReason(fixture, storedFor(fixture, foreignTrajectory, "VERIFIED", "COMPLETE", true), foreignTrajectory,
                "trajectory_item_mismatch");
    }

    @Test
    void rejectsPayloadAndScopeBindingTamperingEvenWhenHashesAreRecomputed() {
        Fixture fixture = fixture(
                Instant.parse("2026-07-03T00:00:00Z"),
                Instant.parse("2026-07-10T00:00:00Z")
        );

        List<PostRunEvidenceItem> badPayloadHash = new ArrayList<>(fixture.items());
        PostRunEvidenceItem original = badPayloadHash.getFirst();
        badPayloadHash.set(0, new PostRunEvidenceItem(
                original.id(), original.ordinal(), original.itemType(), original.sourceRef(), original.sourceVersion(),
                original.contentHash(), original.integrityStatus(), original.trustLevel(), original.observedAt(),
                original.expiresAt(), original.payload(), "f".repeat(64)
        ));
        assertReason(fixture, storedFor(fixture, badPayloadHash, "VERIFIED", "COMPLETE", true), badPayloadHash,
                "item_payload_hash_mismatch");

        List<PostRunEvidenceItem> wrongTrajectoryPayload = new ArrayList<>(fixture.items());
        wrongTrajectoryPayload.set(0, copyItem(fixture.store(), wrongTrajectoryPayload.getFirst(), 0, null, null,
                Map.of("status", "COMPLETED", "provenance", "REAL", "eventCount", 2, "containsError", false), null));
        assertReason(fixture, storedFor(fixture, wrongTrajectoryPayload, "VERIFIED", "COMPLETE", true),
                wrongTrajectoryPayload, "trajectory_item_snapshot_mismatch");

        List<PostRunEvidenceItem> wrongTracePayload = new ArrayList<>(fixture.items());
        wrongTracePayload.set(1, copyItem(fixture.store(), wrongTracePayload.get(1), 1, null, null,
                Map.of("events", List.of("different-event"), "declaredEventCount", 1), null));
        assertReason(fixture, storedFor(fixture, wrongTracePayload, "VERIFIED", "COMPLETE", true), wrongTracePayload,
                "trace_item_snapshot_mismatch");

        List<PostRunEvidenceItem> unverifiedScope = new ArrayList<>(fixture.items());
        unverifiedScope.set(2, copyItem(fixture.store(), unverifiedScope.get(2), 2, null, null,
                Map.of(
                        "tenantId", "tenant-a", "projectId", "project-a", "workspaceId", "workspace-a",
                        "sessionId", "session-a", "runtimeModeId", "TMS_WORKER",
                        "runtimeModeFingerprint", "mode-fingerprint", "bindingStatus", "MISMATCH_OR_MISSING"
                ), null));
        assertReason(fixture, storedFor(fixture, unverifiedScope, "VERIFIED", "COMPLETE", true), unverifiedScope,
                "scope_binding_not_verified");

        assertReason(fixture, storedFor(fixture, fixture.items(), "INVALID", "COMPLETE", true), fixture.items(),
                "package_status_mismatch");
    }

    @Test
    void rejectsEveryIncompleteHeaderAndMalformedSnapshotFailClosed() {
        Fixture fixture = fixture(
                Instant.parse("2026-07-03T00:00:00Z"),
                Instant.parse("2026-07-10T00:00:00Z")
        );
        List<PostRunEvidencePackageStore.StoredPackage> incomplete = List.of(
                withField(fixture.stored(), 0, null),
                withField(fixture.stored(), 1, null),
                withField(fixture.stored(), 2, null),
                withField(fixture.stored(), 4, " "),
                withField(fixture.stored(), 5, " "),
                withField(fixture.stored(), 6, " "),
                withField(fixture.stored(), 8, " "),
                withField(fixture.stored(), 11, null)
        );
        incomplete.forEach(stored -> assertReason(fixture, stored, "package_header_incomplete"));

        for (Object schema : new Object[]{null, "v0"}) {
            assertReason(fixture, withField(fixture.stored(), 3, schema), "package_schema_mismatch");
        }
        for (int field : new int[]{9, 10}) {
            assertReason(fixture, withField(fixture.stored(), field, null), "package_hash_invalid");
            assertReason(fixture, withField(fixture.stored(), field, "A".repeat(64)), "package_hash_invalid");
        }

        PostRunEvidencePackageStore.StoredPackage malformed = withSnapshot(fixture.stored(), "{broken");
        assertReason(fixture, malformed, "snapshot_json_invalid");
        PostRunEvidencePackageStore.StoredPackage nullSnapshot = withSnapshot(fixture.stored(), "null");
        assertReason(fixture, nullSnapshot, "snapshot_trajectory_mismatch");
    }

    @Test
    void rejectsEveryItemSequenceAndCoreSourceCorruption() {
        Fixture fixture = fixture(
                Instant.parse("2026-07-03T00:00:00Z"),
                Instant.parse("2026-07-10T00:00:00Z")
        );
        assertThatThrownBy(() -> fixture.store().restore(fixture.stored(), null))
                .isInstanceOf(PostRunEvidencePackageVerificationException.class);

        List<PostRunEvidenceItem> nullItem = new ArrayList<>(fixture.items());
        nullItem.set(1, null);
        assertReason(fixture, fixture.stored(), nullItem, "item_sequence_invalid");

        List<PostRunEvidenceItem> wrongOrdinal = new ArrayList<>(fixture.items());
        wrongOrdinal.set(1, copyItem(fixture.store(), wrongOrdinal.get(1), 2, null, null, null, null));
        assertReason(fixture, fixture.stored(), wrongOrdinal, "item_sequence_invalid");

        List<PostRunEvidenceItem> duplicateId = new ArrayList<>(fixture.items());
        PostRunEvidenceItem second = duplicateId.get(1);
        PostRunEvidenceItem first = duplicateId.getFirst();
        duplicateId.set(1, new PostRunEvidenceItem(
                first.id(), second.ordinal(), second.itemType(), second.sourceRef(), second.sourceVersion(),
                second.contentHash(), second.integrityStatus(), second.trustLevel(), second.observedAt(),
                second.expiresAt(), second.payload(), second.payloadHash()));
        assertReason(fixture, fixture.stored(), duplicateId, "item_sequence_invalid");

        for (int index : new int[]{1, 2}) {
            List<PostRunEvidenceItem> wrongType = new ArrayList<>(fixture.items());
            wrongType.set(index, copyItem(fixture.store(), wrongType.get(index), index, "ARTIFACT", null, null, null));
            assertReason(fixture, fixture.stored(), wrongType, "item_type_invalid");
        }

        List<PostRunEvidenceItem> artifactItems = new ArrayList<>(fixture.items());
        artifactItems.add(item(fixture.store(), 3, "ARTIFACT", "artifact-1",
                Instant.parse("2026-07-01T00:00:00Z"), Instant.parse("2026-07-10T00:00:00Z"),
                Map.of("kind", "test")));
        PostRunEvidencePackageStore.StoredPackage artifactStored =
                storedFor(fixture, artifactItems, "VERIFIED", "COMPLETE", true);
        assertThat(fixture.store().restore(artifactStored, artifactItems).items()).hasSize(4);
        List<PostRunEvidenceItem> wrongArtifactType = new ArrayList<>(artifactItems);
        wrongArtifactType.set(3, copyItem(fixture.store(), wrongArtifactType.get(3), 3,
                "TRACE_EVENT_SET", null, null, null));
        assertReason(fixture, artifactStored, wrongArtifactType, "item_type_invalid");

        for (int index : new int[]{1, 2}) {
            List<PostRunEvidenceItem> foreignSource = new ArrayList<>(fixture.items());
            foreignSource.set(index, copyItem(fixture.store(), foreignSource.get(index), index,
                    null, "foreign-source", null, null));
            assertReason(fixture, storedFor(fixture, foreignSource, "VERIFIED", "COMPLETE", true),
                    foreignSource, "core_item_source_mismatch");
        }
    }

    @Test
    void rejectsEachCorePayloadMismatchIndependently() {
        Fixture fixture = fixture(
                Instant.parse("2026-07-03T00:00:00Z"),
                Instant.parse("2026-07-10T00:00:00Z")
        );
        List<Map<String, Object>> trajectoryPayloads = List.of(
                Map.of("status", "FAILED", "provenance", "REAL", "eventCount", 1, "containsError", false),
                Map.of("status", "COMPLETED", "provenance", "INCOMPLETE", "eventCount", 1, "containsError", false),
                Map.of("status", "COMPLETED", "provenance", "REAL", "eventCount", 2, "containsError", false),
                Map.of("status", "COMPLETED", "provenance", "REAL", "eventCount", 1, "containsError", "false"),
                Map.of("status", "COMPLETED", "provenance", "REAL", "eventCount", 1, "containsError", true)
        );
        for (Map<String, Object> payload : trajectoryPayloads) {
            List<PostRunEvidenceItem> changed = replacePayload(fixture, 0, payload);
            assertReason(fixture, storedFor(fixture, changed, "VERIFIED", "COMPLETE", true), changed,
                    "trajectory_item_snapshot_mismatch");
        }

        for (Map<String, Object> payload : List.of(
                Map.<String, Object>of("events", List.of("agent_runtime_started"), "declaredEventCount", 2),
                Map.<String, Object>of("events", "not-a-list", "declaredEventCount", 1),
                Map.<String, Object>of("events", List.of("different"), "declaredEventCount", 1))) {
            List<PostRunEvidenceItem> changed = replacePayload(fixture, 1, payload);
            assertReason(fixture, storedFor(fixture, changed, "VERIFIED", "COMPLETE", true), changed,
                    "trace_item_snapshot_mismatch");
        }

        for (Map<String, Object> payload : List.of(
                scopePayload("MISMATCH", "TMS_WORKER", "mode-fingerprint"),
                scopePayload("VERIFIED", "OTHER", "mode-fingerprint"),
                scopePayload("VERIFIED", "TMS_WORKER", "other-fingerprint"),
                scopePayload("VERIFIED", null, "mode-fingerprint"),
                scopePayload("VERIFIED", "TMS_WORKER", null))) {
            List<PostRunEvidenceItem> changed = replacePayload(fixture, 2, payload);
            String reason = "VERIFIED".equals(payload.get("bindingStatus"))
                    ? "scope_mode_snapshot_mismatch"
                    : "scope_binding_not_verified";
            assertReason(fixture, storedFor(fixture, changed, "VERIFIED", "COMPLETE", true), changed, reason);
        }
    }

    private void assertReason(
            Fixture fixture,
            PostRunEvidencePackageStore.StoredPackage stored,
            String reason
    ) {
        assertReason(fixture, stored, fixture.items(), reason);
    }

    private void assertReason(
            Fixture fixture,
            PostRunEvidencePackageStore.StoredPackage stored,
            List<PostRunEvidenceItem> items,
            String reason
    ) {
        assertThatThrownBy(() -> fixture.store().restore(stored, items))
                .isInstanceOfSatisfying(PostRunEvidencePackageVerificationException.class,
                        error -> assertThat(error.reasonCode()).isEqualTo(reason));
    }

    private PostRunEvidencePackageStore.StoredPackage storedFor(
            Fixture fixture,
            List<PostRunEvidenceItem> items,
            String integrity,
            String completeness,
            boolean productionEligible
    ) {
        PostRunEvidencePackageStore.StoredPackage source = fixture.stored();
        return new PostRunEvidencePackageStore.StoredPackage(
                source.id(), source.reviewId(), source.trajectoryId(), source.schemaVersion(), source.provenance(),
                integrity, completeness, productionEligible, source.snapshotJson(), source.snapshotHash(),
                fixture.store().itemSetHash(items), source.createdAt()
        );
    }

    private PostRunEvidenceItem copyItem(
            PostRunEvidencePackageStore store,
            PostRunEvidenceItem source,
            int ordinal,
            String itemType,
            String sourceRef,
            Map<String, Object> payload,
            String payloadHash
    ) {
        Map<String, Object> effectivePayload = payload == null ? source.payload() : payload;
        return new PostRunEvidenceItem(
                source.id(), ordinal, itemType == null ? source.itemType() : itemType,
                sourceRef == null ? source.sourceRef() : sourceRef, source.sourceVersion(), source.contentHash(),
                source.integrityStatus(), source.trustLevel(), source.observedAt(), source.expiresAt(), effectivePayload,
                payloadHash == null ? store.sha256(store.json(effectivePayload)) : payloadHash
        );
    }

    private PostRunEvidencePackageStore.StoredPackage copy(
            PostRunEvidencePackageStore.StoredPackage source,
            String snapshotJson,
            String provenance
    ) {
        return new PostRunEvidencePackageStore.StoredPackage(
                source.id(), source.reviewId(), source.trajectoryId(), source.schemaVersion(), provenance,
                source.integrityStatus(), source.completenessStatus(), source.productionEligible(),
                snapshotJson, source.snapshotHash(), source.itemSetHash(), source.createdAt()
        );
    }

    private PostRunEvidencePackageStore.StoredPackage withField(
            PostRunEvidencePackageStore.StoredPackage source,
            int field,
            Object value
    ) {
        return new PostRunEvidencePackageStore.StoredPackage(
                field == 0 ? (UUID) value : source.id(),
                field == 1 ? (UUID) value : source.reviewId(),
                field == 2 ? (UUID) value : source.trajectoryId(),
                field == 3 ? (String) value : source.schemaVersion(),
                field == 4 ? (String) value : source.provenance(),
                field == 5 ? (String) value : source.integrityStatus(),
                field == 6 ? (String) value : source.completenessStatus(),
                source.productionEligible(),
                field == 8 ? (String) value : source.snapshotJson(),
                field == 9 ? (String) value : source.snapshotHash(),
                field == 10 ? (String) value : source.itemSetHash(),
                field == 11 ? (Instant) value : source.createdAt()
        );
    }

    private PostRunEvidencePackageStore.StoredPackage withSnapshot(
            PostRunEvidencePackageStore.StoredPackage source,
            String snapshot
    ) {
        return new PostRunEvidencePackageStore.StoredPackage(
                source.id(), source.reviewId(), source.trajectoryId(), source.schemaVersion(), source.provenance(),
                source.integrityStatus(), source.completenessStatus(), source.productionEligible(), snapshot,
                fixtureStore(source).sha256(snapshot), source.itemSetHash(), source.createdAt()
        );
    }

    private PostRunEvidencePackageStore fixtureStore(PostRunEvidencePackageStore.StoredPackage ignored) {
        PostRunReviewProperties properties = new PostRunReviewProperties();
        return new PostRunEvidencePackageStore(
                null, new ObjectMapper().findAndRegisterModules(), null,
                namespace -> UUID.nameUUIDFromBytes(namespace.getBytes(java.nio.charset.StandardCharsets.UTF_8)),
                () -> Instant.parse("2026-07-03T00:00:00Z"), properties);
    }

    private List<PostRunEvidenceItem> replacePayload(Fixture fixture, int index, Map<String, Object> payload) {
        List<PostRunEvidenceItem> changed = new ArrayList<>(fixture.items());
        changed.set(index, copyItem(fixture.store(), changed.get(index), index, null, null, payload, null));
        return changed;
    }

    private Map<String, Object> scopePayload(String binding, String mode, String fingerprint) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("tenantId", "tenant-a");
        payload.put("projectId", "project-a");
        payload.put("workspaceId", "workspace-a");
        payload.put("sessionId", "session-a");
        payload.put("runtimeModeId", mode);
        payload.put("runtimeModeFingerprint", fingerprint);
        payload.put("bindingStatus", binding);
        return payload;
    }

    private Fixture fixture(Instant currentTime, Instant expiresAt) {
        PostRunReviewProperties properties = new PostRunReviewProperties();
        PostRunEvidencePackageStore store = new PostRunEvidencePackageStore(
                null,
                new ObjectMapper().findAndRegisterModules(),
                null,
                namespace -> UUID.nameUUIDFromBytes(namespace.getBytes(java.nio.charset.StandardCharsets.UTF_8)),
                () -> currentTime,
                properties
        );
        UUID trajectoryId = UUID.fromString("00000000-0000-0000-0000-000000000501");
        PostRunEvidencePackage evidence = new PostRunEvidencePackage(
                trajectoryId,
                UUID.fromString("00000000-0000-0000-0000-000000000502"),
                "agent_runtime",
                "COMPLETED",
                false,
                "agent_runtime_completed",
                1,
                "AGENT",
                "TMS_WORKER",
                "mode-fingerprint",
                List.of("agent_runtime_started"),
                List.of(),
                List.of(PostRunReviewSignal.MEMORY_PROPOSED),
                Map.of("status", "COMPLETED"),
                PostRunEvidenceProvenance.REAL
        );
        Instant observedAt = Instant.parse("2026-07-01T00:00:00Z");
        List<PostRunEvidenceItem> items = List.of(
                item(store, 0, "TRAJECTORY", trajectoryId.toString(), observedAt, expiresAt, Map.of(
                        "status", "COMPLETED",
                        "provenance", "REAL",
                        "eventCount", 1,
                        "containsError", false
                )),
                item(store, 1, "TRACE_EVENT_SET", trajectoryId + "#trace-events", observedAt, expiresAt, Map.of(
                        "events", List.of("agent_runtime_started"),
                        "declaredEventCount", 1
                )),
                item(store, 2, "SCOPE_BINDING", trajectoryId + "#scope", observedAt, expiresAt, Map.of(
                        "tenantId", "tenant-a",
                        "projectId", "project-a",
                        "workspaceId", "workspace-a",
                        "sessionId", "session-a",
                        "runtimeModeId", "TMS_WORKER",
                        "runtimeModeFingerprint", "mode-fingerprint",
                        "bindingStatus", "VERIFIED"
                ))
        );
        String snapshot = store.json(evidence);
        Instant createdAt = Instant.parse("2026-07-02T00:00:00Z");
        PostRunEvidencePackageStore.StoredPackage stored = new PostRunEvidencePackageStore.StoredPackage(
                UUID.fromString("00000000-0000-0000-0000-000000000503"),
                UUID.fromString("00000000-0000-0000-0000-000000000504"),
                trajectoryId,
                PostRunEvidencePackageStore.SCHEMA_VERSION,
                "REAL",
                "VERIFIED",
                "COMPLETE",
                true,
                snapshot,
                store.sha256(snapshot),
                store.itemSetHash(items),
                createdAt
        );
        return new Fixture(store, stored, items, evidence);
    }

    private PostRunEvidenceItem item(
            PostRunEvidencePackageStore store,
            int ordinal,
            String type,
            String sourceRef,
            Instant observedAt,
            Instant expiresAt,
            Map<String, Object> payload
    ) {
        String payloadJson = store.json(payload);
        return new PostRunEvidenceItem(
                UUID.nameUUIDFromBytes((type + ordinal).getBytes(java.nio.charset.StandardCharsets.UTF_8)),
                ordinal,
                type,
                sourceRef,
                "post-run-evidence-v1",
                store.sha256(sourceRef),
                "VERIFIED",
                "TEST",
                observedAt,
                expiresAt,
                new LinkedHashMap<>(payload),
                store.sha256(payloadJson)
        );
    }

    private record Fixture(
            PostRunEvidencePackageStore store,
            PostRunEvidencePackageStore.StoredPackage stored,
            List<PostRunEvidenceItem> items,
            PostRunEvidencePackage evidence
    ) {
    }
}
