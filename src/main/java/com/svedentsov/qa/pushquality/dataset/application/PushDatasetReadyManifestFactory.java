package com.svedentsov.qa.pushquality.dataset.application;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetReadinessPolicy;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetReadinessPolicy.DatasetPurpose;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetReadinessPolicy.ItemLifecycle;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetReadinessPolicy.ItemState;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetReadinessPolicy.ReadinessReport;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetReadinessPolicy.ReviewPolicy;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetSubjectContracts.SchemaReference;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushEvaluatorQualityCanonicalizer;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;
import java.util.UUID;

/**
 * Builds the sole P1 ready-manifest envelope. It only accepts temporal facts,
 * IDs and hashes and deliberately has no input/oracle/raw-trace field.
 */
@Component
public final class PushDatasetReadyManifestFactory {

    public static final String CONTRACT_VERSION =
        "push-dataset-ready-manifest-v1";
    public static final String HASH_ALGORITHM = "SHA-256";

    private final PushEvaluatorQualityCanonicalizer canonicalizer;

    public PushDatasetReadyManifestFactory(ObjectMapper mapper) {
        this.canonicalizer = new PushEvaluatorQualityCanonicalizer(
            Objects.requireNonNull(mapper, "mapper")
        );
    }

    public ReadyManifest prepare(PublishRequest request) {
        Objects.requireNonNull(request, "request");
        ReadinessReport readiness = PushDatasetReadinessPolicy.preflight(
            request.purpose(),
            request.reviewPolicy(),
            request.items()
        );
        if (!readiness.ready()) {
            throw new IllegalStateException("PUSH_DATASET_NOT_READY");
        }

        List<ManifestItem> items = orderedActiveItems(request.items());
        Map<String, Integer> aggregateCounts = new TreeMap<>(
            request.aggregateCounts()
        );
        aggregateCounts.put("activeItems", readiness.activeItemCount());
        aggregateCounts.put("finalItems", readiness.finalItemCount());
        aggregateCounts.put("manifestItems", items.size());

        Map<String, Object> envelope = envelope(
            request,
            items,
            Map.copyOf(aggregateCounts)
        );
        return new ReadyManifest(
            request.manifestId(),
            request.projectId(),
            request.datasetId(),
            request.datasetVersionId(),
            request.revision(),
            request.purpose(),
            request.subjectType(),
            request.adapterVersion(),
            request.inputSchema(),
            request.expectedOutputSchema(),
            request.oracleSchema(),
            request.metricSet(),
            request.reviewPolicyVersion(),
            request.coveragePolicyVersion(),
            request.heldOutBinding(),
            Map.copyOf(aggregateCounts),
            request.coverageSummary(),
            canonicalizer.sha256(envelope),
            items,
            request.publishedBy(),
            request.publishedAt()
        );
    }

    private static List<ManifestItem> orderedActiveItems(
        List<ItemState> itemStates
    ) {
        List<ItemState> active = itemStates.stream()
            .filter(item -> item.lifecycle() == ItemLifecycle.ACTIVE)
            .sorted(Comparator.comparing(item -> item.itemId().toString()))
            .toList();
        List<ManifestItem> result = new ArrayList<>();
        int ordinal = 1;
        for (ItemState item : active) {
            if (!item.isFinal()) {
                throw new IllegalStateException("PUSH_DATASET_NOT_READY");
            }
            result.add(new ManifestItem(
                ordinal++,
                item.itemId(),
                item.itemVersionId(),
                item.itemRevision(),
                item.inputSha256(),
                item.oracleSha256(),
                item.labelStatus().name(),
                item.coverageSliceFingerprint()
            ));
        }
        return List.copyOf(result);
    }

