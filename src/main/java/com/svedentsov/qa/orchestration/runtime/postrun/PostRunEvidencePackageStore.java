package com.svedentsov.qa.orchestration.runtime.postrun;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.MapperFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.svedentsov.qa.orchestration.determinism.OrchestrationIdSource;
import com.svedentsov.qa.orchestration.determinism.OrchestrationTimeSource;
import com.svedentsov.qa.orchestration.improvement.contract.ImprovementArtifactEvidence;
import com.svedentsov.qa.orchestration.improvement.contract.ImprovementArtifactVerificationPort;
import com.svedentsov.qa.orchestration.improvement.contract.ImprovementScope;
import com.svedentsov.qa.orchestration.improvement.contract.CompletedRunEvidence;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Freezes one canonical evidence package and reuses it for every retry of the same review. */
@Repository
public class PostRunEvidencePackageStore {

    static final String SCHEMA_VERSION = "post-run-evidence-v1";
    private static final TypeReference<Map<String, Object>> MAP = new TypeReference<>() { };
    private static final PostRunEvidenceScopeVerifier SCOPE_VERIFIER = new PostRunEvidenceScopeVerifier();

    private final DatabaseClient databaseClient;
    private final ObjectMapper canonicalMapper;
    private final ImprovementArtifactVerificationPort artifactVerifier;
    private final OrchestrationIdSource idSource;
    private final OrchestrationTimeSource timeSource;
    private final Duration evidenceMaxAge;

    public PostRunEvidencePackageStore(
            DatabaseClient databaseClient,
            ObjectMapper objectMapper,
            ImprovementArtifactVerificationPort artifactVerifier,
            OrchestrationIdSource idSource,
            OrchestrationTimeSource timeSource,
            PostRunReviewProperties properties
    ) {
        this.databaseClient = databaseClient;
        this.canonicalMapper = (objectMapper == null ? new ObjectMapper().findAndRegisterModules() : objectMapper)
                .copy()
                .configure(MapperFeature.SORT_PROPERTIES_ALPHABETICALLY, true)
                .configure(SerializationFeature.ORDER_MAP_ENTRIES_BY_KEYS, true);
        this.artifactVerifier = artifactVerifier;
        this.idSource = idSource;
        this.timeSource = timeSource;
        Duration configuredMaxAge = properties == null ? null : properties.getEvidenceMaxAge();
        this.evidenceMaxAge = configuredMaxAge == null || configuredMaxAge.isZero() || configuredMaxAge.isNegative()
                ? Duration.ofDays(30)
                : configuredMaxAge;
    }

    public Mono<FrozenPostRunEvidencePackage> findByReviewId(UUID reviewId) {
        if (reviewId == null) {
            return Mono.empty();
        }
        return databaseClient.sql("""
                SELECT id, review_id, trajectory_id, schema_version, provenance,
                       integrity_status, completeness_status, production_eligible,
                       snapshot_json, snapshot_hash, item_set_hash, created_at
                FROM agent_post_run_evidence_packages
                WHERE review_id = :reviewId
                """)
                .bind("reviewId", reviewId)
                .map((row, metadata) -> new StoredPackage(
                        row.get("id", UUID.class),
                        row.get("review_id", UUID.class),
                        row.get("trajectory_id", UUID.class),
                        row.get("schema_version", String.class),
                        row.get("provenance", String.class),
                        row.get("integrity_status", String.class),
                        row.get("completeness_status", String.class),
                        Boolean.TRUE.equals(row.get("production_eligible", Boolean.class)),
                        row.get("snapshot_json", String.class),
                        row.get("snapshot_hash", String.class),
                        row.get("item_set_hash", String.class),
                        row.get("created_at", Instant.class)
                ))
                .one()
                .flatMap(stored -> items(stored.id()).collectList()
                        .map(items -> restore(stored, items)));
    }

