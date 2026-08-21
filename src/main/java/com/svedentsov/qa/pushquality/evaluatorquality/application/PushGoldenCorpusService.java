package com.svedentsov.qa.pushquality.evaluatorquality.application;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.iam.security.PermissionDecisionService;
import com.svedentsov.qa.pushquality.application.PushProjectScopeAuthorizer;
import com.svedentsov.qa.pushquality.application.PushQualityFailure;
import com.svedentsov.qa.pushquality.application.PushEvaluationPorts.StoredArtifact;
import com.svedentsov.qa.pushquality.application.port.artifact.PushArtifactStorePort;
import com.svedentsov.qa.pushquality.application.port.evaluation.PushCsvParserPort;
import com.svedentsov.qa.pushquality.domain.PushCandidateInputContract;
import com.svedentsov.qa.pushquality.domain.PushContentFingerprints;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.ColumnMapping;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.CsvRow;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.Preflight;
import com.svedentsov.qa.pushquality.domain.PushIngestionContracts.NormalizedContent;
import com.svedentsov.qa.pushquality.domain.PushStableIds;
import com.svedentsov.qa.shared.security.RequestIdentity;
import org.reactivestreams.Publisher;
import org.springframework.core.io.buffer.DataBuffer;
import org.springframework.core.io.buffer.DataBufferLimitException;
import org.springframework.core.io.buffer.DataBufferUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import com.svedentsov.qa.shared.exception.PayloadTooLargeException;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.text.Normalizer;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;

import static com.svedentsov.qa.iam.domain.IamPermissionCatalog.PUSH_QUALITY_EVALUATION_READ;
import static com.svedentsov.qa.iam.domain.IamPermissionCatalog.PUSH_QUALITY_GOLDEN_CURATE;
import static com.svedentsov.qa.pushquality.application.PushQualityFailure.FailureKind.BAD_REQUEST;
import static com.svedentsov.qa.pushquality.application.PushQualityFailure.FailureKind.CONFLICT;
import static com.svedentsov.qa.pushquality.application.PushQualityFailure.FailureKind.NOT_FOUND;
import static com.svedentsov.qa.pushquality.application.PushQualityFailure.FailureKind.UNAUTHORIZED;

/**
 * Protected, oracle-free Golden corpus import and overlap-review workflow.
 * Raw push text is written only to the encrypted artifact store.
 */
@Service
public final class PushGoldenCorpusService {

    static final int MAX_ARTIFACT_BYTES = 10_485_760;
    static final int MAX_NEAR_MATCH_CANDIDATES = 10_000;
    private static final Pattern SAFE_FILENAME = Pattern.compile(
        "[A-Za-z0-9][A-Za-z0-9._-]{0,254}"
    );

    public static final String IMPORT_MANIFEST_VERSION =
        "push-quality-golden-import-manifest-v1";

    public record CorpusRow(
        int ordinal,
        String sourceKey,
        NormalizedContent content,
        List<String> sliceCodes
    ) {
        public CorpusRow {
            sliceCodes = List.copyOf(sliceCodes == null
                ? List.of() : sliceCodes);
        }
    }

    public record ImportArtifact(
        String filename,
        Publisher<DataBuffer> content
    ) {
        public ImportArtifact {
            filename = filename == null ? "" : filename.trim();
            Objects.requireNonNull(content, "content");
        }
    }

    public record CorpusUpload(
        String artifactName,
        String artifactSha256,
        long artifactSizeBytes,
        Instant sourceCreatedAt,
        List<CorpusRow> rows
    ) {
        public CorpusUpload {
            rows = List.copyOf(rows == null ? List.of() : rows);
        }
    }

    private record PreparedRow(
        UUID id,
        int ordinal,
        String sourceKey,
        Instant sourceCreatedAt,
        NormalizedContent content,
        String contentSha256,
        String normalizedSha256,
        List<String> sliceCodes
    ) {
    }

    private record ResolvedReference(
        PushGoldenCorpusPort.OverlapReference reference,
        NormalizedContent content,
        String contentSha256,
        String normalizedSha256
    ) {
    }

    private final PushProjectScopeAuthorizer projects;
    private final PermissionDecisionService permissions;
    private final PushGoldenCorpusPort corpus;
    private final PushArtifactStorePort artifacts;
    private final PushCsvParserPort parser;
    private final ObjectMapper mapper;
    private final PushEvaluatorQualityCanonicalizer canonicalizer;
    private final Clock clock;

    @Autowired
    public PushGoldenCorpusService(
        PushProjectScopeAuthorizer projects,
        PermissionDecisionService permissions,
        PushGoldenCorpusPort corpus,
        PushArtifactStorePort artifacts,
        PushCsvParserPort parser,
        ObjectMapper mapper
    ) {
        this(projects, permissions, corpus, artifacts, parser, mapper,
            Clock.systemUTC());
    }

