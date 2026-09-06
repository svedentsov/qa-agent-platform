package com.svedentsov.qa.pushquality.evaluatorquality.application;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.iam.security.PermissionDecisionService;
import com.svedentsov.qa.pushquality.application.PushProjectScopeAuthorizer;
import com.svedentsov.qa.pushquality.application.PushQualityFailure;
import com.svedentsov.qa.shared.exception.PayloadTooLargeException;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;

import static com.svedentsov.qa.iam.domain.IamPermissionCatalog
    .PUSH_QUALITY_GOLDEN_CURATE;
import static com.svedentsov.qa.pushquality.application.PushQualityFailure
    .FailureKind.BAD_REQUEST;
import static com.svedentsov.qa.pushquality.application.PushQualityFailure
    .FailureKind.CONFLICT;

/**
 * Validates one addressed file for every evaluator in the frozen program and
 * then orchestrates one independent import command per dataset. The envelope
 * never becomes a shared corpus and its response contains no source content,
 * labels, or oracle data. Cardinality comes from the immutable program
 * registry, so catalog growth cannot leave newly active evaluators uncovered.
 */
@Service
public final class PushGoldenDatasetTransportService {

    public static final String MANIFEST_VERSION =
        "push-quality-golden-dataset-transport-v1";
    public static final int MAX_ARTIFACT_BYTES = 10_485_760;
    public static final long MAX_TRANSPORT_BYTES = 134_217_728L;

    private static final Set<String> IMPORTABLE_STATUSES = Set.of(
        "REGISTRY_FROZEN", "CORPUS_IMPORTED", "INSUFFICIENT_EVIDENCE"
    );
    private static final Pattern SAFE_FILENAME = Pattern.compile(
        "[A-Za-z0-9][A-Za-z0-9._-]{0,254}"
    );
    private static final Pattern EVALUATOR_CODE = Pattern.compile(
        "[A-Z][A-Z0-9_]{1,119}"
    );
    private static final Pattern SHA256 = Pattern.compile("[0-9a-f]{64}");

    public record TransportManifestEntry(
        UUID goldenDatasetId,
        String evaluatorCode,
        long expectedRevision,
        String filename,
        String artifactSha256,
        Instant sourceCreatedAt
    ) {
    }

    public record TransportFile(
        String filename,
        byte[] content
    ) {
        public TransportFile {
            filename = filename == null ? "" : filename.trim();
            content = Objects.requireNonNull(content, "content").clone();
        }

        @Override
        public byte[] content() {
            return content.clone();
        }
    }

    public record TransportEntryResult(
        UUID goldenDatasetId,
        String evaluatorCode,
        String filename,
        String artifactSha256,
        String status,
        UUID importId,
        int rowCount,
        String importManifestHash,
        long datasetRevision,
        String errorCode,
        boolean idempotentReplay
    ) {
    }

    public record TransportEnvelopeResult(
        UUID projectId,
        UUID programId,
        String manifestVersion,
        String envelopeHash,
        int entryCount,
        int importedCount,
        int failedCount,
        List<TransportEntryResult> entries,
        Instant processedAt,
        boolean idempotentReplay
    ) {
        public TransportEnvelopeResult {
            entries = List.copyOf(entries);
        }
    }

    private record BufferedFile(
        String filename,
        byte[] content,
        String sha256
    ) {
        private BufferedFile {
            content = content.clone();
        }
    }

    private record ValidatedEnvelope(
        List<TransportManifestEntry> entries,
        Map<String, BufferedFile> files,
        String hash
    ) {
        private ValidatedEnvelope {
            entries = List.copyOf(entries);
            files = Map.copyOf(files);
        }
    }

    private final PushProjectScopeAuthorizer projects;
    private final PermissionDecisionService permissions;
    private final PushGoldenDatasetPort datasets;
    private final PushGoldenDatasetCorpusService corpus;
    private final ObjectMapper mapper;
    private final PushEvaluatorQualityCanonicalizer canonicalizer;
    private final Clock clock;