    Mono<FrozenPostRunEvidencePackage> findByPackageId(UUID packageId) {
        if (packageId == null) {
            return Mono.empty();
        }
        return databaseClient.sql("""
                SELECT id, review_id, trajectory_id, schema_version, provenance,
                       integrity_status, completeness_status, production_eligible,
                       snapshot_json, snapshot_hash, item_set_hash, created_at
                FROM agent_post_run_evidence_packages
                WHERE id = :packageId
                """)
                .bind("packageId", packageId)
                .map((row, metadata) -> new StoredPackage(
                        row.get("id", UUID.class),
                        row.get("review_id", UUID.class),
                        row.get("trajectory_id", UUID.class),
                        row.get("schema_version", String.class),
                        row.get("provenance", String.class),
                        row.get("integrity_status", String.class),
                        row.get("completeness_status", String.class),
                        Boolean.TRUE.equals(row.get("production_eligible", Boolean.class)),
                        row.get("snapshot_json", String.class),
                        row.get("snapshot_hash", String.class),
                        row.get("item_set_hash", String.class),
                        row.get("created_at", Instant.class)
                ))
                .one()
                .flatMap(stored -> items(stored.id()).collectList()
                        .map(packageItems -> restore(stored, packageItems)));
    }

    @Transactional
    public Mono<FrozenPostRunEvidencePackage> freeze(
            PostRunReviewClaim claim,
            PostRunReviewRecord review,
            CompletedRunEvidence trajectory,
            PostRunEvidencePackage evidence,
            PostRunReviewRequest request
    ) {
        if (claim == null || review == null || review.getId() == null || trajectory == null || evidence == null) {
            return Mono.error(new IllegalArgumentException("Нужны claim, review, trajectory и evidence"));
        }
        if (!review.getId().equals(claim.reviewId())
                || !sameId(review.getTrajectoryId(), trajectory.trajectoryId())
                || !sameId(evidence.trajectoryId(), trajectory.trajectoryId())
                || (request != null && !sameId(request.trajectoryId(), trajectory.trajectoryId()))) {
            return Mono.error(new IllegalArgumentException(
                    "Post-run review, request and evidence must reference the same trajectory"));
        }
        return findByReviewId(review.getId())
                .switchIfEmpty(Mono.defer(() -> insertFrozen(claim, review, trajectory, evidence, request)));
    }

    private Mono<FrozenPostRunEvidencePackage> insertFrozen(
            PostRunReviewClaim claim,
            PostRunReviewRecord review,
            CompletedRunEvidence trajectory,
            PostRunEvidencePackage evidence,
            PostRunReviewRequest request
    ) {
        return Mono.fromCallable(() -> candidate(review, trajectory, evidence, request))
                .subscribeOn(Schedulers.boundedElastic())
                .flatMap(candidate -> databaseClient.sql("""
                INSERT INTO agent_post_run_evidence_packages(
                    id, review_id, trajectory_id, schema_version, provenance,
                    integrity_status, completeness_status, production_eligible,
                    snapshot_json, snapshot_hash, item_set_hash, created_at
                ) VALUES (
                    :id, :reviewId, :trajectoryId, :schemaVersion, :provenance,
                    :integrityStatus, :completenessStatus, :productionEligible,
                    :snapshotJson, :snapshotHash, :itemSetHash, :createdAt
                )
                ON CONFLICT (review_id) DO NOTHING
                RETURNING id
                """)
                .bind("id", candidate.packageId())
                .bind("reviewId", review.getId())
                .bind("trajectoryId", trajectory.trajectoryId())
                .bind("schemaVersion", SCHEMA_VERSION)
                .bind("provenance", evidence.provenance().name())
                .bind("integrityStatus", candidate.integrityStatus())
                .bind("completenessStatus", candidate.completenessStatus())
                .bind("productionEligible", candidate.productionEligible())
                .bind("snapshotJson", candidate.snapshotJson())
                .bind("snapshotHash", candidate.snapshotHash())
                .bind("itemSetHash", candidate.itemSetHash())
                .bind("createdAt", candidate.createdAt())
                .map((row, metadata) -> row.get("id", UUID.class))
                .one()
                .flatMap(insertedId -> Flux.fromIterable(candidate.items())
                        .concatMap(item -> insertItem(insertedId, item))
                        .then(bindReview(claim, insertedId, candidate.snapshotHash()))
                        .flatMap(bound -> bound
                                ? findByReviewId(review.getId())
                                : Mono.error(new PostRunReviewLeaseLostException(
                                "Post-run evidence binding lost its review lease"))))
                .switchIfEmpty(Mono.defer(() -> findByReviewId(review.getId())
                        .switchIfEmpty(Mono.error(new IllegalStateException(
                                "Concurrent evidence package was not visible"))))));
    }

