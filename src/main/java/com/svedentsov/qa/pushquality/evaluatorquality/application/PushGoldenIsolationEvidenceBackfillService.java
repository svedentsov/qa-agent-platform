package com.svedentsov.qa.pushquality.evaluatorquality.application;

import com.fasterxml.jackson.annotation.JsonAnySetter;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.iam.security.PermissionDecisionService;
import com.svedentsov.qa.pushquality.application.PushProjectScopeAuthorizer;
import com.svedentsov.qa.pushquality.application.PushQualityFailure;
import com.svedentsov.qa.pushquality.application.port.identity.PushActor;
import com.svedentsov.qa.pushquality.domain.PushIngestionContracts.NormalizedContent;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.nio.charset.StandardCharsets;
import java.util.*;

import static com.svedentsov.qa.iam.domain.IamPermissionCatalog.PUSH_QUALITY_GOLDEN_CURATE;
import static com.svedentsov.qa.pushquality.application.PushQualityFailure.FailureKind.*;

/**
 * Accepts original four-field content only long enough to verify and derive metadata. Never restores raw artifacts.
 */
@Service
public final class PushGoldenIsolationEvidenceBackfillService {
    public static final int MAX_BATCH_SIZE = 100;
    public static final int MAX_CONTENT_BYTES = 10_485_760;
    private final PushProjectScopeAuthorizer projects;
    private final PermissionDecisionService permissions;
    private final PushGoldenDatasetPort datasets;
    private final PushGoldenIsolationEvidencePort evidence;
    private final PushEvaluatorQualityCanonicalizer canonicalizer;

    public PushGoldenIsolationEvidenceBackfillService(PushProjectScopeAuthorizer projects, PermissionDecisionService permissions,
                                                      PushGoldenDatasetPort datasets, PushGoldenIsolationEvidencePort evidence, ObjectMapper mapper) {
        this.projects = projects;
        this.permissions = permissions;
        this.datasets = datasets;
        this.evidence = evidence;
        this.canonicalizer = new PushEvaluatorQualityCanonicalizer(mapper);
    }

    public record Item(String expectedHistoricalFullHash, String title, String description,
                       String insightTitle, String insightDescription) {
        @JsonAnySetter
        public void rejectUnknown(String name, Object value) {
            throw invalid("GOLDEN_ISOLATION_CLIENT_PROOF_FIELDS_FORBIDDEN");
        }

        @Override
        public String toString() {
            return "GoldenIsolationBackfillItem[REDACTED_CONTENT]";
        }
    }

    public record Request(List<Item> items) {
        @JsonAnySetter
        public void rejectUnknown(String name, Object value) {
            throw invalid("GOLDEN_ISOLATION_CLIENT_PROOF_FIELDS_FORBIDDEN");
        }

        @Override
        public String toString() {
            return "GoldenIsolationBackfillRequest[REDACTED_CONTENT]";
        }
    }

    public record CoveragePage(UUID projectId, UUID goldenDatasetId, String retentionKind,
                               String algorithmBundleVersion, List<PushGoldenIsolationEvidencePort.Coverage> references,
                               String nextAfterHash) {
        public CoveragePage {
            references = List.copyOf(references);
        }
    }

    public Mono<PushGoldenIsolationEvidencePort.BackfillReceipt> backfill(UUID projectId, UUID datasetId,
                                                                          String idempotencyKey, UUID correlationId, Request request) {
        return authorize(projectId).flatMap(identity -> Mono.defer(() -> {
            UUID actor;
            try {
                actor = UUID.fromString(identity.userId());
            } catch (IllegalArgumentException | NullPointerException invalid) {
                return Mono.error(new PushQualityFailure(PushQualityFailure.FailureKind.UNAUTHORIZED, "GOLDEN_ISOLATION_ACTOR_ID_REQUIRED"));
            }
            if (idempotencyKey == null || idempotencyKey.length() < 16 || idempotencyKey.length() > 200
                || !idempotencyKey.matches("[A-Za-z0-9._:-]+")) {
                return Mono.error(invalid("GOLDEN_ISOLATION_IDEMPOTENCY_KEY_INVALID"));
            }
            var prepared = prepare(projectId, request);
            String fingerprint = canonicalizer.sha256(Map.of("projectId", projectId, "goldenDatasetId", datasetId,
                "actorUserId", actor, "algorithmBundleVersion", PushGoldenIsolationEvidenceBuilder.ALGORITHM_BUNDLE_VERSION,
                "items", request.items()));
            return dataset(projectId, datasetId).flatMap(dataset -> {
                if (dataset.sourceCutoffAt() == null) {
                    return Mono.error(new PushQualityFailure(CONFLICT, "GOLDEN_ISOLATION_REGISTRY_FREEZE_REQUIRED"));
                }
                return evidence.storeBackfill(new PushGoldenIsolationEvidencePort.BackfillCommand(projectId, datasetId,
                    dataset.sourceCutoffAt(), PushEvaluatorQualityPolicyService.sha256Text(idempotencyKey), fingerprint, prepared,
                    actor, correlationId == null ? UUID.randomUUID() : correlationId));
            });
        }));
    }