    private static Map<String, Object> envelope(
        PublishRequest request,
        List<ManifestItem> items,
        Map<String, Integer> aggregateCounts
    ) {
        Map<String, Object> envelope = new LinkedHashMap<>();
        envelope.put("manifestContractVersion", CONTRACT_VERSION);
        envelope.put(
            "canonicalizerVersion",
            PushEvaluatorQualityCanonicalizer.VERSION
        );
        envelope.put("datasetId", request.datasetId().toString());
        envelope.put("revisionNumber", request.revision());
        envelope.put("purpose", request.purpose().name());
        envelope.put("subjectType", request.subjectType());
        envelope.put("adapterVersion", request.adapterVersion());
        envelope.put("inputSchema", schema(request.inputSchema()));
        envelope.put(
            "expectedOutputSchema",
            schema(request.expectedOutputSchema())
        );
        envelope.put("oracleSchema", schema(request.oracleSchema()));
        envelope.put("metricSet", schema(request.metricSet()));
        envelope.put("reviewPolicyVersion", request.reviewPolicyVersion());
        envelope.put("coveragePolicyVersion", request.coveragePolicyVersion());
        envelope.put("aggregateCounts", aggregateCounts);
        envelope.put("coverageSummary", request.coverageSummary());
        if (request.purpose() == DatasetPurpose.HELD_OUT) {
            HeldOutBinding heldOut = request.heldOutBinding();
            envelope.put("targetEvaluatorCode", heldOut.targetEvaluatorCode());
            envelope.put(
                "anchorEvaluatorVersionId",
                heldOut.anchorEvaluatorVersionId().toString()
            );
            envelope.put(
                "compatibilityMetadata",
                heldOut.compatibilityMetadata()
            );
            envelope.put(
                "pinnedReferenceCoordinates",
                heldOut.pinnedReferenceCoordinates()
            );
        }
        envelope.put("items", items.stream().map(ManifestItem::envelope).toList());
        return Map.copyOf(envelope);
    }

    private static Map<String, Object> schema(SchemaReference value) {
        return Map.of(
            "id", value.schemaId(),
            "version", value.version(),
            "fingerprint", value.fingerprint()
        );
    }

    public record PublishRequest(
        UUID manifestId,
        UUID projectId,
        UUID datasetId,
        UUID datasetVersionId,
        long revision,
        DatasetPurpose purpose,
        String subjectType,
        int adapterVersion,
        SchemaReference inputSchema,
        SchemaReference expectedOutputSchema,
        SchemaReference oracleSchema,
        SchemaReference metricSet,
        String reviewPolicyVersion,
        String coveragePolicyVersion,
        HeldOutBinding heldOutBinding,
        Map<String, Integer> aggregateCounts,
        Map<String, Integer> coverageSummary,
        ReviewPolicy reviewPolicy,
        List<ItemState> items,
        String publishedBy,
        Instant publishedAt
    ) {
        public PublishRequest {
            Objects.requireNonNull(manifestId, "manifestId");
            Objects.requireNonNull(projectId, "projectId");
            Objects.requireNonNull(datasetId, "datasetId");
            Objects.requireNonNull(datasetVersionId, "datasetVersionId");
            if (revision < 1 || adapterVersion < 1) {
                throw new IllegalArgumentException(
                    "PUSH_DATASET_READY_MANIFEST_COORDINATES_INVALID"
                );
            }
            Objects.requireNonNull(purpose, "purpose");
            text(subjectType, "subjectType");
            Objects.requireNonNull(inputSchema, "inputSchema");
            Objects.requireNonNull(expectedOutputSchema, "expectedOutputSchema");
            Objects.requireNonNull(oracleSchema, "oracleSchema");
            Objects.requireNonNull(metricSet, "metricSet");
            text(reviewPolicyVersion, "reviewPolicyVersion");
            text(coveragePolicyVersion, "coveragePolicyVersion");
            if (purpose == DatasetPurpose.HELD_OUT
                && heldOutBinding == null
                || purpose != DatasetPurpose.HELD_OUT
                    && heldOutBinding != null) {
                throw new IllegalArgumentException(
                    "PUSH_DATASET_READY_MANIFEST_TARGET_INVALID"
                );
            }
            aggregateCounts = counts(aggregateCounts, "aggregateCounts");
            coverageSummary = counts(coverageSummary, "coverageSummary");
            Objects.requireNonNull(reviewPolicy, "reviewPolicy");
            items = List.copyOf(Objects.requireNonNull(items, "items"));
            text(publishedBy, "publishedBy");
            Objects.requireNonNull(publishedAt, "publishedAt");
        }
    }