    private Mono<Void> insertItem(UUID packageId, PostRunEvidenceItem item) {
        DatabaseClient.GenericExecuteSpec spec = databaseClient.sql("""
                INSERT INTO agent_post_run_evidence_items(
                    id, package_id, ordinal_no, item_type, source_ref, source_version,
                    content_hash, integrity_status, trust_level, observed_at, expires_at,
                    payload_json, payload_hash
                ) VALUES (
                    :id, :packageId, :ordinal, :itemType, :sourceRef, :sourceVersion,
                    :contentHash, :integrityStatus, :trustLevel, :observedAt, :expiresAt,
                    :payloadJson, :payloadHash
                )
                """)
                .bind("id", item.id())
                .bind("packageId", packageId)
                .bind("ordinal", item.ordinal())
                .bind("itemType", item.itemType())
                .bind("sourceRef", item.sourceRef())
                .bind("sourceVersion", item.sourceVersion())
                .bind("contentHash", item.contentHash())
                .bind("integrityStatus", item.integrityStatus())
                .bind("trustLevel", item.trustLevel())
                .bind("observedAt", item.observedAt())
                .bind("payloadJson", json(item.payload()))
                .bind("payloadHash", item.payloadHash());
        spec = item.expiresAt() == null
                ? spec.bindNull("expiresAt", Instant.class)
                : spec.bind("expiresAt", item.expiresAt());
        return spec.fetch().rowsUpdated()
                .flatMap(rows -> rows == 1 ? Mono.empty() : Mono.error(new IllegalStateException(
                        "Элемент пакета доказательств не сохранён")));
    }

    private Mono<Boolean> bindReview(PostRunReviewClaim claim, UUID packageId, String snapshotHash) {
        return databaseClient.sql("""
                UPDATE agent_post_run_reviews
                SET evidence_package_id = :packageId,
                    evidence_package_hash = :snapshotHash,
                    updated_at = clock_timestamp(),
                    optimistic_version = optimistic_version + 1
                WHERE id = :reviewId
                  AND generation = :generation
                  AND claim_token = :claimToken
                  AND claimed_by = :workerId
                  AND status = 'RUNNING'
                  AND lease_expires_at > clock_timestamp()
                  AND cancel_requested_at IS NULL
                  AND (evidence_package_id IS NULL OR evidence_package_id = :packageId)
                """)
                .bind("packageId", packageId)
                .bind("snapshotHash", snapshotHash)
                .bind("reviewId", claim.reviewId())
                .bind("generation", claim.generation())
                .bind("claimToken", claim.claimToken())
                .bind("workerId", claim.workerId())
                .fetch().rowsUpdated().map(rows -> rows == 1);
    }