    @Autowired
    public PushGoldenDatasetTransportService(
        PushProjectScopeAuthorizer projects,
        PermissionDecisionService permissions,
        PushGoldenDatasetPort datasets,
        PushGoldenDatasetCorpusService corpus,
        ObjectMapper mapper
    ) {
        this(
            projects, permissions, datasets, corpus, mapper,
            Clock.systemUTC()
        );
    }

    PushGoldenDatasetTransportService(
        PushProjectScopeAuthorizer projects,
        PermissionDecisionService permissions,
        PushGoldenDatasetPort datasets,
        PushGoldenDatasetCorpusService corpus,
        ObjectMapper mapper,
        Clock clock
    ) {
        this.projects = Objects.requireNonNull(projects, "projects");
        this.permissions = Objects.requireNonNull(permissions, "permissions");
        this.datasets = Objects.requireNonNull(datasets, "datasets");
        this.corpus = Objects.requireNonNull(corpus, "corpus");
        this.mapper = Objects.requireNonNull(mapper, "mapper");
        this.canonicalizer = new PushEvaluatorQualityCanonicalizer(mapper);
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    public Mono<TransportEnvelopeResult> importEnvelope(
        UUID projectId,
        UUID programId,
        String manifestVersion,
        List<TransportManifestEntry> entries,
        List<TransportFile> files,
        String idempotencyKey,
        UUID correlationId
    ) {
        return Mono.defer(() -> {
            requireId(programId, "GOLDEN_PROGRAM_NOT_FOUND");
            String key = idempotencyKey(idempotencyKey);
            List<TransportManifestEntry> manifestEntries = new ArrayList<>(
                entries == null ? List.of() : entries
            );
            List<TransportFile> transportFiles = new ArrayList<>(
                files == null ? List.of() : files
            );
            validateShape(
                manifestVersion, manifestEntries, transportFiles
            );
            return projects.requireProjectAccess(projectId)
                .flatMap(identity -> permissions.require(
                    PUSH_QUALITY_GOLDEN_CURATE
                ).thenReturn(identity))
                .then(Mono.zip(
                    datasets.progress(projectId, programId),
                    datasets.list(projectId, programId).collectList()
                ))
                .switchIfEmpty(Mono.error(new PushQualityFailure(
                    CONFLICT,
                    "GOLDEN_DATASET_TRANSPORT_REGISTRY_NOT_FOUND"
                )))
                .flatMap(registry -> {
                    validateRegistry(
                        projectId, programId, registry.getT1(),
                        registry.getT2(), manifestEntries
                    );
                    return bufferFiles(transportFiles)
                        .map(buffered -> validateFiles(
                            projectId, programId, manifestEntries,
                            buffered
                        ))
                        .flatMap(envelope -> execute(
                            projectId, programId, envelope, key,
                            correlationId
                        ));
                });
        });
    }

    private Mono<TransportEnvelopeResult> execute(
        UUID projectId,
        UUID programId,
        ValidatedEnvelope envelope,
        String envelopeKey,
        UUID correlationId
    ) {
        return Flux.fromIterable(envelope.entries())
            .concatMap(entry -> importEntry(
                projectId, entry, envelope.files().get(entry.filename()),
                envelopeKey, correlationId
            ))
            .collectList()
            .map(results -> {
                int imported = Math.toIntExact(results.stream()
                    .filter(value -> "IMPORTED".equals(value.status()))
                    .count());
                int failed = results.size() - imported;
                boolean replay = failed == 0 && results.stream()
                    .allMatch(TransportEntryResult::idempotentReplay);
                return new TransportEnvelopeResult(
                    projectId, programId, MANIFEST_VERSION,
                    envelope.hash(), results.size(), imported, failed,
                    results, clock.instant(), replay
                );
            });
    }

    private Mono<TransportEntryResult> importEntry(
        UUID projectId,
        TransportManifestEntry entry,
        BufferedFile file,
        String envelopeKey,
        UUID correlationId
    ) {
        String entryKey = sha256(
            envelopeKey + "\n" + entry.goldenDatasetId() + "\n"
                + entry.artifactSha256()
        );
        return corpus.importCorpus(
            projectId, entry.goldenDatasetId(),
            entry.expectedRevision(), entry.sourceCreatedAt(),
            new PushGoldenDatasetCorpusService.ImportArtifact(
                    entry.filename(), file.content().clone()
                ), entryKey, correlationId
            )
            .map(receipt -> new TransportEntryResult(
                receipt.goldenDatasetId(), receipt.evaluatorCode(),
                entry.filename(), receipt.artifactSha256(), "IMPORTED",
                receipt.id(), receipt.rowCount(),
                receipt.importManifestHash(), receipt.aggregateRevision(),
                null, receipt.idempotentReplay()
            ))
            .onErrorResume(PushQualityFailure.class, failure -> Mono.just(
                new TransportEntryResult(
                    entry.goldenDatasetId(), entry.evaluatorCode(),
                    entry.filename(), entry.artifactSha256(), "FAILED",
                    null, 0, null, entry.expectedRevision(),
                    failure.code(), false
                )
            ));
    }

    private Mono<List<BufferedFile>> bufferFiles(
        List<TransportFile> files
    ) {
        return Mono.fromSupplier(() -> {
            long total = 0;
            List<BufferedFile> buffered = new ArrayList<>(files.size());
            for (TransportFile file : files) {
                byte[] bytes = file.content();
                if (bytes.length == 0) {
                    throw invalid("GOLDEN_DATASET_TRANSPORT_FILE_EMPTY");
                }
                if (bytes.length > MAX_ARTIFACT_BYTES) {
                    throw new PayloadTooLargeException(
                        MAX_ARTIFACT_BYTES
                    );
                }
                total = Math.addExact(total, bytes.length);
                if (total > MAX_TRANSPORT_BYTES) {
                    throw new PayloadTooLargeException(MAX_TRANSPORT_BYTES);
                }
                buffered.add(new BufferedFile(
                    file.filename(), bytes, sha256(bytes)
                ));
            }
            return buffered;
        });
    }

    private ValidatedEnvelope validateFiles(
        UUID projectId,
        UUID programId,
        List<TransportManifestEntry> entries,
        List<BufferedFile> files
    ) {
        Map<String, BufferedFile> byName = new HashMap<>();
        for (BufferedFile file : files) {
            if (byName.put(file.filename(), file) != null) {
                throw invalid(
                    "GOLDEN_DATASET_TRANSPORT_FILE_NAME_DUPLICATE"
                );
            }
        }
        for (TransportManifestEntry entry : entries) {
            BufferedFile file = byName.get(entry.filename());
            if (file == null) {
                throw invalid("GOLDEN_DATASET_TRANSPORT_FILE_MISSING");
            }
            if (!entry.artifactSha256().equals(file.sha256())) {
                throw invalid("GOLDEN_DATASET_TRANSPORT_HASH_MISMATCH");
            }
        }
        if (byName.size() != entries.size()) {
            throw invalid("GOLDEN_DATASET_TRANSPORT_FILE_UNDECLARED");
        }
        List<Map<String, Object>> links = entries.stream()
            .map(entry -> {
                Map<String, Object> link = new LinkedHashMap<>();
                link.put("goldenDatasetId", entry.goldenDatasetId());
                link.put("evaluatorCode", entry.evaluatorCode());
                link.put("expectedRevision", entry.expectedRevision());
                link.put("filename", entry.filename());
                link.put("artifactSha256", entry.artifactSha256());
                link.put("sourceCreatedAt", entry.sourceCreatedAt());
                return link;
            })
            .toList();
        Map<String, Object> snapshot = new LinkedHashMap<>();
        snapshot.put("schemaVersion", MANIFEST_VERSION);
        snapshot.put("projectId", projectId);
        snapshot.put("programId", programId);
        snapshot.put("entryCount", entries.size());
        snapshot.put("entries", links);
        return new ValidatedEnvelope(
            entries, byName,
            canonicalizer.sha256(mapper.valueToTree(snapshot))
        );
    }

    private void validateRegistry(
        UUID projectId,
        UUID programId,
        PushGoldenDatasetPort.Progress progress,
        List<PushGoldenDatasetPort.DatasetSummary> registry,
        List<TransportManifestEntry> entries
    ) {
        if (progress == null
            || !projectId.equals(progress.projectId())
            || !programId.equals(progress.programId())
            || progress.total() < 1
            || registry.size() != progress.total()
            || entries.size() != progress.total()) {
            throw new PushQualityFailure(
                CONFLICT, "GOLDEN_DATASET_TRANSPORT_REGISTRY_INCOMPLETE"
            );
        }
        Map<UUID, PushGoldenDatasetPort.DatasetSummary> byId = new HashMap<>();
        for (PushGoldenDatasetPort.DatasetSummary dataset : registry) {
            if (!projectId.equals(dataset.projectId())
                || !programId.equals(dataset.programId())
                || byId.put(dataset.id(), dataset) != null) {
                throw new PushQualityFailure(
                    CONFLICT,
                    "GOLDEN_DATASET_TRANSPORT_REGISTRY_INVALID"
                );
            }
        }
        for (TransportManifestEntry entry : entries) {
            PushGoldenDatasetPort.DatasetSummary dataset = byId.get(
                entry.goldenDatasetId()
            );
            if (dataset == null
                || !entry.evaluatorCode().equals(dataset.evaluatorCode())) {
                throw invalid(
                    "GOLDEN_DATASET_TRANSPORT_TARGET_MISMATCH"
                );
            }
            if (!IMPORTABLE_STATUSES.contains(dataset.status())) {
                throw new PushQualityFailure(
                    CONFLICT,
                    "GOLDEN_DATASET_TRANSPORT_TARGET_NOT_IMPORTABLE"
                );
            }
            if (dataset.sourceCutoffAt() == null) {
                throw new PushQualityFailure(
                    CONFLICT,
                    "GOLDEN_DATASET_TRANSPORT_SOURCE_CUTOFF_MISSING"
                );
            }
            if (!entry.sourceCreatedAt().isAfter(
                dataset.sourceCutoffAt()
            )) {
                throw invalid(
                    "GOLDEN_DATASET_TRANSPORT_SOURCE_NOT_AFTER_CUTOFF"
                );
            }
            if ("REGISTRY_FROZEN".equals(dataset.status())
                && dataset.aggregateRevision()
                    != entry.expectedRevision()) {
                throw new PushQualityFailure(
                    CONFLICT, "GOLDEN_DATASET_TRANSPORT_TARGET_STALE"
                );
            }
        }
        if (!byId.keySet().equals(entries.stream()
            .map(TransportManifestEntry::goldenDatasetId)
            .collect(java.util.stream.Collectors.toSet()))) {
            throw invalid("GOLDEN_DATASET_TRANSPORT_TARGET_MISSING");
        }
    }

    private void validateShape(
        String version,
        List<TransportManifestEntry> entries,
        List<TransportFile> files
    ) {
        if (!MANIFEST_VERSION.equals(version)) {
            throw invalid("GOLDEN_DATASET_TRANSPORT_VERSION_INVALID");
        }
        if (entries.isEmpty() || entries.size() != files.size()) {
            throw invalid(
                "GOLDEN_DATASET_TRANSPORT_REQUIRES_ONE_FILE_PER_TARGET"
            );
        }
        Set<UUID> datasetIds = new HashSet<>();
        Set<String> evaluatorCodes = new HashSet<>();
        Set<String> manifestNames = new HashSet<>();
        Set<String> artifactHashes = new HashSet<>();
        for (TransportManifestEntry entry : entries) {
            if (entry == null || entry.goldenDatasetId() == null
                || entry.expectedRevision() < 1
                || entry.sourceCreatedAt() == null
                || entry.sourceCreatedAt().isAfter(
                    clock.instant().plusSeconds(300)
                )) {
                throw invalid(
                    "GOLDEN_DATASET_TRANSPORT_ENTRY_INVALID"
                );
            }
            String evaluator = requiredEvaluator(entry.evaluatorCode());
            String filename = requiredFilename(entry.filename());
            String checksum = entry.artifactSha256() == null ? ""
                : entry.artifactSha256().trim();
            if (!SHA256.matcher(checksum).matches()) {
                throw invalid(
                    "GOLDEN_DATASET_TRANSPORT_HASH_INVALID"
                );
            }
            if (!artifactHashes.add(checksum)) {
                throw invalid(
                    "GOLDEN_DATASET_TRANSPORT_ARTIFACT_DUPLICATE"
                );
            }
            if (!entry.evaluatorCode().equals(evaluator)
                || !entry.filename().equals(filename)
                || !entry.artifactSha256().equals(checksum)
                || !datasetIds.add(entry.goldenDatasetId())
                || !evaluatorCodes.add(evaluator)
                || !manifestNames.add(filename)) {
                throw invalid(
                    "GOLDEN_DATASET_TRANSPORT_ENTRY_DUPLICATE_OR_UNNORMALIZED"
                );
            }
        }
        Set<String> fileNames = new HashSet<>();
        for (TransportFile file : files) {
            if (file == null) {
                throw invalid("GOLDEN_DATASET_TRANSPORT_FILE_REQUIRED");
            }
            String filename = requiredFilename(file.filename());
            if (!file.filename().equals(filename)
                || !fileNames.add(filename)) {
                throw invalid(
                    "GOLDEN_DATASET_TRANSPORT_FILE_NAME_DUPLICATE"
                );
            }
        }
        if (!fileNames.equals(manifestNames)) {
            throw invalid("GOLDEN_DATASET_TRANSPORT_FILE_SET_MISMATCH");
        }
    }

    private static String requiredEvaluator(String value) {
        String result = value == null ? "" : value.trim();
        if (!EVALUATOR_CODE.matcher(result).matches()) {
            throw invalid(
                "GOLDEN_DATASET_TRANSPORT_EVALUATOR_CODE_INVALID"
            );
        }
        return result;
    }

    private static String requiredFilename(String value) {
        String result = value == null ? "" : value.trim();
        if (!SAFE_FILENAME.matcher(result).matches()
            || !result.toLowerCase(java.util.Locale.ROOT)
                .endsWith(".csv")) {
            throw invalid("GOLDEN_DATASET_TRANSPORT_FILENAME_INVALID");
        }
        return result;
    }

    private static String idempotencyKey(String value) {
        String result = value == null ? "" : value.trim();
        if (result.length() < 16 || result.length() > 128) {
            throw invalid(
                "IDEMPOTENCY_KEY_MUST_HAVE_16_TO_128_CHARACTERS"
            );
        }
        return result;
    }

    private static void requireId(UUID id, String code) {
        if (id == null) throw invalid(code);
    }

    private static PushQualityFailure invalid(String code) {
        return new PushQualityFailure(BAD_REQUEST, code);
    }

    private static String sha256(String value) {
        return sha256(value.getBytes(StandardCharsets.UTF_8));
    }

    private static String sha256(byte[] value) {
        try {
            return HexFormat.of().formatHex(
                MessageDigest.getInstance("SHA-256").digest(value)
            );
        } catch (Exception impossible) {
            throw new IllegalStateException(
                "SHA-256 is unavailable", impossible
            );
        }
    }
}
