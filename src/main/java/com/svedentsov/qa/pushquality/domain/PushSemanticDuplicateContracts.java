package com.svedentsov.qa.pushquality.domain;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

public final class PushSemanticDuplicateContracts {

    public static final String ANALYSIS_VERSION =
            "semantic-cluster-union-v1";
    public static final String EXACT_COSINE_VERSION =
            "exact-cosine-f32-v1";
    public static final int MAX_CONTENTS = 100_000;
    public static final int MAX_CANDIDATE_PAGE_SIZE = 4_096;

    private PushSemanticDuplicateContracts() {
    }

    public record ClusteringProfile(
            String algorithmVersion,
            String candidateIndexVersion,
            String embeddingVersion,
            String thresholdVersion,
            double cosineThreshold,
            int maxCandidatesPerContent
    ) {

        public ClusteringProfile {
            if (!ANALYSIS_VERSION.equals(algorithmVersion)) {
                throw new IllegalArgumentException(
                        "unsupported semantic cluster algorithm"
                );
            }
            candidateIndexVersion = version(
                    candidateIndexVersion,
                    "candidateIndexVersion"
            );
            embeddingVersion = version(
                    embeddingVersion,
                    "embeddingVersion"
            );
            thresholdVersion = version(
                    thresholdVersion,
                    "thresholdVersion"
            );
            if (!Double.isFinite(cosineThreshold)
                    || cosineThreshold < 0.5
                    || cosineThreshold >= 1.0) {
                throw new IllegalArgumentException(
                        "cosineThreshold must be within [0.5, 1.0)"
                );
            }
            if (maxCandidatesPerContent < 1
                    || maxCandidatesPerContent > 128) {
                throw new IllegalArgumentException(
                        "maxCandidatesPerContent must be within [1, 128]"
                );
            }
        }
    }

    public record SemanticRow(
            UUID rowId,
            int rowNumber
    ) {

        public SemanticRow {
            Objects.requireNonNull(rowId, "rowId");
            if (rowNumber < 1 || rowNumber > MAX_CONTENTS) {
                throw new IllegalArgumentException(
                        "semantic row number is out of bounds"
                );
            }
        }
    }

    /**
     * Lightweight clustering input. Embeddings remain behind the neighbour
     * adapter boundary and are bound through {@code indexedInputFingerprint}.
     */
    public record ContentReference(
            String contentHash,
            List<SemanticRow> rows
    ) {

        public ContentReference {
            contentHash = hash(contentHash, "contentHash");
            rows = List.copyOf(rows);
            if (rows.isEmpty()) {
                throw new IllegalArgumentException(
                        "content reference requires at least one row"
                );
            }
            Set<UUID> rowIds = new HashSet<>();
            Set<Integer> rowNumbers = new HashSet<>();
            for (SemanticRow row : rows) {
                if (!rowIds.add(row.rowId())
                        || !rowNumbers.add(row.rowNumber())) {
                    throw new IllegalArgumentException(
                            "content reference rows must be unique"
                    );
                }
            }
            rows = rows.stream()
                    .sorted(Comparator.comparingInt(SemanticRow::rowNumber))
                    .toList();
        }
    }

    public record SemanticDuplicateRequest(
            UUID projectId,
            UUID runId,
            String configFingerprint,
            String indexedInputFingerprint,
            ClusteringProfile profile,
            int candidatePageSize,
            List<ContentReference> contents
    ) {

        public SemanticDuplicateRequest {
            Objects.requireNonNull(projectId, "projectId");
            Objects.requireNonNull(runId, "runId");
            configFingerprint = hash(
                    configFingerprint,
                    "configFingerprint"
            );
            indexedInputFingerprint = hash(
                    indexedInputFingerprint,
                    "indexedInputFingerprint"
            );
            profile = Objects.requireNonNull(profile, "profile");
            if (candidatePageSize < profile.maxCandidatesPerContent()
                    || candidatePageSize > MAX_CANDIDATE_PAGE_SIZE) {
                throw new IllegalArgumentException(
                        "candidatePageSize must be within ["
                                + profile.maxCandidatesPerContent()
                                + ", "
                                + MAX_CANDIDATE_PAGE_SIZE
                                + "]"
                );
            }
            contents = List.copyOf(contents);
            if (contents.isEmpty() || contents.size() > MAX_CONTENTS) {
                throw new IllegalArgumentException(
                        "semantic contents must be within [1, "
                                + MAX_CONTENTS + "]"
                );
            }
            contents = contents.stream()
                    .sorted(Comparator.comparing(
                            ContentReference::contentHash
                    ))
                    .toList();
            validateContents(contents);
        }

        public String neighbourRequestFingerprint() {
            return requestFingerprint(this);
        }
    }