    private Flux<PostRunEvidenceItem> items(UUID packageId) {
        return databaseClient.sql("""
                SELECT id, ordinal_no, item_type, source_ref, source_version,
                       content_hash, integrity_status, trust_level, observed_at,
                       expires_at, payload_json, payload_hash
                FROM agent_post_run_evidence_items
                WHERE package_id = :packageId
                ORDER BY ordinal_no
                """)
                .bind("packageId", packageId)
                .map((row, metadata) -> {
                    try {
                        return new PostRunEvidenceItem(
                                row.get("id", UUID.class),
                                number(row.get("ordinal_no", Integer.class)),
                                row.get("item_type", String.class),
                                row.get("source_ref", String.class),
                                row.get("source_version", String.class),
                                row.get("content_hash", String.class),
                                row.get("integrity_status", String.class),
                                row.get("trust_level", String.class),
                                row.get("observed_at", Instant.class),
                                row.get("expires_at", Instant.class),
                                map(row.get("payload_json", String.class)),
                                row.get("payload_hash", String.class)
                        );
                    } catch (PostRunEvidencePackageVerificationException error) {
                        throw error;
                    } catch (RuntimeException error) {
                        throw new PostRunEvidencePackageVerificationException(
                                "item_row_invalid", "Строка элемента доказательств повреждена");
                    }
                }).all();
    }