    public record HeldOutBinding(
        String targetEvaluatorCode,
        UUID anchorEvaluatorVersionId,
        Map<String, String> compatibilityMetadata,
        Map<String, String> pinnedReferenceCoordinates
    ) {
        public HeldOutBinding {
            text(targetEvaluatorCode, "targetEvaluatorCode");
            Objects.requireNonNull(
                anchorEvaluatorVersionId,
                "anchorEvaluatorVersionId"
            );
            compatibilityMetadata = coordinates(
                compatibilityMetadata,
                "compatibilityMetadata"
            );
            pinnedReferenceCoordinates = coordinates(
                pinnedReferenceCoordinates,
                "pinnedReferenceCoordinates"
            );
        }
    }

    public record ReadyManifest(
        UUID manifestId,
        UUID projectId,
        UUID datasetId,
        UUID datasetVersionId,
        long revision,
        DatasetPurpose purpose,
        String subjectType,
        int adapterVersion,
        SchemaReference inputSchema,
        SchemaReference expectedOutputSchema,
        SchemaReference oracleSchema,
        SchemaReference metricSet,
        String reviewPolicyVersion,
        String coveragePolicyVersion,
        HeldOutBinding heldOutBinding,
        Map<String, Integer> aggregateCounts,
        Map<String, Integer> coverageSummary,
        String manifestSha256,
        List<ManifestItem> items,
        String publishedBy,
        Instant publishedAt
    ) {
        public ReadyManifest {
            Objects.requireNonNull(manifestId, "manifestId");
            Objects.requireNonNull(projectId, "projectId");
            Objects.requireNonNull(datasetId, "datasetId");
            Objects.requireNonNull(datasetVersionId, "datasetVersionId");
            Objects.requireNonNull(purpose, "purpose");
            if (revision < 1 || adapterVersion < 1) {
                throw new IllegalArgumentException(
                    "PUSH_DATASET_READY_MANIFEST_COORDINATES_INVALID"
                );
            }
            text(subjectType, "subjectType");
            Objects.requireNonNull(inputSchema, "inputSchema");
            Objects.requireNonNull(expectedOutputSchema, "expectedOutputSchema");
            Objects.requireNonNull(oracleSchema, "oracleSchema");
            Objects.requireNonNull(metricSet, "metricSet");
            text(reviewPolicyVersion, "reviewPolicyVersion");
            text(coveragePolicyVersion, "coveragePolicyVersion");
            if (purpose == DatasetPurpose.HELD_OUT
                && heldOutBinding == null
                || purpose != DatasetPurpose.HELD_OUT
                    && heldOutBinding != null) {
                throw new IllegalArgumentException(
                    "PUSH_DATASET_READY_MANIFEST_TARGET_INVALID"
                );
            }
            aggregateCounts = counts(aggregateCounts, "aggregateCounts");
            coverageSummary = counts(coverageSummary, "coverageSummary");
            hash(manifestSha256, "manifestSha256");
            items = List.copyOf(Objects.requireNonNull(items, "items"));
            if (!items.stream().map(ManifestItem::ordinal)
                .sorted()
                .toList()
                .equals(java.util.stream.IntStream.rangeClosed(
                    1,
                    items.size()
                ).boxed().toList())) {
                throw new IllegalArgumentException(
                    "PUSH_DATASET_READY_MANIFEST_ORDER_INVALID"
                );
            }
            if (!items.equals(items.stream()
                .sorted(Comparator.comparing(
                    item -> item.itemId().toString()
                ))
                .toList())) {
                throw new IllegalArgumentException(
                    "PUSH_DATASET_READY_MANIFEST_CANONICAL_ORDER_INVALID"
                );
            }
            text(publishedBy, "publishedBy");
            Objects.requireNonNull(publishedAt, "publishedAt");
        }

        public ReadyManifest withManifestId(UUID replacementId) {
            return new ReadyManifest(
                replacementId,
                projectId,
                datasetId,
                datasetVersionId,
                revision,
                purpose,
                subjectType,
                adapterVersion,
                inputSchema,
                expectedOutputSchema,
                oracleSchema,
                metricSet,
                reviewPolicyVersion,
                coveragePolicyVersion,
                heldOutBinding,
                aggregateCounts,
                coverageSummary,
                manifestSha256,
                items,
                publishedBy,
                publishedAt
            );
        }
    }