    /**
     * One exact-scored candidate emitted for a source ANN query.
     *
     * <p>The source direction is retained so the reducer can enforce an
     * outgoing top-K budget without incorrectly limiting how often a hub can
     * appear as another source's neighbour.</p>
     */
    public record NeighbourCandidate(
            String sourceContentHash,
            String neighbourContentHash,
            double cosineSimilarity
    ) {

        public NeighbourCandidate {
            sourceContentHash = hash(
                    sourceContentHash,
                    "sourceContentHash"
            );
            neighbourContentHash = hash(
                    neighbourContentHash,
                    "neighbourContentHash"
            );
            if (sourceContentHash.equals(neighbourContentHash)) {
                throw new IllegalArgumentException(
                        "semantic neighbour must reference distinct contents"
                );
            }
            if (!Double.isFinite(cosineSimilarity)
                    || cosineSimilarity < -1.0
                    || cosineSimilarity > 1.0) {
                throw new IllegalArgumentException(
                        "cosine similarity must be within [-1, 1]"
                );
            }
        }

        public String directedKey() {
            return sourceContentHash + ':' + neighbourContentHash;
        }
    }

    /**
     * Immutable provenance declared before candidate pages are consumed.
     */
    public record NeighbourSearchReceipt(
            String candidateIndexVersion,
            String embeddingVersion,
            String similarityVerificationVersion,
            String requestFingerprint,
            String indexedInputFingerprint,
            int indexedContentCount
    ) {

        public NeighbourSearchReceipt {
            candidateIndexVersion = version(
                    candidateIndexVersion,
                    "candidateIndexVersion"
            );
            embeddingVersion = version(
                    embeddingVersion,
                    "embeddingVersion"
            );
            similarityVerificationVersion = version(
                    similarityVerificationVersion,
                    "similarityVerificationVersion"
            );
            requestFingerprint = hash(
                    requestFingerprint,
                    "requestFingerprint"
            );
            indexedInputFingerprint = hash(
                    indexedInputFingerprint,
                    "indexedInputFingerprint"
            );
            if (indexedContentCount < 1
                    || indexedContentCount > MAX_CONTENTS) {
                throw new IllegalArgumentException(
                        "indexedContentCount is out of bounds"
                );
            }
        }
    }

    /**
     * Bounded page of candidates. Completion is represented by completion of
     * the reactive page stream, so empty terminal marker pages are forbidden.
     */
    public record NeighbourCandidatePage(
            long sequence,
            List<NeighbourCandidate> candidates
    ) {

        public NeighbourCandidatePage {
            if (sequence < 0) {
                throw new IllegalArgumentException(
                        "candidate page sequence cannot be negative"
                );
            }
            candidates = List.copyOf(candidates);
            if (candidates.isEmpty()
                    || candidates.size() > MAX_CANDIDATE_PAGE_SIZE) {
                throw new IllegalArgumentException(
                        "candidate page size must be within [1, "
                                + MAX_CANDIDATE_PAGE_SIZE + "]"
                );
            }
        }
    }

    public record SemanticCluster(
            UUID clusterId,
            int clusterSize,
            int uniqueContentCount,
            boolean semanticNearDuplicate,
            List<String> contentHashes,
            List<SemanticRow> rows
    ) {

        public SemanticCluster {
            Objects.requireNonNull(clusterId, "clusterId");
            contentHashes = List.copyOf(contentHashes);
            rows = List.copyOf(rows);
            if (clusterSize < 1
                    || clusterSize != rows.size()
                    || uniqueContentCount != contentHashes.size()
                    || uniqueContentCount < 1
                    || semanticNearDuplicate != (uniqueContentCount > 1)) {
                throw new IllegalArgumentException(
                        "semantic cluster coverage is inconsistent"
                );
            }
        }
    }

    public record RowClusterAssignment(
            UUID rowId,
            int rowNumber,
            UUID clusterId,
            int clusterSize,
            boolean semanticNearDuplicate
    ) {

        public RowClusterAssignment {
            Objects.requireNonNull(rowId, "rowId");
            Objects.requireNonNull(clusterId, "clusterId");
            if (rowNumber < 1 || clusterSize < 1) {
                throw new IllegalArgumentException(
                        "row cluster assignment is invalid"
                );
            }
        }
    }