    private Candidate candidate(
            PostRunReviewRecord review,
            CompletedRunEvidence trajectory,
            PostRunEvidencePackage evidence,
            PostRunReviewRequest request
    ) {
        Instant now = timeSource.now();
        List<PostRunEvidenceItem> items = new ArrayList<>();
        boolean trajectoryTimeVerified = trajectory.createdAt() != null && !trajectory.createdAt().isAfter(now);
        boolean trajectoryVerified = trajectoryTimeVerified
                && trajectory.integrityVerified()
                && hasValidHash(trajectory.integrityHash())
                && ("VERIFIED".equals(trajectory.integrityStatus())
                || "VERIFIED_NON_PRODUCTION".equals(trajectory.integrityStatus()));
        Instant trajectoryObservedAt = trajectoryTimeVerified ? trajectory.createdAt() : now;
        items.add(item(
                0,
                "TRAJECTORY",
                trajectory.trajectoryId().toString(),
                trajectory.createdAt() == null ? "unknown" : trajectory.createdAt().toString(),
                safeHash(trajectory.integrityHash(), "trajectory:" + trajectory.trajectoryId()),
                trajectoryVerified ? "VERIFIED" : "INVALID",
                "DURABLE_DATABASE",
                trajectoryObservedAt,
                expiresAt(trajectoryObservedAt, null),
                Map.of(
                        "status", text(trajectory.status()),
                        "provenance", text(trajectory.executionProvenance()),
                        "eventCount", trajectory.eventCount(),
                        "containsError", trajectory.containsError()
                )
        ));
        items.add(item(
                1,
                "TRACE_EVENT_SET",
                trajectory.trajectoryId() + "#trace-events",
                SCHEMA_VERSION,
                sha256(json(evidence.traceEvents())),
                trajectoryVerified && !evidence.traceEvents().isEmpty() ? "VERIFIED" : "INCOMPLETE",
                "DERIVED_FROM_TRAJECTORY",
                trajectoryObservedAt,
                expiresAt(trajectoryObservedAt, null),
                Map.of("events", evidence.traceEvents(), "declaredEventCount", evidence.eventCount())
        ));
        ImprovementScope scope = new ImprovementScope(
                review.getTenantId(),
                review.getProjectId(),
                review.getWorkspaceId(),
                review.getSessionId()
        );
        boolean scopeVerified = SCOPE_VERIFIER.verified(review, trajectory, evidence, request);
        Map<String, Object> scopePayload = new LinkedHashMap<>();
        scopePayload.put("tenantId", text(scope.tenantId()));
        scopePayload.put("projectId", text(scope.projectId()));
        scopePayload.put("workspaceId", text(scope.workspaceId()));
        scopePayload.put("sessionId", text(scope.sessionId()));
        scopePayload.put("runtimeModeId", text(evidence.runtimeModeId()));
        scopePayload.put("runtimeModeFingerprint", text(evidence.runtimeModeFingerprint()));
        scopePayload.put("bindingStatus", scopeVerified ? "VERIFIED" : "MISMATCH_OR_MISSING");
        items.add(item(
                2,
                "SCOPE_BINDING",
                trajectory.trajectoryId() + "#scope",
                SCHEMA_VERSION,
                sha256(json(scopePayload)),
                scopeVerified ? "VERIFIED" : "INVALID",
                "DERIVED_FROM_VERIFIED_TRAJECTORY",
                trajectoryObservedAt,
                expiresAt(trajectoryObservedAt, null),
                scopePayload
        ));
        int ordinal = 3;
        for (String ref : evidence.artifactRefs()) {
            ImprovementArtifactEvidence verified = artifactVerifier == null
                    ? new ImprovementArtifactEvidence(ref, "", "", "", "VERIFIER_UNAVAILABLE", null, null, Map.of())
                    : artifactVerifier.verify(ref, scope);
            if (verified == null) {
                verified = new ImprovementArtifactEvidence(
                        ref, "", "", "", "VERIFIER_RETURNED_EMPTY", null, null, Map.of());
            }
            boolean artifactTimeVerified = verified.createdAt() != null && !verified.createdAt().isAfter(now);
            boolean artifactVerified = artifactTimeVerified && verified.verified();
            Instant artifactObservedAt = artifactTimeVerified ? verified.createdAt() : now;
            Map<String, Object> payload = new LinkedHashMap<>();
            payload.put("artifactId", verified.artifactId());
            payload.put("kind", verified.kind());
            payload.put("schemaVersion", verified.schemaVersion());
            payload.put("verificationStatus", verified.verificationStatus());
            payload.put("metadata", verified.metadata());
            items.add(item(
                    ordinal++,
                    "ARTIFACT",
                    text(ref),
                    text(verified.schemaVersion()).isBlank() ? "unknown" : verified.schemaVersion(),
                    safeHash(verified.contentHash(), "unresolved-artifact:" + ref + ":" + verified.verificationStatus()),
                    artifactVerified ? "VERIFIED" : "UNRESOLVED",
                    "RUNTIME_ARTIFACT_STORE",
                    artifactObservedAt,
                    artifactVerified
                            ? expiresAt(artifactObservedAt, verified.expiresAt())
                            : expiresAt(artifactObservedAt, null),
                    payload
            ));
        }
        boolean allItemsVerified = items.stream().allMatch(item -> item.verifiedAt(now));
        boolean complete = trajectoryVerified
                && evidence.eventCount() > 0
                && !evidence.traceEvents().isEmpty()
                && evidence.eventCount() == evidence.traceEvents().size()
                && evidence.traceEvents().stream().allMatch(this::hasText)
                && hasText(evidence.runtimeModeId())
                && hasText(evidence.runtimeModeFingerprint())
                && scopeVerified
                && allItemsVerified;
        String integrity = allItemsVerified ? "VERIFIED" : "INVALID";
        String completeness = complete ? "COMPLETE" : "INCOMPLETE";
        boolean eligible = evidence.provenance() == PostRunEvidenceProvenance.REAL
                && "VERIFIED".equals(integrity)
                && "COMPLETE".equals(completeness);
        String snapshotJson = json(evidence);
        return new Candidate(
                idSource.next("post-run-evidence-package"),
                now,
                snapshotJson,
                sha256(snapshotJson),
                itemSetHash(items),
                items,
                integrity,
                completeness,
                eligible
        );
    }

    private PostRunEvidenceItem item(
            int ordinal,
            String type,
            String sourceRef,
            String sourceVersion,
            String contentHash,
            String integrity,
            String trust,
            Instant observedAt,
            Instant expiresAt,
            Map<String, Object> payload
    ) {
        String payloadJson = json(payload);
        Instant normalizedObservedAt = observedAt.truncatedTo(java.time.temporal.ChronoUnit.MICROS);
        Instant normalizedExpiresAt = expiresAt == null
                ? null
                : expiresAt.truncatedTo(java.time.temporal.ChronoUnit.MICROS);
        return new PostRunEvidenceItem(
                idSource.next("post-run-evidence-item"),
                ordinal,
                type,
                sourceRef,
                sourceVersion,
                contentHash,
                integrity,
                trust,
                normalizedObservedAt,
                normalizedExpiresAt,
                payload,
                sha256(payloadJson)
        );
    }