    PushGoldenCorpusService(
        PushProjectScopeAuthorizer projects,
        PermissionDecisionService permissions,
        PushGoldenCorpusPort corpus,
        PushArtifactStorePort artifacts,
        PushCsvParserPort parser,
        ObjectMapper mapper,
        Clock clock
    ) {
        this.projects = Objects.requireNonNull(projects, "projects");
        this.permissions = Objects.requireNonNull(permissions, "permissions");
        this.corpus = Objects.requireNonNull(corpus, "corpus");
        this.artifacts = Objects.requireNonNull(artifacts, "artifacts");
        this.parser = Objects.requireNonNull(parser, "parser");
        this.mapper = Objects.requireNonNull(mapper, "mapper");
        this.canonicalizer = new PushEvaluatorQualityCanonicalizer(mapper);
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    public Mono<PushGoldenCorpusPort.CorpusImportReceipt> importCorpus(
        UUID projectId,
        UUID programId,
        long expectedProgramRevision,
        Instant sourceCreatedAt,
        ImportArtifact artifact,
        String idempotencyKey,
        UUID correlationId
    ) {
        if (artifact == null) {
            return Mono.error(new PushQualityFailure(
                BAD_REQUEST, "GOLDEN_CORPUS_FILE_REQUIRED"
            ));
        }
        if (sourceCreatedAt == null) {
            return Mono.error(new PushQualityFailure(
                BAD_REQUEST, "GOLDEN_SOURCE_CREATED_AT_REQUIRED"
            ));
        }
        String filename = filename(artifact.filename());
        return projects.requireProjectAccess(projectId)
            .then(permissions.require(PUSH_QUALITY_GOLDEN_CURATE))
            .then(readArtifact(artifact.content()))
            .flatMap(bytes -> parseArtifact(
                filename, bytes, sourceCreatedAt
            ))
            .flatMap(upload -> importCorpus(
                projectId, programId, expectedProgramRevision,
                idempotencyKey, correlationId, upload
            ));
    }

    public Mono<PushGoldenCorpusPort.CorpusImportReceipt> importCorpus(
        UUID projectId,
        UUID programId,
        long expectedProgramRevision,
        String idempotencyKey,
        UUID correlationId,
        CorpusUpload upload
    ) {
        if (expectedProgramRevision < 1) {
            return Mono.error(new PushQualityFailure(
                BAD_REQUEST, "GOLDEN_PROGRAM_REVISION_INVALID"
            ));
        }
        String key = idempotencyKey(idempotencyKey);
        validateUpload(upload);
        return projects.requireProjectAccess(projectId)
            .flatMap(identity -> permissions.require(PUSH_QUALITY_GOLDEN_CURATE)
                .thenReturn(identity))
            .flatMap(identity -> corpus.findImportProgram(projectId, programId)
                .switchIfEmpty(Mono.error(new PushQualityFailure(
                    NOT_FOUND, "GOLDEN_PROGRAM_NOT_FOUND"
                )))
                .flatMap(program -> prepareImport(
                    identity, program, expectedProgramRevision, key,
                    correlationId, upload
                )));
    }

    public Flux<PushGoldenCorpusPort.OverlapCandidate> overlapCandidates(
        UUID projectId,
        UUID programId,
        boolean pendingOnly
    ) {
        return projects.requireProjectAccess(projectId)
            .then(permissions.require(PUSH_QUALITY_EVALUATION_READ))
            .then(corpus.findImportProgram(projectId, programId)
                .switchIfEmpty(Mono.error(new PushQualityFailure(
                    NOT_FOUND, "GOLDEN_PROGRAM_NOT_FOUND"
                ))))
            .thenMany(corpus.listOverlapCandidates(
                projectId, programId, pendingOnly
            ));
    }

    public Mono<PushGoldenCorpusPort.NearMatchDecision> reviewNearMatch(
        UUID projectId,
        UUID programId,
        UUID candidateId,
        long expectedCandidateRevision,
        String decision,
        String rationale,
        String idempotencyKey,
        UUID correlationId
    ) {
        String key = idempotencyKey(idempotencyKey);
        String normalizedDecision = required(decision, "decision", 40);
        if (!Set.of("ACCEPT_NOT_DUPLICATE", "EXCLUDE_DUPLICATE")
            .contains(normalizedDecision)) {
            return Mono.error(new PushQualityFailure(
                BAD_REQUEST, "GOLDEN_NEAR_MATCH_DECISION_INVALID"
            ));
        }
        String normalizedRationale = required(rationale, "rationale", 2000);
        if (normalizedRationale.length() < 10) {
            return Mono.error(new PushQualityFailure(
                BAD_REQUEST, "GOLDEN_NEAR_MATCH_RATIONALE_INVALID"
            ));
        }
        if (expectedCandidateRevision < 1) {
            return Mono.error(new PushQualityFailure(
                BAD_REQUEST, "GOLDEN_NEAR_MATCH_REVISION_INVALID"
            ));
        }
        return projects.requireProjectAccess(projectId)
            .flatMap(identity -> permissions.require(PUSH_QUALITY_GOLDEN_CURATE)
                .thenReturn(identity))
            .flatMap(identity -> corpus.findImportProgram(projectId, programId)
                .switchIfEmpty(Mono.error(new PushQualityFailure(
                    NOT_FOUND, "GOLDEN_PROGRAM_NOT_FOUND"
                )))
                .then(Mono.defer(() -> {
                Instant reviewedAt = clock.instant();
                Map<String, Object> snapshot = new LinkedHashMap<>();
                snapshot.put("schemaVersion",
                    "push-quality-golden-near-match-review-v1");
                snapshot.put("projectId", projectId);
                snapshot.put("programId", programId);
                snapshot.put("candidateId", candidateId);
                snapshot.put("expectedCandidateRevision",
                    expectedCandidateRevision);
                snapshot.put("decision", normalizedDecision);
                snapshot.put("rationale", normalizedRationale);
                snapshot.put("idempotencyKeyHash", sha256(key));
                String fingerprint = canonicalizer.sha256(snapshot);
                UUID reviewId = PushStableIds.forFact(
                    candidateId, "golden-overlap-review", fingerprint
                );
                UUID eventId = PushStableIds.forFact(
                    reviewId, "golden-program-event", "NEAR_MATCH_REVIEWED"
                );
                return corpus.reviewNearMatch(
                    new PushGoldenCorpusPort.ReviewNearMatch(
                        reviewId, eventId, projectId, programId, candidateId,
                        expectedCandidateRevision, normalizedDecision,
                        normalizedRationale, mapper.valueToTree(snapshot),
                        fingerprint, actor(identity),
                        correlationId == null ? UUID.randomUUID()
                            : correlationId,
                        reviewedAt
                    )
                );
            })));
    }

    public Mono<PushGoldenCorpusPort.CorpusAttestation> attestCorpus(
        UUID projectId,
        UUID programId,
        long expectedProgramRevision,
        String targetStatus,
        String reasonCode,
        String rationale,
        JsonNode evidence,
        String idempotencyKey,
        UUID correlationId
    ) {
        if (programId == null || expectedProgramRevision < 1) {
            return Mono.error(new PushQualityFailure(
                BAD_REQUEST, "GOLDEN_PROGRAM_REVISION_INVALID"
            ));
        }
        String status = required(targetStatus, "targetStatus", 24)
            .toUpperCase(java.util.Locale.ROOT);
        if (!Set.of("CLEAN", "CONTAMINATED").contains(status)) {
            return Mono.error(new PushQualityFailure(
                BAD_REQUEST, "GOLDEN_CORPUS_ATTESTATION_STATUS_INVALID"
            ));
        }
        String normalizedReason = reasonCode == null
            ? null : reasonCode.trim().toUpperCase(java.util.Locale.ROOT);
        if ("CLEAN".equals(status) && normalizedReason != null
            && !normalizedReason.isEmpty()
            || "CONTAMINATED".equals(status)
            && (normalizedReason == null
                || !normalizedReason.matches("^[A-Z][A-Z0-9_]{2,159}$"))) {
            return Mono.error(new PushQualityFailure(
                BAD_REQUEST, "GOLDEN_CORPUS_ATTESTATION_REASON_INVALID"
            ));
        }
        if (normalizedReason != null && normalizedReason.isEmpty()) {
            normalizedReason = null;
        }
        String normalizedRationale = required(
            rationale, "rationale", 2000
        );
        if (normalizedRationale.length() < 10 || evidence == null
            || !evidence.isObject()) {
            return Mono.error(new PushQualityFailure(
                BAD_REQUEST, "GOLDEN_CORPUS_ATTESTATION_EVIDENCE_INVALID"
            ));
        }
        String key = idempotencyKey(idempotencyKey);
        String finalReason = normalizedReason;
        return projects.requireProjectAccess(projectId)
            .flatMap(identity -> permissions.require(PUSH_QUALITY_GOLDEN_CURATE)
                .thenReturn(identity))
            .flatMap(identity -> {
                Instant now = clock.instant();
                UUID actorUserId = actorUserId(identity);
                Map<String, Object> canonicalEvidence = new LinkedHashMap<>();
                canonicalEvidence.put("schemaVersion",
                    "push-quality-golden-corpus-review-v1");
                canonicalEvidence.put("programId", programId);
                canonicalEvidence.put("projectId", projectId);
                canonicalEvidence.put("targetStatus", status);
                canonicalEvidence.put("reasonCode",
                    finalReason == null ? "NONE" : finalReason);
                canonicalEvidence.put("rationale", normalizedRationale);
                canonicalEvidence.put("reviewEvidence", evidence);
                JsonNode evidenceSnapshot = mapper.valueToTree(
                    canonicalEvidence
                );
                Map<String, Object> request = new LinkedHashMap<>();
                request.put("schemaVersion",
                    "push-quality-golden-corpus-attestation-command-v1");
                request.put("programId", programId);
                request.put("projectId", projectId);
                request.put("expectedProgramRevision",
                    expectedProgramRevision);
                request.put("targetStatus", status);
                request.put("reasonCode",
                    finalReason == null ? "NONE" : finalReason);
                request.put("evidence", evidenceSnapshot);
                return corpus.attestCorpus(
                    new PushGoldenCorpusPort.AttestCorpus(
                        UUID.randomUUID(), projectId, programId,
                        expectedProgramRevision, status, finalReason,
                        normalizedRationale, evidenceSnapshot,
                        canonicalizer.sha256(request), sha256(key),
                        actor(identity), actorUserId,
                        correlationId == null ? UUID.randomUUID()
                            : correlationId,
                        now
                    )
                ).switchIfEmpty(Mono.error(new PushQualityFailure(
                    CONFLICT,
                    "GOLDEN_CORPUS_ATTESTATION_CONFLICT_OR_STALE"
                )));
            });
    }

    public Mono<PushGoldenCorpusPort.FrozenCorpus> freezeCorpus(
        UUID projectId,
        UUID programId,
        long expectedProgramRevision,
        String idempotencyKey,
        UUID correlationId
    ) {
        if (programId == null || expectedProgramRevision < 1) {
            return Mono.error(new PushQualityFailure(
                BAD_REQUEST, "GOLDEN_PROGRAM_REVISION_INVALID"
            ));
        }
        String key = idempotencyKey(idempotencyKey);
        return projects.requireProjectAccess(projectId)
            .flatMap(identity -> permissions.require(PUSH_QUALITY_GOLDEN_CURATE)
                .thenReturn(identity))
            .flatMap(identity -> {
                UUID actorUserId = actorUserId(identity);
                Map<String, Object> request = Map.of(
                    "schemaVersion",
                        "push-quality-golden-corpus-freeze-command-v1",
                    "programId", programId,
                    "projectId", projectId,
                    "expectedProgramRevision", expectedProgramRevision,
                    "actorUserId", actorUserId
                );
                return corpus.freezeCorpus(
                    new PushGoldenCorpusPort.FreezeCorpus(
                        UUID.randomUUID(), projectId, programId,
                        expectedProgramRevision,
                        canonicalizer.sha256(request), sha256(key),
                        actor(identity), actorUserId,
                        correlationId == null ? UUID.randomUUID()
                            : correlationId,
                        clock.instant()
                    )
                ).switchIfEmpty(Mono.error(new PushQualityFailure(
                    CONFLICT, "GOLDEN_CORPUS_FREEZE_CONFLICT_OR_STALE"
                )));
            });
    }

    private Mono<byte[]> readArtifact(Publisher<DataBuffer> content) {
        return DataBufferUtils.join(Flux.from(content), MAX_ARTIFACT_BYTES)
            .map(buffer -> {
                try {
                    byte[] bytes = new byte[buffer.readableByteCount()];
                    buffer.read(bytes);
                    if (bytes.length == 0) {
                        throw new PushQualityFailure(
                            BAD_REQUEST, "GOLDEN_CORPUS_FILE_EMPTY"
                        );
                    }
                    return bytes;
                } finally {
                    DataBufferUtils.release(buffer);
                }
            })
            .onErrorMap(
                DataBufferLimitException.class,
                ignored -> new PayloadTooLargeException(MAX_ARTIFACT_BYTES)
            );
    }

    private Mono<CorpusUpload> parseArtifact(
        String filename,
        byte[] bytes,
        Instant sourceCreatedAt
    ) {
        return Mono.fromCallable(() -> {
                try {
                    Preflight preflight = parser.preflight(
                        new ByteArrayInputStream(bytes)
                    );
                    if (!preflight.startAllowed()) {
                        throw invalid("GOLDEN_CORPUS_CSV_INVALID");
                    }
                    if (!preflight.headers().equals(
                        PushCandidateInputContract.CANONICAL_HEADERS
                    )) {
                        throw invalid(
                            "GOLDEN_CORPUS_CANONICAL_COLUMNS_REQUIRED"
                        );
                    }
                    List<CsvRow> rows = new ArrayList<>(
                        preflight.totalRows()
                    );
                    long parsed = parser.parse(
                        new ByteArrayInputStream(bytes),
                        ColumnMapping.canonical(), rows::add
                    );
                    if (parsed != rows.size()
                        || parsed != preflight.totalRows()) {
                        throw invalid("GOLDEN_CORPUS_ROW_COUNT_MISMATCH");
                    }
                    Set<String> sourceKeys = new HashSet<>();
                    List<CorpusRow> corpusRows = rows.stream()
                        .map(row -> corpusRow(row, sourceKeys))
                        .toList();
                    return new CorpusUpload(
                        filename, sha256(bytes), bytes.length,
                        sourceCreatedAt, corpusRows
                    );
                } catch (PushQualityFailure error) {
                    throw error;
                } catch (RuntimeException error) {
                    throw new PushQualityFailure(
                        BAD_REQUEST, "GOLDEN_CORPUS_CSV_INVALID", error
                    );
                }
            })
            .subscribeOn(Schedulers.boundedElastic());
    }

    private CorpusRow corpusRow(CsvRow row, Set<String> sourceKeys) {
        String sourceKey = row.id() == null ? "" : row.id().trim();
        if (sourceKey.isEmpty() || !sourceKeys.add(sourceKey)) {
            throw invalid("GOLDEN_CORPUS_SOURCE_ID_REQUIRED_AND_UNIQUE");
        }
        String title = Normalizer.normalize(
            row.pushTitle(), Normalizer.Form.NFC
        );
        String description = Normalizer.normalize(
            row.pushText(), Normalizer.Form.NFC
        );
        String insightTitle = row.insightTitle() == null ? null
            : Normalizer.normalize(row.insightTitle(), Normalizer.Form.NFC);
        String insightDescription = row.insightDescription() == null ? null
            : Normalizer.normalize(
                row.insightDescription(), Normalizer.Form.NFC
            );
        List<String> slices = slices(new NormalizedContent(
            title, description, insightTitle, insightDescription
        ));
        return new CorpusRow(
            Math.toIntExact(row.rowNumber()), sourceKey,
            new NormalizedContent(
                title, description, insightTitle, insightDescription
            ),
            slices
        );
    }

    private Mono<PushGoldenCorpusPort.CorpusImportReceipt> prepareImport(
        RequestIdentity identity,
        PushGoldenCorpusPort.ImportProgram program,
        long expectedProgramRevision,
        String idempotencyKey,
        UUID correlationId,
        CorpusUpload upload
    ) {
        if (!"REGISTRY_FROZEN".equals(program.status())) {
            return Mono.error(new PushQualityFailure(
                CONFLICT, "GOLDEN_IMPORT_PROGRAM_NOT_FROZEN_OR_STALE"
            ));
        }
        if (program.sourceCutoffAt() == null
            || !upload.sourceCreatedAt().isAfter(program.sourceCutoffAt())) {
            return Mono.error(new PushQualityFailure(
                CONFLICT, "GOLDEN_IMPORT_SOURCE_NOT_AFTER_CUTOFF"
            ));
        }
        if (upload.sourceCreatedAt().isAfter(
            clock.instant().plusSeconds(300)
        )) {
            return Mono.error(new PushQualityFailure(
                BAD_REQUEST, "GOLDEN_SOURCE_CREATED_AT_IN_FUTURE"
            ));
        }
        if (upload.rows().size() < program.initialTarget()
            || upload.rows().size() > program.maximumTarget()) {
            return Mono.error(new PushQualityFailure(
                BAD_REQUEST, "GOLDEN_IMPORT_ROW_COUNT_OUT_OF_RANGE"
            ));
        }
        List<PreparedRow> rows = prepareRows(program.id(), upload);
        return corpus.listOverlapReferences(
                program.projectId(), program.id(), program.sourceCutoffAt()
            )
            .concatMap(reference -> resolveReference(
                program.projectId(), reference
            ), 8)
            .collectList()
            .flatMap(references -> importResolved(
                identity, program, expectedProgramRevision, idempotencyKey,
                correlationId, upload, rows, references
            ));
    }

    private Mono<PushGoldenCorpusPort.CorpusImportReceipt> importResolved(
        RequestIdentity identity,
        PushGoldenCorpusPort.ImportProgram program,
        long expectedProgramRevision,
        String idempotencyKey,
        UUID correlationId,
        CorpusUpload upload,
        List<PreparedRow> rows,
        List<ResolvedReference> references
    ) {
        List<PushGoldenCorpusPort.NearMatchCandidate> nearMatches =
            overlapAnalysis(program.id(), rows, references);
        Set<UUID> nearSources = new HashSet<>();
        nearMatches.forEach(match -> nearSources.add(match.sourceItemId()));
        return Flux.fromIterable(rows)
            .concatMap(row -> artifacts.storeGoldenSource(
                    program.projectId(), program.id(), row.id(), row.content()
                )
                .map(stored -> new PushGoldenCorpusPort.ImportSourceItem(
                    row.id(), row.ordinal(), row.sourceKey(),
                    row.sourceCreatedAt(), verifiedLocator(
                        stored, program.projectId(), program.id(), row.id()
                    ), row.contentSha256(), row.normalizedSha256(),
                    mapper.valueToTree(row.sliceCodes()),
                    nearSources.contains(row.id())
                )), 1)
            .collectList()
            .flatMap(storedRows -> persistImport(
                identity, program, expectedProgramRevision, idempotencyKey,
                correlationId, upload, rows, storedRows, nearMatches
            ));
    }

    private Mono<PushGoldenCorpusPort.CorpusImportReceipt> persistImport(
        RequestIdentity identity,
        PushGoldenCorpusPort.ImportProgram program,
        long expectedProgramRevision,
        String idempotencyKey,
        UUID correlationId,
        CorpusUpload upload,
        List<PreparedRow> rows,
        List<PushGoldenCorpusPort.ImportSourceItem> storedRows,
        List<PushGoldenCorpusPort.NearMatchCandidate> nearMatches
    ) {
        String idempotencyHash = sha256(idempotencyKey);
        UUID importId = PushStableIds.forFact(
            program.id(), "golden-corpus-import", idempotencyHash
        );
        UUID eventId = PushStableIds.forFact(
            importId, "golden-program-event", "GOLDEN_CORPUS_IMPORTED"
        );
        Map<String, Object> manifest = manifest(
            program, upload, rows, nearMatches
        );
        String requestFingerprint = canonicalizer.sha256(Map.of(
            "schemaVersion", "push-quality-golden-import-command-v1",
            "programId", program.id(),
            "expectedProgramRevision", expectedProgramRevision,
            "manifest", manifest
        ));
        return corpus.importCorpus(new PushGoldenCorpusPort.ImportCorpus(
            importId, eventId, program.id(), program.projectId(),
            expectedProgramRevision, upload.artifactName(),
            upload.artifactSha256(), upload.artifactSizeBytes(),
            upload.sourceCreatedAt(), requestFingerprint, idempotencyHash,
            actor(identity), correlationId == null ? UUID.randomUUID()
                : correlationId,
            clock.instant(), mapper.valueToTree(manifest), storedRows,
            nearMatches
        ));
    }

    private List<PreparedRow> prepareRows(
        UUID programId,
        CorpusUpload upload
    ) {
        List<PreparedRow> result = new ArrayList<>(upload.rows().size());
        Set<Integer> ordinals = new HashSet<>();
        Set<String> sourceKeys = new HashSet<>();
        Set<String> contentHashes = new HashSet<>();
        Set<String> normalizedHashes = new HashSet<>();
        for (CorpusRow row : upload.rows()) {
            if (row == null || row.ordinal() < 1 || row.content() == null) {
                throw new PushQualityFailure(
                    BAD_REQUEST, "GOLDEN_IMPORT_ROW_INVALID"
                );
            }
            String sourceKey = required(row.sourceKey(), "sourceKey", 240);
            List<String> slices = normalizeSlices(row.sliceCodes());
            String contentHash = PushContentFingerprints
                .normalizedContentHash(row.content());
            String normalizedHash = PushGoldenOverlapFingerprint
                .normalizedHash(row.content());
            if (!ordinals.add(row.ordinal())
                || !sourceKeys.add(sourceKey)
                || !contentHashes.add(contentHash)
                || !normalizedHashes.add(normalizedHash)) {
                throw new PushQualityFailure(
                    CONFLICT, "GOLDEN_IMPORT_CONTAINS_DUPLICATES"
                );
            }
            UUID id = PushStableIds.forFact(
                programId, "golden-source-item",
                row.ordinal() + ":" + sourceKey
            );
            result.add(new PreparedRow(
                id, row.ordinal(), sourceKey, upload.sourceCreatedAt(),
                row.content(), contentHash, normalizedHash, slices
            ));
        }
        result.sort(java.util.Comparator.comparingInt(PreparedRow::ordinal));
        return List.copyOf(result);
    }

    private List<PushGoldenCorpusPort.NearMatchCandidate> overlapAnalysis(
        UUID programId,
        List<PreparedRow> rows,
        List<ResolvedReference> references
    ) {
        List<PushGoldenCorpusPort.NearMatchCandidate> near = new ArrayList<>();
        for (int sourceIndex = 0; sourceIndex < rows.size(); sourceIndex++) {
            PreparedRow source = rows.get(sourceIndex);
            for (int candidateIndex = 0;
                 candidateIndex < sourceIndex; candidateIndex++) {
                PreparedRow candidate = rows.get(candidateIndex);
                addNearMatch(
                    programId, near, source, "IMPORT_CORPUS",
                    "golden-source:" + candidate.id(),
                    candidate.contentSha256(), candidate.content()
                );
            }
        }
        for (PreparedRow row : rows) {
            for (ResolvedReference reference : references) {
                if (row.contentSha256().equals(reference.contentSha256())) {
                    throw new PushQualityFailure(
                        CONFLICT, "GOLDEN_IMPORT_EXACT_OVERLAP"
                    );
                }
                if (row.normalizedSha256().equals(
                    reference.normalizedSha256())) {
                    throw new PushQualityFailure(
                        CONFLICT, "GOLDEN_IMPORT_NORMALIZED_OVERLAP"
                    );
                }
                addNearMatch(
                    programId, near, row, reference.reference().scope(),
                    reference.reference().candidateKey(),
                    reference.contentSha256(), reference.content()
                );
            }
        }
        near.sort(java.util.Comparator
            .comparing(PushGoldenCorpusPort.NearMatchCandidate::sourceItemId)
            .thenComparing(
                PushGoldenCorpusPort.NearMatchCandidate::candidateScope)
            .thenComparing(
                PushGoldenCorpusPort.NearMatchCandidate::candidateKey));
        return List.copyOf(near);
    }

    private static void addNearMatch(
        UUID programId,
        List<PushGoldenCorpusPort.NearMatchCandidate> target,
        PreparedRow source,
        String candidateScope,
        String candidateKey,
        String candidateHash,
        NormalizedContent candidateContent
    ) {
        double similarity = PushGoldenOverlapFingerprint.similarity(
            source.content(), candidateContent
        );
        if (similarity >= 1.0) {
            throw new PushQualityFailure(
                CONFLICT, "GOLDEN_IMPORT_TOKEN_EQUIVALENT_OVERLAP"
            );
        }
        if (similarity < PushGoldenOverlapFingerprint.NEAR_MATCH_THRESHOLD) {
            return;
        }
        if (target.size() >= MAX_NEAR_MATCH_CANDIDATES) {
            throw new PushQualityFailure(
                CONFLICT, "GOLDEN_IMPORT_NEAR_MATCH_LIMIT_EXCEEDED"
            );
        }
        String discriminator = source.id() + ":" + candidateScope
            + ":" + candidateKey;
        target.add(new PushGoldenCorpusPort.NearMatchCandidate(
            PushStableIds.forFact(
                programId, "golden-near-match", discriminator
            ),
            source.id(), candidateScope, candidateKey,
            candidateHash, similarity
        ));
    }

    private Mono<ResolvedReference> resolveReference(
        UUID projectId,
        PushGoldenCorpusPort.OverlapReference reference
    ) {
        Mono<NormalizedContent> content;
        if (reference.inlineContent() != null) {
            content = Mono.just(reference.inlineContent());
        } else if (reference.goldenProgramId() != null) {
            content = artifacts.readGoldenSource(
                projectId, reference.goldenProgramId(),
                reference.goldenSourceItemId(),
                reference.encryptedArtifactLocator()
            );
        } else {
            content = artifacts.readContentRevision(
                projectId, reference.sourceRunId(),
                reference.encryptedArtifactLocator()
            );
        }
        return content.switchIfEmpty(Mono.error(new PushQualityFailure(
                CONFLICT, "GOLDEN_OVERLAP_REFERENCE_UNAVAILABLE"
            )))
            .map(value -> {
                String actualHash =
                    PushContentFingerprints.normalizedContentHash(value);
                if (reference.contentSha256() != null
                    && !reference.contentSha256().equals(actualHash)) {
                    throw new PushQualityFailure(
                        CONFLICT, "GOLDEN_OVERLAP_REFERENCE_HASH_MISMATCH"
                    );
                }
                return new ResolvedReference(
                    reference, value, actualHash,
                    PushGoldenOverlapFingerprint.normalizedHash(value)
                );
            })
            .onErrorMap(error -> error instanceof PushQualityFailure
                ? error : new PushQualityFailure(
                    CONFLICT, "GOLDEN_OVERLAP_REFERENCE_UNAVAILABLE", error
                ));
    }

    private Map<String, Object> manifest(
        PushGoldenCorpusPort.ImportProgram program,
        CorpusUpload upload,
        List<PreparedRow> rows,
        List<PushGoldenCorpusPort.NearMatchCandidate> nearMatches
    ) {
        List<Map<String, Object>> itemEvidence = rows.stream()
            .map(row -> Map.<String, Object>of(
                "id", row.id(),
                "ordinal", row.ordinal(),
                "sourceKey", row.sourceKey(),
                "contentSha256", row.contentSha256(),
                "normalizedSha256", row.normalizedSha256(),
                "sliceCodes", row.sliceCodes()
            )).toList();
        List<Map<String, Object>> overlapEvidence = nearMatches.stream()
            .map(match -> Map.<String, Object>of(
                "sourceItemId", match.sourceItemId(),
                "candidateScope", match.candidateScope(),
                "candidateKey", match.candidateKey(),
                "candidateHash", match.candidateHash(),
                "similarity", match.similarity()
            )).toList();
        Map<String, Object> value = new LinkedHashMap<>();
        value.put("schemaVersion", IMPORT_MANIFEST_VERSION);
        value.put("programId", program.id());
        value.put("projectId", program.projectId());
        value.put("sourceCutoffAt", program.sourceCutoffAt().toString());
        value.put("sourceCreatedAt", upload.sourceCreatedAt().toString());
        value.put("artifactName", upload.artifactName());
        value.put("artifactSha256", upload.artifactSha256());
        value.put("artifactSizeBytes", upload.artifactSizeBytes());
        value.put("normalizationVersion",
            PushGoldenOverlapFingerprint.NORMALIZATION_VERSION);
        value.put("nearMatchAlgorithm",
            PushGoldenOverlapFingerprint.NEAR_MATCH_ALGORITHM);
        value.put("nearMatchThreshold",
            PushGoldenOverlapFingerprint.NEAR_MATCH_THRESHOLD);
        value.put("rowCount", rows.size());
        value.put("items", itemEvidence);
        value.put("nearMatches", overlapEvidence);
        return Map.copyOf(value);
    }

    private static String verifiedLocator(
        StoredArtifact stored,
        UUID projectId,
        UUID programId,
        UUID sourceItemId
    ) {
        String expected = "pushquality://projects/" + projectId
            + "/golden/" + programId + "/source/" + sourceItemId;
        if (stored == null || stored.plaintextBytes() < 1
            || !expected.equals(stored.locator())) {
            throw new PushQualityFailure(
                CONFLICT, "GOLDEN_SOURCE_ARTIFACT_VERIFICATION_FAILED"
            );
        }
        return stored.locator();
    }

    private static void validateUpload(CorpusUpload upload) {
        if (upload == null || upload.sourceCreatedAt() == null
            || upload.artifactSizeBytes() < 1 || upload.rows().isEmpty()) {
            throw new PushQualityFailure(
                BAD_REQUEST, "GOLDEN_IMPORT_PAYLOAD_INVALID"
            );
        }
        required(upload.artifactName(), "artifactName", 255);
        String hash = upload.artifactSha256();
        if (hash == null || !hash.matches("[0-9a-f]{64}")) {
            throw new PushQualityFailure(
                BAD_REQUEST, "GOLDEN_IMPORT_ARTIFACT_HASH_INVALID"
            );
        }
    }

    private static List<String> normalizeSlices(List<String> source) {
        List<String> result = source == null ? List.of() : source.stream()
            .filter(Objects::nonNull)
            .map(String::trim)
            .filter(value -> !value.isEmpty())
            .distinct()
            .sorted()
            .toList();
        if (result.isEmpty() || result.stream().anyMatch(value ->
            value.length() > 100 || !value.matches("[A-Z0-9_:-]+"))) {
            throw new PushQualityFailure(
                BAD_REQUEST, "GOLDEN_IMPORT_SLICE_CODES_INVALID"
            );
        }
        return result;
    }

    private static List<String> slices(NormalizedContent content) {
        Set<String> result = new LinkedHashSet<>();
        result.add("BASE");
        int length = content.title().codePointCount(0, content.title().length())
            + content.description().codePointCount(
                0, content.description().length()
            );
        result.add(length <= 80 ? "LENGTH_SHORT"
            : length <= 240 ? "LENGTH_MEDIUM" : "LENGTH_LONG");
        result.add(content.hasInsight() ? "WITH_INSIGHT" : "WITHOUT_INSIGHT");
        String text = content.title() + ' ' + content.description()
            + (content.hasInsight()
                ? " " + content.insightTitle() + ' '
                    + content.insightDescription()
                : "");
        if (text.codePoints().anyMatch(Character::isDigit)) {
            result.add("HAS_NUMBER");
        }
        if (text.codePoints().anyMatch(value -> value > 0x7f)) {
            result.add("HAS_NON_ASCII");
        }
        if (text.codePoints().anyMatch(value -> value > 0xffff)) {
            result.add("HAS_SUPPLEMENTARY_UNICODE");
        }
        return List.copyOf(result);
    }

    private static String filename(String value) {
        String result = value == null ? "" : value.trim();
        if (!SAFE_FILENAME.matcher(result).matches()
            || !result.toLowerCase(java.util.Locale.ROOT).endsWith(".csv")) {
            throw new PushQualityFailure(
                BAD_REQUEST, "GOLDEN_CORPUS_CSV_FILENAME_INVALID"
            );
        }
        return result;
    }

    private static PushQualityFailure invalid(String code) {
        return new PushQualityFailure(BAD_REQUEST, code);
    }

    private static String idempotencyKey(String value) {
        String normalized = value == null ? "" : value.trim();
        if (normalized.length() < 16 || normalized.length() > 128) {
            throw new PushQualityFailure(
                BAD_REQUEST, "IDEMPOTENCY_KEY_MUST_HAVE_16_TO_128_CHARACTERS"
            );
        }
        return normalized;
    }

    private static String required(String value, String field, int maximum) {
        String normalized = value == null ? "" : value.trim();
        if (normalized.isEmpty() || normalized.length() > maximum) {
            throw new PushQualityFailure(
                BAD_REQUEST, "GOLDEN_IMPORT_" + field.toUpperCase()
                    + "_INVALID"
            );
        }
        return normalized;
    }

    private static String actor(RequestIdentity identity) {
        if (identity == null || !identity.trustedForWorkflow()) {
            throw new PushQualityFailure(
                UNAUTHORIZED, "TRUSTED_GOLDEN_CURATOR_REQUIRED"
            );
        }
        String value = identity.userId() == null
            ? identity.username() : identity.userId();
        if (value == null || value.isBlank()) {
            throw new PushQualityFailure(
                UNAUTHORIZED, "TRUSTED_GOLDEN_CURATOR_REQUIRED"
            );
        }
        return value.trim();
    }

    private static UUID actorUserId(RequestIdentity identity) {
        try {
            return UUID.fromString(actor(identity));
        } catch (IllegalArgumentException invalid) {
            throw new PushQualityFailure(
                UNAUTHORIZED, "LOCAL_HUMAN_USER_ID_REQUIRED"
            );
        }
    }

    private static String sha256(String value) {
        return sha256(value.getBytes(StandardCharsets.UTF_8));
    }

    private static String sha256(byte[] value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                .digest(value));
        } catch (Exception impossible) {
            throw new IllegalStateException("SHA-256 is unavailable", impossible);
        }
    }
}