    public record ManifestItem(
        int ordinal,
        UUID itemId,
        UUID itemVersionId,
        long itemRevision,
        String inputSha256,
        String oracleSha256,
        String finalLabelStatus,
        String coverageSliceFingerprint
    ) {
        public ManifestItem {
            if (ordinal < 1 || itemRevision < 1) {
                throw new IllegalArgumentException(
                    "PUSH_DATASET_READY_MANIFEST_ITEM_COORDINATES_INVALID"
                );
            }
            Objects.requireNonNull(itemId, "itemId");
            Objects.requireNonNull(itemVersionId, "itemVersionId");
            hash(inputSha256, "inputSha256");
            hash(oracleSha256, "oracleSha256");
            if (!"REVIEWED".equals(finalLabelStatus)
                && !"ADJUDICATED".equals(finalLabelStatus)) {
                throw new IllegalArgumentException(
                    "PUSH_DATASET_READY_MANIFEST_LABEL_INVALID"
                );
            }
            hash(coverageSliceFingerprint, "coverageSliceFingerprint");
        }

        private Map<String, Object> envelope() {
            return Map.of(
                "ordinal", ordinal,
                "itemId", itemId.toString(),
                "itemRevision", itemRevision,
                "inputSha256", inputSha256,
                "oracleSha256", oracleSha256,
                "finalLabelStatus", finalLabelStatus,
                "coverageSliceFingerprint", coverageSliceFingerprint
            );
        }
    }

    private static Map<String, Integer> counts(
        Map<String, Integer> source,
        String field
    ) {
        Map<String, Integer> result = new TreeMap<>();
        for (Map.Entry<String, Integer> entry : Objects.requireNonNull(
            source,
            field
        ).entrySet()) {
            text(entry.getKey(), field + ".key");
            if (entry.getValue() == null || entry.getValue() < 0) {
                throw new IllegalArgumentException(
                    "PUSH_DATASET_READY_MANIFEST_COUNT_INVALID"
                );
            }
            result.put(entry.getKey(), entry.getValue());
        }
        return Map.copyOf(result);
    }

    private static Map<String, String> coordinates(
        Map<String, String> source,
        String field
    ) {
        Map<String, String> result = new TreeMap<>();
        for (Map.Entry<String, String> entry : Objects.requireNonNull(
            source,
            field
        ).entrySet()) {
            text(entry.getKey(), field + ".key");
            text(entry.getValue(), field + "." + entry.getKey());
            if (entry.getValue().length() > 255) {
                throw new IllegalArgumentException(
                    "PUSH_DATASET_READY_MANIFEST_COORDINATE_INVALID"
                );
            }
            result.put(entry.getKey(), entry.getValue());
        }
        return Map.copyOf(result);
    }

    private static void text(String value, String field) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(
                "PUSH_DATASET_READY_MANIFEST_" + field + "_INVALID"
            );
        }
    }

    private static void hash(String value, String field) {
        if (value == null || !value.matches("[0-9a-f]{64}")) {
            throw new IllegalArgumentException(
                "PUSH_DATASET_READY_MANIFEST_" + field + "_INVALID"
            );
        }
    }
}