    FrozenPostRunEvidencePackage restore(StoredPackage stored, List<PostRunEvidenceItem> items) {
        verifyStoredHeader(stored);
        // Preserve malformed null entries until structural verification so corruption is
        // reported through the evidence verification contract instead of leaking an NPE
        // from List.copyOf.
        List<PostRunEvidenceItem> safeItems = items == null ? List.of() : new ArrayList<>(items);
        verifyItemStructure(stored, safeItems);
        if (!sha256(stored.snapshotJson()).equals(stored.snapshotHash())) {
            throw invalid("snapshot_hash_mismatch", "Контрольная сумма пакета доказательств не совпадает");
        }
        for (PostRunEvidenceItem item : safeItems) {
            if (!sha256(json(item.payload())).equals(item.payloadHash())) {
                throw invalid("item_payload_hash_mismatch",
                        "Контрольная сумма элемента доказательств не совпадает");
            }
        }
        if (!itemSetHash(safeItems).equals(stored.itemSetHash())) {
            throw invalid("item_set_hash_mismatch", "Состав пакета доказательств был изменён");
        }
        PostRunEvidencePackage evidence;
        try {
            evidence = canonicalMapper.readValue(stored.snapshotJson(), PostRunEvidencePackage.class);
        } catch (JsonProcessingException error) {
            throw new PostRunEvidencePackageVerificationException(
                    "snapshot_json_invalid", "Снимок пакета доказательств повреждён");
        }
        verifySnapshotBinding(stored, safeItems, evidence);
        Instant now = timeSource.now();
        boolean usable = stored.productionEligible()
                && safeItems.stream().allMatch(item -> item.verifiedAt(now));
        return new FrozenPostRunEvidencePackage(
                stored.id(), stored.reviewId(), stored.trajectoryId(), stored.schemaVersion(),
                stored.provenance(), stored.integrityStatus(), stored.completenessStatus(),
                stored.productionEligible(), stored.snapshotHash(), stored.itemSetHash(),
                stored.createdAt(), safeItems, evidence, usable
        );
    }

    private void verifyStoredHeader(StoredPackage stored) {
        if (stored == null || stored.id() == null || stored.reviewId() == null || stored.trajectoryId() == null
                || stored.createdAt() == null) {
            throw invalid("package_header_incomplete", "Заголовок пакета доказательств неполон");
        }
        if (!hasText(stored.provenance()) || !hasText(stored.integrityStatus())
                || !hasText(stored.completenessStatus()) || !hasText(stored.snapshotJson())) {
            throw invalid("package_header_incomplete", "Заголовок пакета доказательств неполон");
        }
        if (!SCHEMA_VERSION.equals(stored.schemaVersion())) {
            throw invalid("package_schema_mismatch", "Версия пакета доказательств не поддерживается");
        }
        if (!hasValidHash(stored.snapshotHash()) || !hasValidHash(stored.itemSetHash())) {
            throw invalid("package_hash_invalid", "Заголовок пакета содержит неверную контрольную сумму");
        }
    }

    private void verifyItemStructure(StoredPackage stored, List<PostRunEvidenceItem> items) {
        if (items.size() < 3) {
            throw invalid("required_items_missing", "В пакете нет обязательных элементов доказательств");
        }
        HashSet<UUID> ids = new HashSet<>();
        for (int index = 0; index < items.size(); index++) {
            PostRunEvidenceItem item = items.get(index);
            if (item == null || item.ordinal() != index || !ids.add(item.id())) {
                throw invalid("item_sequence_invalid", "Порядок или идентичность элементов пакета нарушены");
            }
            String expectedType = switch (index) {
                case 0 -> "TRAJECTORY";
                case 1 -> "TRACE_EVENT_SET";
                case 2 -> "SCOPE_BINDING";
                default -> "ARTIFACT";
            };
            if (!expectedType.equals(item.itemType())) {
                throw invalid("item_type_invalid", "Состав обязательных элементов пакета нарушен");
            }
        }
        if (!stored.trajectoryId().toString().equals(items.getFirst().sourceRef())) {
            throw invalid("trajectory_item_mismatch", "Элемент траектории относится к другому запуску");
        }
    }