    public record SemanticDuplicateAnalysis(
            String analysisVersion,
            String candidateIndexVersion,
            String embeddingVersion,
            String thresholdVersion,
            String similarityVerificationVersion,
            String configFingerprint,
            String indexedInputFingerprint,
            String neighbourRequestFingerprint,
            double cosineThreshold,
            int totalRows,
            int uniqueContentCount,
            int clusterCount,
            int semanticClusterCount,
            int nearDuplicateRowCount,
            int topClusterSize,
            double effectiveVariantCount,
            List<SemanticCluster> clusters,
            List<RowClusterAssignment> rowAssignments
    ) {

        public SemanticDuplicateAnalysis {
            if (!ANALYSIS_VERSION.equals(analysisVersion)) {
                throw new IllegalArgumentException(
                        "unsupported semantic cluster analysis"
                );
            }
            candidateIndexVersion = version(
                    candidateIndexVersion,
                    "candidateIndexVersion"
            );
            embeddingVersion = version(
                    embeddingVersion,
                    "embeddingVersion"
            );
            thresholdVersion = version(
                    thresholdVersion,
                    "thresholdVersion"
            );
            similarityVerificationVersion = version(
                    similarityVerificationVersion,
                    "similarityVerificationVersion"
            );
            configFingerprint = hash(
                    configFingerprint,
                    "configFingerprint"
            );
            indexedInputFingerprint = hash(
                    indexedInputFingerprint,
                    "indexedInputFingerprint"
            );
            neighbourRequestFingerprint = hash(
                    neighbourRequestFingerprint,
                    "neighbourRequestFingerprint"
            );
            if (!Double.isFinite(cosineThreshold)
                    || totalRows < 1
                    || uniqueContentCount < 1
                    || clusterCount < 1
                    || semanticClusterCount < 0
                    || nearDuplicateRowCount < 0
                    || topClusterSize < 1
                    || !Double.isFinite(effectiveVariantCount)
                    || effectiveVariantCount < 1.0) {
                throw new IllegalArgumentException(
                        "semantic cluster analysis summary is invalid"
                );
            }
            clusters = List.copyOf(clusters);
            rowAssignments = List.copyOf(rowAssignments);
            if (clusters.size() != clusterCount
                    || rowAssignments.size() != totalRows
                    || clusters.stream()
                    .mapToInt(SemanticCluster::clusterSize)
                    .sum() != totalRows
                    || clusters.stream()
                    .mapToInt(SemanticCluster::uniqueContentCount)
                    .sum() != uniqueContentCount) {
                throw new IllegalArgumentException(
                        "semantic cluster analysis coverage is incomplete"
                );
            }
        }
    }

    public static String requestFingerprint(
            SemanticDuplicateRequest request
    ) {
        Objects.requireNonNull(request, "request");
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            update(digest, ANALYSIS_VERSION);
            update(digest, request.projectId().toString());
            update(digest, request.runId().toString());
            update(digest, request.configFingerprint());
            update(digest, request.indexedInputFingerprint());
            update(digest, request.profile().candidateIndexVersion());
            update(digest, request.profile().embeddingVersion());
            update(digest, request.profile().thresholdVersion());
            digest.update(ByteBuffer.allocate(Double.BYTES)
                    .putDouble(request.profile().cosineThreshold())
                    .array());
            digest.update(ByteBuffer.allocate(Integer.BYTES)
                    .putInt(request.profile().maxCandidatesPerContent())
                    .array());
            digest.update(ByteBuffer.allocate(Integer.BYTES)
                    .putInt(request.candidatePageSize())
                    .array());
            for (ContentReference content : request.contents()) {
                update(digest, content.contentHash());
                for (SemanticRow row : content.rows()) {
                    update(digest, row.rowId().toString());
                    digest.update(ByteBuffer.allocate(Integer.BYTES)
                            .putInt(row.rowNumber())
                            .array());
                }
            }
            return HexFormat.of().formatHex(digest.digest());
        } catch (Exception exception) {
            throw new IllegalStateException(
                    "Could not fingerprint semantic neighbour request",
                    exception
            );
        }
    }

    private static void validateContents(
            List<ContentReference> contents
    ) {
        Set<String> contentHashes = new HashSet<>();
        Set<UUID> rowIds = new HashSet<>();
        Set<Integer> rowNumbers = new HashSet<>();
        int totalRows = 0;
        for (ContentReference content : contents) {
            if (!contentHashes.add(content.contentHash())) {
                throw new IllegalArgumentException(
                        "semantic content hashes must be unique"
                );
            }
            for (SemanticRow row : content.rows()) {
                totalRows++;
                if (!rowIds.add(row.rowId())
                        || !rowNumbers.add(row.rowNumber())) {
                    throw new IllegalArgumentException(
                            "semantic rows must be globally unique"
                    );
                }
            }
        }
        if (totalRows > MAX_CONTENTS) {
            throw new IllegalArgumentException(
                    "semantic row population exceeds " + MAX_CONTENTS
            );
        }
    }

    public static String membersDigest(List<String> hashes) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            List<String> ordered = new ArrayList<>(hashes);
            ordered.sort(String::compareTo);
            for (String value : ordered) {
                update(digest, value);
            }
            return HexFormat.of().formatHex(digest.digest());
        } catch (Exception exception) {
            throw new IllegalStateException(
                    "Could not fingerprint semantic cluster members",
                    exception
            );
        }
    }

    private static void update(MessageDigest digest, String value) {
        byte[] bytes = value.getBytes(StandardCharsets.UTF_8);
        digest.update(ByteBuffer.allocate(Integer.BYTES)
                .putInt(bytes.length)
                .array());
        digest.update(bytes);
    }

    private static String hash(String value, String field) {
        if (value == null || !value.matches("[0-9a-f]{64}")) {
            throw new IllegalArgumentException(
                    field + " must be a lowercase SHA-256 hash"
            );
        }
        return value;
    }

    private static String version(String value, String field) {
        if (value == null
                || !value.matches("[A-Za-z0-9][A-Za-z0-9_.:-]{0,159}")) {
            throw new IllegalArgumentException(
                    field + " must be a bounded version identifier"
            );
        }
        return value;
    }
}