    public Mono<CoveragePage> coverage(UUID projectId, UUID datasetId, String afterHash, int limit) {
        return authorize(projectId).then(Mono.defer(() -> {
            if (limit < 1 || limit > 100 || afterHash != null && !afterHash.matches("[0-9a-f]{64}")) {
                return Mono.error(invalid("GOLDEN_ISOLATION_PAGE_INVALID"));
            }
            return dataset(projectId, datasetId).flatMap(dataset -> evidence.coverage(projectId, datasetId,
                    PushGoldenIsolationEvidenceBuilder.ALGORITHM_BUNDLE_VERSION, afterHash, limit + 1).collectList()
                .map(rows -> new CoveragePage(projectId, datasetId, PushGoldenIsolationEvidencePort.RETENTION_KIND,
                    PushGoldenIsolationEvidenceBuilder.ALGORITHM_BUNDLE_VERSION,
                    rows.size() > limit ? rows.subList(0, limit) : rows,
                    rows.size() > limit ? rows.get(limit - 1).historicalFullContentHash() : null)));
        }));
    }

    private Mono<PushActor> authorize(UUID projectId) {
        return projects.requireProjectAccess(projectId)
            .flatMap(identity -> permissions.require(PUSH_QUALITY_GOLDEN_CURATE).thenReturn(identity));
    }

    private Mono<PushGoldenDatasetPort.ImportDataset> dataset(UUID projectId, UUID datasetId) {
        return datasets.findImportDataset(projectId, datasetId)
            .switchIfEmpty(Mono.error(new PushQualityFailure(NOT_FOUND, "GOLDEN_DATASET_NOT_FOUND")));
    }

    private static List<PushGoldenIsolationEvidence> prepare(UUID projectId, Request request) {
        if (request == null || request.items() == null || request.items().isEmpty() || request.items().size() > MAX_BATCH_SIZE) {
            throw invalid("GOLDEN_ISOLATION_BACKFILL_BATCH_INVALID");
        }
        var result = new ArrayList<PushGoldenIsolationEvidence>();
        var hashes = new HashSet<String>();
        long bytes = 0;
        for (var item : request.items()) {
            if (item == null || item.expectedHistoricalFullHash() == null
                || !item.expectedHistoricalFullHash().matches("[0-9a-f]{64}")
                || item.title() == null || item.description() == null
                || !hashes.add(item.expectedHistoricalFullHash())) {
                throw invalid("GOLDEN_ISOLATION_BACKFILL_ITEM_INVALID");
            }
            for (String field : new String[]{item.title(), item.description(), item.insightTitle(), item.insightDescription()}) {
                if (field != null) bytes += field.getBytes(StandardCharsets.UTF_8).length;
            }
            if (bytes > MAX_CONTENT_BYTES) throw invalid("GOLDEN_ISOLATION_BACKFILL_CONTENT_TOO_LARGE");
            PushGoldenIsolationEvidence derived;
            try {
                derived = PushGoldenIsolationEvidenceBuilder.build(projectId,
                    new NormalizedContent(item.title(), item.description(), item.insightTitle(), item.insightDescription()));
            } catch (IllegalArgumentException invalid) {
                throw invalid("GOLDEN_ISOLATION_BACKFILL_CONTENT_INVALID");
            }
            if (!item.expectedHistoricalFullHash().equals(derived.fullContentHash())) {
                throw new PushQualityFailure(CONFLICT, "GOLDEN_ISOLATION_HISTORICAL_HASH_MISMATCH");
            }
            result.add(derived);
        }
        return List.copyOf(result);
    }

    private static PushQualityFailure invalid(String code) {
        return new PushQualityFailure(BAD_REQUEST, code);
    }
}