    private void verifySnapshotBinding(
            StoredPackage stored,
            List<PostRunEvidenceItem> items,
            PostRunEvidencePackage evidence
    ) {
        if (evidence == null || !stored.trajectoryId().equals(evidence.trajectoryId())) {
            throw invalid("snapshot_trajectory_mismatch", "Снимок относится к другой траектории");
        }
        if (!stored.provenance().equals(evidence.provenance().name())) {
            throw invalid("snapshot_provenance_mismatch", "Происхождение снимка не совпадает с заголовком");
        }
        verifyCoreItemBindings(stored, items, evidence);
        boolean structurallyVerified = items.stream().allMatch(item -> item.verifiedAt(stored.createdAt()));
        boolean traceComplete = evidence.eventCount() > 0
                && evidence.eventCount() == evidence.traceEvents().size()
                && evidence.traceEvents().stream().allMatch(this::hasText);
        boolean complete = structurallyVerified
                && traceComplete
                && hasText(evidence.runtimeModeId())
                && hasText(evidence.runtimeModeFingerprint());
        String expectedIntegrity = structurallyVerified ? "VERIFIED" : "INVALID";
        String expectedCompleteness = complete ? "COMPLETE" : "INCOMPLETE";
        boolean expectedEligible = evidence.provenance() == PostRunEvidenceProvenance.REAL
                && "VERIFIED".equals(expectedIntegrity)
                && "COMPLETE".equals(expectedCompleteness);
        if (!expectedIntegrity.equals(stored.integrityStatus())
                || !expectedCompleteness.equals(stored.completenessStatus())
                || expectedEligible != stored.productionEligible()) {
            throw invalid("package_status_mismatch",
                    "Статусы пакета не соответствуют его неизменяемому содержимому");
        }
    }

    private void verifyCoreItemBindings(
            StoredPackage stored,
            List<PostRunEvidenceItem> items,
            PostRunEvidencePackage evidence
    ) {
        PostRunEvidenceItem trajectoryItem = items.get(0);
        PostRunEvidenceItem traceItem = items.get(1);
        PostRunEvidenceItem scopeItem = items.get(2);
        if (!(stored.trajectoryId() + "#trace-events").equals(traceItem.sourceRef())
                || !(stored.trajectoryId() + "#scope").equals(scopeItem.sourceRef())) {
            throw invalid("core_item_source_mismatch", "Обязательный элемент относится к другому запуску");
        }
        Map<String, Object> trajectoryPayload = trajectoryItem.payload();
        Object containsError = trajectoryPayload.get("containsError");
        if (!text(evidence.status()).equals(text(String.valueOf(trajectoryPayload.get("status"))))
                || !evidence.provenance().name().equals(String.valueOf(trajectoryPayload.get("provenance")))
                || numberValue(trajectoryPayload.get("eventCount")) != evidence.eventCount()
                || !(containsError instanceof Boolean)
                || booleanValue(containsError) != evidence.containsError()) {
            throw invalid("trajectory_item_snapshot_mismatch",
                    "Элемент траектории не соответствует снимку пакета");
        }
        Map<String, Object> tracePayload = traceItem.payload();
        if (numberValue(tracePayload.get("declaredEventCount")) != evidence.eventCount()
                || !evidence.traceEvents().equals(stringValues(tracePayload.get("events")))) {
            throw invalid("trace_item_snapshot_mismatch",
                    "Набор событий не соответствует снимку пакета");
        }
        if (!"VERIFIED".equals(String.valueOf(scopeItem.payload().get("bindingStatus")))) {
            throw invalid("scope_binding_not_verified", "Область действия пакета не подтверждена");
        }
        if (!text(evidence.runtimeModeId()).equals(payloadText(scopeItem.payload().get("runtimeModeId")))
                || !text(evidence.runtimeModeFingerprint()).equals(
                payloadText(scopeItem.payload().get("runtimeModeFingerprint")))) {
            throw invalid("scope_mode_snapshot_mismatch",
                    "Режим области действия не соответствует снимку пакета");
        }
    }

    String itemSetHash(List<PostRunEvidenceItem> items) {
        StringBuilder value = new StringBuilder();
        for (PostRunEvidenceItem item : items) {
            value.append(item.ordinal()).append('\u0000')
                    .append(item.itemType()).append('\u0000')
                    .append(item.sourceRef()).append('\u0000')
                    .append(item.sourceVersion()).append('\u0000')
                    .append(item.contentHash()).append('\u0000')
                    .append(item.integrityStatus()).append('\u0000')
                    .append(item.trustLevel()).append('\u0000')
                    .append(item.observedAt()).append('\u0000')
                    .append(item.expiresAt()).append('\u0000')
                    .append(item.payloadHash()).append('\n');
        }
        return sha256(value.toString());
    }

    String json(Object value) {
        try {
            return canonicalMapper.writeValueAsString(value == null ? Map.of() : value);
        } catch (JsonProcessingException error) {
            throw new PostRunEvidencePackageVerificationException(
                    "evidence_json_serialization_failed", "Пакет доказательств не сериализован");
        }
    }

    private Map<String, Object> map(String json) {
        try {
            return json == null || json.isBlank() ? Map.of() : canonicalMapper.readValue(json, MAP);
        } catch (JsonProcessingException error) {
            throw new PostRunEvidencePackageVerificationException(
                    "item_payload_json_invalid", "Элемент пакета доказательств повреждён");
        }
    }

    private String safeHash(String value, String fallback) {
        return value != null && value.matches("[0-9a-f]{64}") ? value : sha256(fallback);
    }

    String sha256(String value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest((value == null ? "" : value).getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException("SHA-256 недоступен", impossible);
        }
    }

    private int number(Integer value) {
        return value == null ? 0 : value;
    }

    private int numberValue(Object value) {
        return value instanceof Number number ? number.intValue() : Integer.MIN_VALUE;
    }

    private boolean booleanValue(Object value) {
        return value instanceof Boolean flag && flag;
    }

    private List<String> stringValues(Object value) {
        if (!(value instanceof Iterable<?> iterable)) {
            return List.of();
        }
        List<String> values = new ArrayList<>();
        iterable.forEach(item -> values.add(String.valueOf(item)));
        return List.copyOf(values);
    }

    private boolean hasText(String value) {
        return value != null && !value.isBlank();
    }

    private String text(String value) {
        return value == null ? "" : value.trim();
    }

    private String payloadText(Object value) {
        return value == null ? "" : String.valueOf(value).trim();
    }

    private boolean sameId(UUID left, UUID right) {
        return left != null && left.equals(right);
    }

    private boolean hasValidHash(String value) {
        return value != null && value.matches("[0-9a-f]{64}");
    }

    private Instant expiresAt(Instant observedAt, Instant sourceExpiry) {
        Instant maximum = observedAt.plus(evidenceMaxAge);
        return sourceExpiry == null || sourceExpiry.isAfter(maximum) ? maximum : sourceExpiry;
    }

    private PostRunEvidencePackageVerificationException invalid(String reasonCode, String message) {
        return new PostRunEvidencePackageVerificationException(reasonCode, message);
    }

    record StoredPackage(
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
    }

    private record Candidate(
            UUID packageId,
            Instant createdAt,
            String snapshotJson,
            String snapshotHash,
            String itemSetHash,
            List<PostRunEvidenceItem> items,
            String integrityStatus,
            String completenessStatus,
            boolean productionEligible
    ) {
    }
}
