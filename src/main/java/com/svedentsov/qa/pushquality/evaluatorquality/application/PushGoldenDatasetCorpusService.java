package com.svedentsov.qa.pushquality.evaluatorquality.application;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.iam.security.PermissionDecisionService;
import com.svedentsov.qa.pushquality.application.PushEvaluationPorts
    .StoredArtifact;
import com.svedentsov.qa.pushquality.application.PushProjectScopeAuthorizer;
import com.svedentsov.qa.pushquality.application.PushQualityFailure;
import com.svedentsov.qa.pushquality.application.port.artifact
    .PushArtifactStorePort;
import com.svedentsov.qa.pushquality.application.port.evaluation
    .PushCsvParserPort;
import com.svedentsov.qa.pushquality.application.port.identity.PushActor;
import com.svedentsov.qa.pushquality.domain.PushCandidateInputContract;
import com.svedentsov.qa.pushquality.domain.PushContentFingerprints;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts
    .ColumnMapping;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.CsvRow;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.Preflight;
import com.svedentsov.qa.pushquality.domain.PushIngestionContracts
    .NormalizedContent;
import com.svedentsov.qa.pushquality.domain.PushStableIds;
import com.svedentsov.qa.shared.exception.PayloadTooLargeException;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.text.Normalizer;
import java.time.Clock;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;

import static com.svedentsov.qa.iam.domain.IamPermissionCatalog
    .PUSH_QUALITY_EVALUATION_READ;
import static com.svedentsov.qa.iam.domain.IamPermissionCatalog
    .PUSH_QUALITY_GOLDEN_CURATE;
import static com.svedentsov.qa.pushquality.application.PushQualityFailure.FailureKind.*;

/**
 * Imports one oracle-free corpus into one exact evaluator dataset. No command
 * in this service can update a sibling dataset.
 */
@Service
public final class PushGoldenDatasetCorpusService {

    static final int MAX_ARTIFACT_BYTES = 10_485_760;
    static final int MAX_NEAR_MATCH_CANDIDATES = 10_000;
    public static final String IMPORT_MANIFEST_VERSION =
        "push-quality-golden-dataset-import-manifest-v1";
    private static final Pattern SAFE_FILENAME = Pattern.compile(
        "[A-Za-z0-9][A-Za-z0-9._-]{0,254}"
    );
    private static final Pattern REASON_CODE = Pattern.compile(
        "[A-Z][A-Z0-9_]{1,159}"
    );
    private static final Pattern SHA256 = Pattern.compile("[0-9a-f]{64}");

    public record ImportArtifact(
        String filename,
        byte[] content
    ) {
        public ImportArtifact {
            filename = filename == null ? "" : filename.trim();
            content = Objects.requireNonNull(content, "content").clone();
        }

        @Override
        public byte[] content() {
            return content.clone();
        }
    }

    record CorpusRow(
        int ordinal,
        String sourceKey,
        NormalizedContent content,
        List<String> sliceCodes
    ) {
        CorpusRow {
            sliceCodes = List.copyOf(sliceCodes);
        }
    }

    private record ParsedArtifact(
        String filename,
        byte[] bytes,
        String sha256,
        Instant sourceCreatedAt,
        List<CorpusRow> rows
    ) {
        private ParsedArtifact {
            bytes = bytes.clone();
            rows = List.copyOf(rows);
        }
    }

    private record PreparedRow(
        UUID id,
        int ordinal,
        String sourceKey,
        NormalizedContent content,
        String contentSha256,
        String normalizedSha256,
        String semanticFingerprint,
        String templateFamilyFingerprint,
        Set<String> nearFeatureIds,
        InputProjection inputProjection,
        List<String> sliceCodes
    ) {
    }

    private record ResolvedReference(
        PushGoldenDatasetPort.IsolationReference reference,
        String contentSha256,
        String normalizedSha256,
        String semanticFingerprint,
        String templateFamilyFingerprint,
        Set<String> nearFeatureIds,
        InputProjection inputProjection
    ) {
    }

    /**
     * Derived reference features retained for one screening invocation.  The
     * raw {@link NormalizedContent} and the full evidence envelope are not
     * part of this value: keeping either for every unique reference caused a
     * large control scope to retain duplicate payloads until the transaction
     * completed.
     */
    private record DerivedReference(
        PushGoldenIsolationEvidence.Projection full,
        InputProjection inputProjection
    ) {
    }

    /**
     * One verified reference snapshot per invocation, never a cross-run cache.
     */
    private record IndexedReferences(
        List<ResolvedReference> values,
        PushGoldenOverlapIndex raw,
        PushGoldenOverlapIndex projected
    ) {
        private IndexedReferences(List<ResolvedReference> values) {
            this(List.copyOf(values), new PushGoldenOverlapIndex(values.stream()
                    .map(ResolvedReference::nearFeatureIds).toList()),
                new PushGoldenOverlapIndex(values.stream().map(reference ->
                    reference.inputProjection() == null ? Set.<String>of()
                        : reference.inputProjection().nearFeatureIds()).toList()));
        }
    }

    private record InputProjection(
        String exact,
        String normalized,
        String semantic,
        String template,
        Set<String> nearFeatureIds
    ) {
    }

    private record InputSelection(boolean usePush, boolean useInsight) {
        static InputSelection fromBinding(JsonNode binding) {
            return fromBinding(binding, true);
        }

        static InputSelection fromStandalonePublicationBinding(
            JsonNode binding
        ) {
            return fromBinding(binding, false);
        }

        private static InputSelection fromBinding(
            JsonNode binding,
            boolean allowProjectReference
        ) {
            JsonNode inputs = binding.path("executionConfiguration")
                .path("inputs");
            if (!inputs.isArray() || inputs.isEmpty()) {
                throw invalid("GOLDEN_DATASET_INPUT_BINDING_INVALID");
            }
            Set<String> sources = new HashSet<>();
            for (JsonNode input : inputs) {
                String source = input.path("source").asText("");
                if (source.equals("PROJECT_REFERENCE")) {
                    if (allowProjectReference) continue;
                    throw invalid(
                        "PUSH_DATASET_CONTROL_INPUT_BINDING_UNRESOLVED"
                    );
                }
                if (!Set.of("TITLE", "DESCRIPTION", "INSIGHT_TITLE",
                    "INSIGHT_DESCRIPTION").contains(source)) {
                    throw invalid("GOLDEN_DATASET_INPUT_BINDING_INVALID");
                }
                sources.add(source);
            }
            boolean push = sources.contains("TITLE");
            boolean insight = sources.contains("INSIGHT_TITLE");
            if (push != sources.contains("DESCRIPTION")
                || insight != sources.contains("INSIGHT_DESCRIPTION")
                || !push && !insight) {
                throw invalid("GOLDEN_DATASET_INPUT_BINDING_INVALID");
            }
            return new InputSelection(push, insight);
        }

        InputProjection project(PushGoldenIsolationEvidence evidence) {
            if (useInsight && evidence.insight() == null) return null;
            var selected = usePush
                ? (useInsight ? evidence.full() : evidence.push())
                : evidence.insight();
            return new InputProjection(
                selected.exact(), selected.normalized(), selected.semantic(),
                selected.template(), selected.nearFeatureIds()
            );
        }
    }

    private final PushProjectScopeAuthorizer projects;
    private final PermissionDecisionService permissions;
    private final PushGoldenDatasetPort datasets;
    private final PushArtifactStorePort artifacts;
    private final PushCsvParserPort parser;
    private final ObjectMapper mapper;
    private final PushEvaluatorQualityCanonicalizer canonicalizer;
    private final PushGoldenIsolationEvidencePort isolationEvidence;
    private final Clock clock;

    @Autowired
    public PushGoldenDatasetCorpusService(
        PushProjectScopeAuthorizer projects,
        PermissionDecisionService permissions,
        PushGoldenDatasetPort datasets,
        PushArtifactStorePort artifacts,
        PushCsvParserPort parser,
        ObjectMapper mapper,
        PushGoldenIsolationEvidencePort isolationEvidence
    ) {
        this(
            projects, permissions, datasets, artifacts, parser, mapper,
            Objects.requireNonNull(isolationEvidence, "isolationEvidence"),
            Clock.systemUTC()
        );
    }

    PushGoldenDatasetCorpusService(
        PushProjectScopeAuthorizer projects,
        PermissionDecisionService permissions,
        PushGoldenDatasetPort datasets,
        PushArtifactStorePort artifacts,
        PushCsvParserPort parser,
        ObjectMapper mapper,
        PushGoldenIsolationEvidencePort isolationEvidence,
        Clock clock
    ) {
        this.projects = Objects.requireNonNull(projects, "projects");
        this.permissions = Objects.requireNonNull(permissions, "permissions");
        this.datasets = Objects.requireNonNull(datasets, "datasets");
        this.artifacts = Objects.requireNonNull(artifacts, "artifacts");
        this.parser = Objects.requireNonNull(parser, "parser");
        this.mapper = Objects.requireNonNull(mapper, "mapper");
        this.canonicalizer = new PushEvaluatorQualityCanonicalizer(mapper);
        this.isolationEvidence = Objects.requireNonNull(isolationEvidence, "isolationEvidence");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    public Mono<PushGoldenDatasetPort.CorpusImportReceipt> importCorpus(
        UUID projectId,
        UUID goldenDatasetId,
        long expectedRevision,
        Instant sourceCreatedAt,
        ImportArtifact artifact,
        String idempotencyKey,
        UUID correlationId
    ) {
        return importCorpus(
            projectId, goldenDatasetId, expectedRevision, sourceCreatedAt,
            artifact, idempotencyKey, correlationId, null
        );
    }

    /**
     * Audits sealed control inputs using the same raw-lineage verification and
     * evaluator-consumed projections as source import. The authenticated caller
     * must load these rows from the exact immutable revision before invoking.
     * This method neither changes dataset state nor attests a revision CLEAN.
     */
    record ControlScreening(int index, String failureCode) {
    }

    /**
     * Incremental preparation only: never emits an approval-grade CLEAN receipt.
     */
    Mono<List<ControlScreening>> screenIndependentControlCandidates(UUID projectId, UUID goldenDatasetId,
                                                                    UUID controlDatasetId, UUID controlRevisionId, List<NormalizedContent> accepted,
                                                                    List<NormalizedContent> candidates, Instant cutoff) {
        if (accepted == null || candidates == null || candidates.isEmpty() || candidates.size() > 100
            || accepted.size() + candidates.size() > 10_000 || cutoff == null)
            return Mono.error(invalid("GOLDEN_CONTROL_GENERATION_SCOPE_INVALID"));
        return datasets.findFrozenInputBinding(projectId, goldenDatasetId)
            .switchIfEmpty(Mono.error(invalid("GOLDEN_DATASET_INPUT_BINDING_UNAVAILABLE")))
            .flatMap(binding -> {
                InputSelection selection = InputSelection.fromBinding(binding);
                return resolveReferences(projectId,
                    datasets.listControlIsolationReferences(projectId, goldenDatasetId, controlDatasetId, controlRevisionId, cutoff), selection, 8)
                    // Preparation runs outside the fenced commit transaction. Resolve
                    // immutable raw lineage with bounded connections, preserving order.
                    // The final transactional audit below deliberately stays sequential.
                    .collectList()
                    .publishOn(reactor.core.scheduler.Schedulers.boundedElastic())
                    .map(references -> {
                        // The project corpus is unchanged within this packet. Building its
                        // two exact indexes for every candidate repeats the largest CPU cost.
                        var indexedReferences = new IndexedReferences(references);
                        var retained = new ArrayList<>(accepted);
                        var result = new ArrayList<ControlScreening>();
                        for (int index = 0; index < candidates.size(); index++) {
                            var trial = new ArrayList<>(retained);
                            trial.add(candidates.get(index));
                            var source = new ArrayList<CorpusRow>();
                            for (int row = 0; row < trial.size(); row++)
                                source.add(new CorpusRow(row + 1, "control-" + row, trial.get(row), List.of("CONTROL")));
                            String code = null;
                            try {
                                var prepared = prepareRows(projectId, goldenDatasetId, controlRevisionId, source, selection);
                                var candidate = prepared.getLast();
                                // Previously accepted rows are never reassessed against every project reference for each new row.
                                // They are compared with the candidate; the final sealed audit still checks the complete revision.
                                var previous = prepared.subList(0, prepared.size() - 1);
                                var raw = new PushGoldenOverlapIndex(previous.stream().map(PreparedRow::nearFeatureIds).toList());
                                var projected = new PushGoldenOverlapIndex(previous.stream().map(row -> row.inputProjection().nearFeatureIds()).toList());
                                if (!analyzeOverlap(goldenDatasetId, List.of(candidate), indexedReferences).isEmpty()
                                    || raw.matches(candidate.nearFeatureIds()).values().stream().anyMatch(value -> value >= PushGoldenOverlapFingerprint.NEAR_MATCH_THRESHOLD)
                                    || projected.matches(candidate.inputProjection().nearFeatureIds()).values().stream().anyMatch(value -> value >= PushGoldenOverlapFingerprint.NEAR_MATCH_THRESHOLD))
                                    code = "GOLDEN_CONTROL_INPUT_NEAR_OVERLAP";
                            } catch (PushQualityFailure error) {
                                if (!Set.of("GOLDEN_DATASET_IMPORT_EXACT_OVERLAP", "GOLDEN_DATASET_IMPORT_NORMALIZED_OVERLAP",
                                    "GOLDEN_DATASET_IMPORT_SEMANTIC_OVERLAP", "GOLDEN_DATASET_IMPORT_TEMPLATE_OVERLAP",
                                    "GOLDEN_DATASET_SOURCE_INPUT_INCOMPLETE").contains(error.code())) throw error;
                                code = error.code();
                            }
                            result.add(new ControlScreening(index, code));
                            if (code == null) retained.add(candidates.get(index));
                        }
                        return List.copyOf(result);
                    });
            });
    }

    public Mono<JsonNode> auditIndependentControl(
        UUID projectId,
        UUID goldenDatasetId,
        UUID controlDatasetId,
        UUID controlRevisionId,
        List<NormalizedContent> inputs,
        Instant cutoff
    ) {
        if (projectId == null || goldenDatasetId == null
            || controlDatasetId == null || controlRevisionId == null
            || cutoff == null || inputs == null
            || inputs.size() < 120 || inputs.size() > 10_000
            || inputs.stream().anyMatch(Objects::isNull)
            || goldenDatasetId.equals(controlDatasetId)
            || cutoff.isAfter(clock.instant().plusSeconds(300))) {
            return Mono.error(invalid("GOLDEN_CONTROL_ISOLATION_SCOPE_INVALID"));
        }
        List<NormalizedContent> frozenInputs = List.copyOf(inputs);
        return datasets.findFrozenInputBinding(projectId, goldenDatasetId)
            .switchIfEmpty(Mono.error(new PushQualityFailure(
                CONFLICT, "GOLDEN_DATASET_INPUT_BINDING_UNAVAILABLE"
            )))
            .flatMap(binding -> {
                InputSelection selection = InputSelection.fromBinding(binding);
                List<CorpusRow> source = new ArrayList<>();
                for (int index = 0; index < frozenInputs.size(); index++) {
                    source.add(new CorpusRow(index + 1, "control-" + index,
                        frozenInputs.get(index), List.of("CONTROL")));
                }
                List<PreparedRow> rows = prepareRows(
                    projectId, goldenDatasetId, controlRevisionId, source,
                    selection
                );
                return resolveReferences(projectId, datasets.listControlIsolationReferences(
                    projectId, goldenDatasetId, controlDatasetId,
                    controlRevisionId, cutoff
                ), selection, 1)
                    .collectList()
                    .map(references -> {
                        if (!analyzeOverlap(goldenDatasetId, rows, references)
                            .isEmpty()) {
                            throw invalid("GOLDEN_CONTROL_INPUT_NEAR_OVERLAP");
                        }
                        List<Map<String, String>> scope = references.stream()
                            .map(reference -> Map.of(
                                "candidateKey", reference.reference()
                                    .candidateKey(),
                                "contentSha256", reference.contentSha256()
                            ))
                            .sorted(java.util.Comparator.comparing(
                                value -> value.get("candidateKey")
                            )).toList();
                        Map<String, Object> evidence = new LinkedHashMap<>();
                        evidence.put("schemaVersion",
                            "ai-operated-golden-control-isolation-evidence-v1");
                        evidence.put("projectId", projectId);
                        evidence.put("goldenDatasetId", goldenDatasetId);
                        evidence.put("controlDatasetId", controlDatasetId);
                        evidence.put("controlRevisionId", controlRevisionId);
                        evidence.put("sourceCount", rows.size());
                        evidence.put("referenceCount", references.size());
                        evidence.put("comparableReferenceCount",
                            references.stream().filter(reference ->
                                reference.inputProjection() != null).count());
                        evidence.put("inputHash", canonicalizer.sha256(
                            rows.stream().map(PreparedRow::contentSha256).toList()
                        ));
                        evidence.put("bindingHash", canonicalizer.sha256(binding));
                        evidence.put("referenceScopeHash", canonicalizer.sha256(scope));
                        evidence.put("analysisVersion",
                            "golden-evaluator-consumed-input-isolation-v1");
                        evidence.put("normalizationVersion",
                            PushGoldenOverlapFingerprint.NORMALIZATION_VERSION);
                        evidence.put("semanticVersion",
                            PushGoldenIsolationFingerprint.SEMANTIC_VERSION);
                        evidence.put("templateVersion",
                            PushGoldenIsolationFingerprint.TEMPLATE_VERSION);
                        evidence.put("nearMatchThreshold",
                            PushGoldenOverlapFingerprint.NEAR_MATCH_THRESHOLD);
                        evidence.put("checks", List.of("EXACT", "NORMALIZED",
                            "SEMANTIC", "TEMPLATE", "NEAR"));
                        evidence.put("status", "PASSED");
                        evidence.put("containsSourceContent", false);
                        return mapper.valueToTree(evidence);
                    });
            });
    }

    /** Project-wide strict audit for a standalone temporal HELD_OUT revision. */
    public Mono<JsonNode> auditStandaloneIndependentControl(
        UUID projectId,
        UUID profilePublicationId,
        JsonNode exactPublicationBinding,
        UUID controlDatasetId,
        UUID controlRevisionId,
        List<NormalizedContent> inputs,
        Instant cutoff
    ) {
        if (projectId == null || profilePublicationId == null
            || exactPublicationBinding == null
            || !exactPublicationBinding.isObject()
            || controlDatasetId == null || controlRevisionId == null
            || cutoff == null || inputs == null || inputs.size() < 120
            || inputs.size() > 10_000
            || inputs.stream().anyMatch(Objects::isNull)
            || cutoff.isAfter(clock.instant().plusSeconds(300))) {
            return Mono.error(invalid(
                "PUSH_DATASET_CONTROL_ISOLATION_SCOPE_INVALID"
            ));
        }
        List<NormalizedContent> frozenInputs = List.copyOf(inputs);
        return Mono.defer(() -> {
            InputSelection selection = InputSelection
                .fromStandalonePublicationBinding(exactPublicationBinding);
            List<CorpusRow> source = new ArrayList<>(frozenInputs.size());
            for (int index = 0; index < frozenInputs.size(); index++) {
                source.add(new CorpusRow(index + 1,
                    "control-item:" + (index + 1), frozenInputs.get(index),
                    List.of("CONTROL")));
            }
            List<PreparedRow> rows = prepareRows(projectId, controlDatasetId,
                controlRevisionId, source, selection);
            String bindingHash = canonicalizer.sha256(exactPublicationBinding);
            return resolveReferences(projectId,
                datasets.listStandaloneControlIsolationReferences(
                    projectId, controlDatasetId, controlRevisionId, cutoff
                ), selection, 1, true)
                .collectList()
                .map(references -> {
                    if (!analyzeOverlap(controlDatasetId, rows, references)
                        .isEmpty()) {
                        throw invalid("PUSH_DATASET_CONTROL_INPUT_OVERLAP");
                    }
                    List<Map<String, String>> scope = references.stream()
                        .map(reference -> Map.of(
                            "candidateKey", reference.reference()
                                .candidateKey(),
                            "contentSha256", reference.contentSha256()
                        ))
                        .sorted(java.util.Comparator.comparing(
                            value -> value.get("candidateKey")
                        )).toList();
                    Map<String, Object> evidence = new LinkedHashMap<>();
                    evidence.put("schemaVersion",
                        "push-dataset-independent-control-isolation-v1");
                    evidence.put("projectId", projectId);
                    evidence.put("profilePublicationId",
                        profilePublicationId);
                    evidence.put("controlDatasetId", controlDatasetId);
                    evidence.put("controlRevisionId", controlRevisionId);
                    evidence.put("sourceCutoffAt", cutoff.toString());
                    evidence.put("sourceCount", rows.size());
                    evidence.put("referenceCount", references.size());
                    evidence.put("comparableReferenceCount",
                        references.stream().filter(reference ->
                            reference.inputProjection() != null).count());
                    evidence.put("inputHash", canonicalizer.sha256(
                        rows.stream().map(PreparedRow::contentSha256).toList()
                    ));
                    evidence.put("bindingHash", bindingHash);
                    evidence.put("referenceScopeHash", canonicalizer.sha256(
                        scope));
                    evidence.put("analysisVersion",
                        "project-wide-evaluator-consumed-input-isolation-v1");
                    evidence.put("normalizationVersion",
                        PushGoldenOverlapFingerprint.NORMALIZATION_VERSION);
                    evidence.put("semanticVersion",
                        PushGoldenIsolationFingerprint.SEMANTIC_VERSION);
                    evidence.put("templateVersion",
                        PushGoldenIsolationFingerprint.TEMPLATE_VERSION);
                    evidence.put("nearMatchThreshold",
                        PushGoldenOverlapFingerprint.NEAR_MATCH_THRESHOLD);
                    evidence.put("checks", List.of("EXACT", "NORMALIZED",
                        "SEMANTIC", "TEMPLATE", "NEAR"));
                    evidence.put("status", "PASSED");
                    evidence.put("containsSourceContent", false);
                    return mapper.valueToTree(evidence);
                });
        });
    }

    public Mono<PushGoldenDatasetPort.CorpusImportReceipt> importCorpus(
        UUID projectId,
        UUID goldenDatasetId,
        long expectedRevision,
        Instant sourceCreatedAt,
        ImportArtifact artifact,
        String idempotencyKey,
        UUID correlationId,
        PushGoldenAiExecution aiExecution
    ) {
        if (goldenDatasetId == null || expectedRevision < 1) {
            return Mono.error(new PushQualityFailure(
                BAD_REQUEST, "GOLDEN_DATASET_REVISION_INVALID"
            ));
        }
        if (sourceCreatedAt == null) {
            return Mono.error(new PushQualityFailure(
                BAD_REQUEST, "GOLDEN_DATASET_SOURCE_CREATED_AT_REQUIRED"
            ));
        }
        if (artifact == null) {
            return Mono.error(new PushQualityFailure(
                BAD_REQUEST, "GOLDEN_DATASET_CORPUS_FILE_REQUIRED"
            ));
        }
        String key = idempotencyKey(idempotencyKey);
        String filename = filename(artifact.filename());
        return projects.requireProjectAccess(projectId)
            .flatMap(identity -> permissions.require(PUSH_QUALITY_GOLDEN_CURATE)
                .thenReturn(identity))
            .flatMap(identity -> datasets.findImportDataset(
                    projectId, goldenDatasetId
                )
                .switchIfEmpty(Mono.error(new PushQualityFailure(
                    NOT_FOUND, "GOLDEN_DATASET_NOT_FOUND"
                )))
                .flatMap(dataset -> readArtifact(artifact.content())
                    .flatMap(bytes -> parseArtifact(
                        filename, bytes, sourceCreatedAt
                    ))
                    .flatMap(parsed -> datasets.findStoredCorpusImport(
                            projectId, goldenDatasetId, sha256(key)
                        )
                        .flatMap(stored -> replayStoredImport(
                            identity, dataset, expectedRevision, key,
                            correlationId, parsed, aiExecution, stored
                        ))
                        .switchIfEmpty(Mono.defer(() -> validateDataset(
                            dataset, expectedRevision, sourceCreatedAt
                        )
                            .then(Mono.defer(() -> prepareImport(
                                identity, dataset, expectedRevision, key,
                                correlationId, parsed, aiExecution
                            ))))))));
    }

    private Mono<PushGoldenDatasetPort.CorpusImportReceipt> replayStoredImport(
        PushActor identity,
        PushGoldenDatasetPort.ImportDataset dataset,
        long expectedRevision,
        String idempotencyKey,
        UUID correlationId,
        ParsedArtifact parsed,
        PushGoldenAiExecution execution,
        PushGoldenDatasetPort.StoredCorpusImport stored
    ) {
        JsonNode manifest = stored.importManifest();
        String keyHash = sha256(idempotencyKey);
        UUID importId = PushStableIds.forFact(
            dataset.id(), "golden-dataset-corpus-import", keyHash
        );
        Map<String, Object> request = new LinkedHashMap<>();
        request.put("schemaVersion", "push-quality-golden-dataset-import-command-v1");
        request.put("goldenDatasetId", dataset.id());
        request.put("evaluatorCode", dataset.evaluatorCode());
        request.put("expectedRevision", expectedRevision);
        request.put("manifest", manifest);
        String fingerprint = canonicalizer.sha256(request);
        boolean actorMatches = execution == null
            ? stored.aiExecution() == null
              && stored.importedByUserId().equals(actorUserId(identity))
              && stored.importedBy().equals(actor(identity))
            : execution.equals(stored.aiExecution())
              && actorUserId(identity).equals(stored.initiatedByUserId());
        if (!importId.equals(stored.id()) || !actorMatches
            || !fingerprint.equals(stored.requestFingerprint())
            || !IMPORT_MANIFEST_VERSION.equals(manifest.path("schemaVersion").asText())
            || !dataset.projectId().toString().equals(manifest.path("projectId").asText())
            || !dataset.id().toString().equals(manifest.path("goldenDatasetId").asText())
            || !dataset.evaluatorCode().equals(manifest.path("evaluatorCode").asText())
            || !importId.toString().equals(manifest.path("importId").asText())
            || !dataset.sourceCutoffAt().toString().equals(manifest.path("sourceCutoffAt").asText())
            || !parsed.sourceCreatedAt().toString().equals(manifest.path("sourceCreatedAt").asText())
            || !parsed.filename().equals(manifest.path("artifactName").asText())
            || !parsed.sha256().equals(manifest.path("artifactSha256").asText())
            || parsed.bytes().length != manifest.path("artifactSizeBytes").asLong(-1)
            || parsed.rows().size() != manifest.path("rowCount").asInt(-1)) {
            return Mono.error(new PushQualityFailure(
                CONFLICT, "GOLDEN_DATASET_IMPORT_IDEMPOTENCY_KEY_REUSED"
            ));
        }
        // Replay the original immutable manifest, not today's reference scope.
        // The repository still verifies the active AI grant/initiator and its
        // sealed execution receipt before returning the original import event.
        return datasets.importCorpus(new PushGoldenDatasetPort.ImportCorpus(
            importId,
            PushStableIds.forFact(dataset.id(), "golden-dataset-event",
                "CORPUS_IMPORTED:" + fingerprint),
            dataset.id(), dataset.projectId(), dataset.evaluatorCode(),
            expectedRevision, parsed.filename(), parsed.sha256(), parsed.bytes().length,
            stored.artifactLocator(), parsed.sourceCreatedAt(), manifest,
            fingerprint, keyHash, actor(identity), actorUserId(identity),
            correlationId == null ? UUID.randomUUID() : correlationId,
            clock.instant(), List.of(), List.of(), execution
        )).switchIfEmpty(Mono.error(new PushQualityFailure(
            CONFLICT, "GOLDEN_DATASET_IMPORT_CONFLICT_OR_STALE"
        )));
    }

    /**
     * Returns the oracle-free overlap queue of one exact evaluator dataset.
     */
    public Flux<PushGoldenDatasetPort.DatasetOverlapCandidate>
    overlapCandidates(
        UUID projectId,
        UUID goldenDatasetId,
        boolean pendingOnly
    ) {
        if (goldenDatasetId == null) {
            return Flux.error(new PushQualityFailure(
                BAD_REQUEST, "GOLDEN_DATASET_ID_REQUIRED"
            ));
        }
        return projects.requireProjectAccess(projectId)
            .then(permissions.require(PUSH_QUALITY_EVALUATION_READ))
            .then(datasets.findImportDataset(projectId, goldenDatasetId)
                .switchIfEmpty(Mono.error(new PushQualityFailure(
                    NOT_FOUND, "GOLDEN_DATASET_NOT_FOUND"
                ))))
            .thenMany(datasets.listOverlapCandidates(
                projectId, goldenDatasetId, pendingOnly
            ));
    }

    /**
     * Records one append-only curator decision without touching a sibling
     * evaluator dataset.
     */
    public Mono<PushGoldenDatasetPort.DatasetOverlapDecision> reviewOverlap(
        UUID projectId,
        UUID goldenDatasetId,
        UUID candidateId,
        long expectedCandidateRevision,
        String decision,
        String rationale,
        String idempotencyKey,
        UUID correlationId
    ) {
        return reviewOverlap(
            projectId, goldenDatasetId, candidateId,
            expectedCandidateRevision, decision, rationale,
            idempotencyKey, correlationId, null
        );
    }

    public Mono<PushGoldenDatasetPort.DatasetOverlapDecision> reviewOverlap(
        UUID projectId,
        UUID goldenDatasetId,
        UUID candidateId,
        long expectedCandidateRevision,
        String decision,
        String rationale,
        String idempotencyKey,
        UUID correlationId,
        PushGoldenAiExecution aiExecution
    ) {
        if (goldenDatasetId == null || candidateId == null) {
            return Mono.error(new PushQualityFailure(
                BAD_REQUEST, "GOLDEN_DATASET_OVERLAP_SCOPE_INVALID"
            ));
        }
        if (expectedCandidateRevision < 1) {
            return Mono.error(new PushQualityFailure(
                BAD_REQUEST, "GOLDEN_DATASET_OVERLAP_REVISION_INVALID"
            ));
        }
        String normalizedDecision = required(
            decision, "overlap_decision", 40
        ).toUpperCase(java.util.Locale.ROOT);
        if (!Set.of("ACCEPT_NOT_DUPLICATE", "EXCLUDE_DUPLICATE")
            .contains(normalizedDecision)) {
            return Mono.error(new PushQualityFailure(
                BAD_REQUEST, "GOLDEN_DATASET_OVERLAP_DECISION_INVALID"
            ));
        }
        String normalizedRationale = required(
            rationale, "overlap_rationale", 2000
        );
        if (normalizedRationale.length() < 10) {
            return Mono.error(new PushQualityFailure(
                BAD_REQUEST, "GOLDEN_DATASET_OVERLAP_RATIONALE_INVALID"
            ));
        }
        String key = idempotencyKey(idempotencyKey);
        return projects.requireProjectAccess(projectId)
            .flatMap(identity -> permissions.require(PUSH_QUALITY_GOLDEN_CURATE)
                .thenReturn(identity))
            .flatMap(identity -> datasets.findOverlapCandidate(
                    projectId, goldenDatasetId, candidateId
                )
                .switchIfEmpty(Mono.error(new PushQualityFailure(
                    NOT_FOUND, "GOLDEN_DATASET_OVERLAP_CANDIDATE_NOT_FOUND"
                )))
                .flatMap(candidate -> Mono.defer(() -> {
                    Instant reviewedAt = clock.instant();
                    String keyHash = sha256(key);
                    Map<String, Object> snapshot = new LinkedHashMap<>();
                    snapshot.put("schemaVersion",
                        "push-quality-golden-dataset-overlap-review-v1");
                    snapshot.put("projectId", projectId);
                    snapshot.put("goldenDatasetId", goldenDatasetId);
                    snapshot.put("evaluatorCode", candidate.evaluatorCode());
                    snapshot.put("candidateId", candidateId);
                    snapshot.put("sourceItemId", candidate.sourceItemId());
                    snapshot.put("expectedCandidateRevision",
                        expectedCandidateRevision);
                    snapshot.put("decision", normalizedDecision);
                    snapshot.put("rationale", normalizedRationale);
                    snapshot.put("idempotencyKeyHash", keyHash);
                    String fingerprint = canonicalizer.sha256(snapshot);
                    snapshot.put("requestFingerprint", fingerprint);
                    UUID reviewId = PushStableIds.forFact(
                        candidateId, "golden-dataset-overlap-review",
                        fingerprint
                    );
                    UUID eventId = PushStableIds.forFact(
                        reviewId, "golden-dataset-event",
                        "OVERLAP_REVIEWED"
                    );
                    return datasets.reviewOverlap(
                        new PushGoldenDatasetPort.ReviewOverlap(
                            reviewId, eventId, projectId, goldenDatasetId,
                            candidateId, expectedCandidateRevision,
                            normalizedDecision, normalizedRationale,
                            mapper.valueToTree(snapshot), fingerprint,
                            keyHash, actor(identity), actorUserId(identity),
                            correlationId == null ? UUID.randomUUID()
                                : correlationId,
                            reviewedAt, aiExecution
                        )
                    );
                })));
    }

    public Mono<PushGoldenDatasetPort.DatasetCorpusAttestation> attestCorpus(
        UUID projectId,
        UUID goldenDatasetId,
        long expectedRevision,
        String targetStatus,
        String reasonCode,
        String rationale,
        com.fasterxml.jackson.databind.JsonNode supportingEvidence,
        String idempotencyKey,
        UUID correlationId
    ) {
        return attestCorpus(
            projectId, goldenDatasetId, expectedRevision, targetStatus,
            reasonCode, rationale, supportingEvidence, idempotencyKey,
            correlationId, null
        );
    }

    public Mono<PushGoldenDatasetPort.DatasetCorpusAttestation> attestCorpus(
        UUID projectId,
        UUID goldenDatasetId,
        long expectedRevision,
        String targetStatus,
        String reasonCode,
        String rationale,
        com.fasterxml.jackson.databind.JsonNode supportingEvidence,
        String idempotencyKey,
        UUID correlationId,
        PushGoldenAiExecution aiExecution
    ) {
        if (goldenDatasetId == null || expectedRevision < 1) {
            return Mono.error(new PushQualityFailure(
                BAD_REQUEST, "GOLDEN_DATASET_ATTESTATION_REVISION_INVALID"
            ));
        }
        String target = required(
            targetStatus, "attestation_target_status", 24
        ).toUpperCase(java.util.Locale.ROOT);
        if (!Set.of("CLEAN", "CONTAMINATED").contains(target)) {
            return Mono.error(new PushQualityFailure(
                BAD_REQUEST, "GOLDEN_DATASET_ATTESTATION_STATUS_INVALID"
            ));
        }
        String reason = required(
            reasonCode, "attestation_reason_code", 160
        ).toUpperCase(java.util.Locale.ROOT);
        if (!REASON_CODE.matcher(reason).matches()) {
            return Mono.error(new PushQualityFailure(
                BAD_REQUEST, "GOLDEN_DATASET_ATTESTATION_REASON_INVALID"
            ));
        }
        String normalizedRationale = required(
            rationale, "attestation_rationale", 2000
        );
        if (normalizedRationale.length() < 10) {
            return Mono.error(new PushQualityFailure(
                BAD_REQUEST, "GOLDEN_DATASET_ATTESTATION_RATIONALE_INVALID"
            ));
        }
        if (supportingEvidence == null || !supportingEvidence.isObject()) {
            return Mono.error(new PushQualityFailure(
                BAD_REQUEST, "GOLDEN_DATASET_ATTESTATION_EVIDENCE_INVALID"
            ));
        }
        String key = idempotencyKey(idempotencyKey);
        return projects.requireProjectAccess(projectId)
            .flatMap(identity -> permissions.require(PUSH_QUALITY_GOLDEN_CURATE)
                .thenReturn(identity))
            .flatMap(identity -> datasets.findImportDataset(
                    projectId, goldenDatasetId
                )
                .switchIfEmpty(Mono.error(new PushQualityFailure(
                    NOT_FOUND, "GOLDEN_DATASET_NOT_FOUND"
                )))
                .flatMap(dataset -> {
                    boolean possibleReplay = dataset.latestAttestationId()
                        != null
                        && target.equals(dataset.contaminationStatus())
                        && dataset.aggregateRevision() > expectedRevision;
                    if (!Set.of(
                        "CORPUS_IMPORTED", "LABELING",
                        "INSUFFICIENT_EVIDENCE", "READY_TO_PUBLISH"
                    ).contains(dataset.status()) && !possibleReplay) {
                        return Mono.error(new PushQualityFailure(
                            CONFLICT,
                            "GOLDEN_DATASET_ATTESTATION_STATUS_CONFLICT"
                        ));
                    }
                    if (dataset.aggregateRevision() != expectedRevision
                        && !possibleReplay) {
                        return Mono.error(new PushQualityFailure(
                            CONFLICT,
                            "GOLDEN_DATASET_ATTESTATION_REVISION_CONFLICT"
                        ));
                    }
                    if ("CLEAN".equals(target)
                        && (dataset.sourceManifestHash() == null
                        || dataset.sourceItemCount()
                        < dataset.requiredTarget()
                        || !"PASS".equals(dataset.overlapStatus())
                        || dataset.pendingOverlapCount() != 0)) {
                        return Mono.error(new PushQualityFailure(
                            CONFLICT,
                            "GOLDEN_DATASET_CLEAN_EVIDENCE_INCOMPLETE"
                        ));
                    }
                    Instant occurredAt = clock.instant();
                    String keyHash = sha256(key);
                    Map<String, Object> evidence = new LinkedHashMap<>();
                    evidence.put("schemaVersion",
                        "push-quality-golden-dataset-attestation-evidence-v1");
                    evidence.put("projectId", projectId);
                    evidence.put("goldenDatasetId", goldenDatasetId);
                    evidence.put("evaluatorCode", dataset.evaluatorCode());
                    evidence.put("sourceManifestHash",
                        dataset.sourceManifestHash());
                    evidence.put("sourceItemCount", dataset.sourceItemCount());
                    evidence.put("overlapStatus", dataset.overlapStatus());
                    evidence.put("pendingOverlapCount",
                        dataset.pendingOverlapCount());
                    evidence.put("supportingEvidence", supportingEvidence);
                    Map<String, Object> request = new LinkedHashMap<>();
                    request.put("schemaVersion",
                        "push-quality-golden-dataset-attestation-command-v1");
                    request.put("goldenDatasetId", goldenDatasetId);
                    request.put("evaluatorCode", dataset.evaluatorCode());
                    request.put("expectedRevision", expectedRevision);
                    request.put("targetStatus", target);
                    request.put("reasonCode", reason);
                    request.put("rationale", normalizedRationale);
                    request.put("evidence", evidence);
                    request.put("idempotencyKeyHash", keyHash);
                    String fingerprint = canonicalizer.sha256(request);
                    UUID attestationId = PushStableIds.forFact(
                        goldenDatasetId, "golden-dataset-attestation", keyHash
                    );
                    UUID eventId = PushStableIds.forFact(
                        attestationId, "golden-dataset-event", "ATTESTED"
                    );
                    return datasets.attestCorpus(
                        new PushGoldenDatasetPort.AttestCorpus(
                            attestationId, eventId, projectId,
                            goldenDatasetId, expectedRevision, target, reason,
                            normalizedRationale, mapper.valueToTree(evidence),
                            fingerprint, keyHash, actor(identity),
                            actorUserId(identity),
                            correlationId == null ? UUID.randomUUID()
                                : correlationId,
                            occurredAt, aiExecution
                        )
                    );
                }));
    }

    public Mono<PushGoldenDatasetPort.FrozenCorpus> freezeCorpus(
        UUID projectId,
        UUID goldenDatasetId,
        long expectedRevision,
        String idempotencyKey,
        UUID correlationId
    ) {
        return freezeCorpus(
            projectId, goldenDatasetId, expectedRevision, idempotencyKey,
            correlationId, null
        );
    }

    public Mono<PushGoldenDatasetPort.FrozenCorpus> freezeCorpus(
        UUID projectId,
        UUID goldenDatasetId,
        long expectedRevision,
        String idempotencyKey,
        UUID correlationId,
        PushGoldenAiExecution aiExecution
    ) {
        if (goldenDatasetId == null || expectedRevision < 1) {
            return Mono.error(new PushQualityFailure(
                BAD_REQUEST, "GOLDEN_DATASET_FREEZE_REVISION_INVALID"
            ));
        }
        String key = idempotencyKey(idempotencyKey);
        return projects.requireProjectAccess(projectId)
            .flatMap(identity -> permissions.require(PUSH_QUALITY_GOLDEN_CURATE)
                .thenReturn(identity))
            .flatMap(identity -> datasets.findImportDataset(
                    projectId, goldenDatasetId
                )
                .switchIfEmpty(Mono.error(new PushQualityFailure(
                    NOT_FOUND, "GOLDEN_DATASET_NOT_FOUND"
                )))
                .flatMap(dataset -> {
                    if (!Set.of("CORPUS_IMPORTED", "CORPUS_FROZEN")
                        .contains(dataset.status())) {
                        return Mono.error(new PushQualityFailure(
                            CONFLICT, "GOLDEN_DATASET_FREEZE_STATUS_CONFLICT"
                        ));
                    }
                    if (dataset.aggregateRevision() != expectedRevision
                        && !"CORPUS_FROZEN".equals(dataset.status())) {
                        return Mono.error(new PushQualityFailure(
                            CONFLICT,
                            "GOLDEN_DATASET_FREEZE_REVISION_CONFLICT"
                        ));
                    }
                    String keyHash = sha256(key);
                    Map<String, Object> request = new LinkedHashMap<>();
                    request.put("schemaVersion",
                        "push-quality-golden-dataset-freeze-command-v1");
                    request.put("goldenDatasetId", goldenDatasetId);
                    request.put("evaluatorCode", dataset.evaluatorCode());
                    request.put("expectedRevision", expectedRevision);
                    request.put("idempotencyKeyHash", keyHash);
                    String fingerprint = canonicalizer.sha256(request);
                    UUID eventId = PushStableIds.forFact(
                        goldenDatasetId, "golden-dataset-event",
                        "CORPUS_FROZEN:" + fingerprint
                    );
                    return datasets.freezeCorpus(
                        new PushGoldenDatasetPort.FreezeCorpus(
                            eventId, projectId, goldenDatasetId,
                            expectedRevision, fingerprint, keyHash,
                            actor(identity), actorUserId(identity),
                            correlationId == null ? UUID.randomUUID()
                                : correlationId,
                            clock.instant(), aiExecution
                        )
                    );
                }));
    }

    private Mono<Void> validateDataset(
        PushGoldenDatasetPort.ImportDataset dataset,
        long expectedRevision,
        Instant sourceCreatedAt
    ) {
        if (!Set.of(
                "REGISTRY_FROZEN", "CORPUS_IMPORTED", "INSUFFICIENT_EVIDENCE"
            )
            .contains(dataset.status())) {
            return Mono.error(new PushQualityFailure(
                CONFLICT, "GOLDEN_DATASET_IMPORT_NOT_FROZEN_OR_REPLAY"
            ));
        }
        if (dataset.sourceCutoffAt() == null
            || !sourceCreatedAt.isAfter(dataset.sourceCutoffAt())) {
            return Mono.error(new PushQualityFailure(
                CONFLICT, "GOLDEN_DATASET_IMPORT_SOURCE_NOT_AFTER_CUTOFF"
            ));
        }
        if (sourceCreatedAt.isAfter(clock.instant().plusSeconds(300))) {
            return Mono.error(new PushQualityFailure(
                BAD_REQUEST, "GOLDEN_DATASET_SOURCE_CREATED_AT_IN_FUTURE"
            ));
        }
        if (dataset.aggregateRevision() != expectedRevision
            && "REGISTRY_FROZEN".equals(dataset.status())) {
            return Mono.error(new PushQualityFailure(
                CONFLICT, "GOLDEN_DATASET_IMPORT_STALE"
            ));
        }
        return Mono.empty();
    }

    private Mono<PushGoldenDatasetPort.CorpusImportReceipt> prepareImport(
        PushActor identity,
        PushGoldenDatasetPort.ImportDataset dataset,
        long expectedRevision,
        String idempotencyKey,
        UUID correlationId,
        ParsedArtifact parsed,
        PushGoldenAiExecution aiExecution
    ) {
        int rowCount = parsed.rows().size();
        boolean currentCommand = dataset.aggregateRevision()
            == expectedRevision;
        boolean initialCommand = currentCommand
            && "REGISTRY_FROZEN".equals(dataset.status());
        if (rowCount < 1 || rowCount > dataset.maximumTarget()
            || initialCommand && rowCount < dataset.requiredTarget()
            || currentCommand
            && dataset.sourceItemCount() + rowCount
            > dataset.maximumTarget()) {
            return Mono.error(new PushQualityFailure(
                BAD_REQUEST, "GOLDEN_DATASET_IMPORT_ROW_COUNT_OUT_OF_RANGE"
            ));
        }
        String keyHash = sha256(idempotencyKey);
        UUID importId = PushStableIds.forFact(
            dataset.id(), "golden-dataset-corpus-import", keyHash
        );
        return datasets.findFrozenInputBinding(dataset.projectId(), dataset.id())
            .switchIfEmpty(Mono.error(new PushQualityFailure(
                CONFLICT, "GOLDEN_DATASET_INPUT_BINDING_UNAVAILABLE"
            )))
            .map(InputSelection::fromBinding)
            .flatMap(selection -> {
                List<PreparedRow> rows = prepareRows(
                    dataset.projectId(), dataset.id(), importId,
                    parsed.rows(), selection
                );
                return resolveReferences(dataset.projectId(), datasets.listIsolationReferences(
                    dataset.projectId(), dataset.id(),
                    dataset.sourceCutoffAt()
                ), selection, 1)
                    .collectList()
                    .flatMap(references -> persistResolved(
                        identity, dataset, expectedRevision, idempotencyKey,
                        correlationId, parsed, importId, rows, references,
                        aiExecution
                    ));
            });
    }

    private Mono<PushGoldenDatasetPort.CorpusImportReceipt> persistResolved(
        PushActor identity,
        PushGoldenDatasetPort.ImportDataset dataset,
        long expectedRevision,
        String idempotencyKey,
        UUID correlationId,
        ParsedArtifact parsed,
        UUID importId,
        List<PreparedRow> rows,
        List<ResolvedReference> references,
        PushGoldenAiExecution aiExecution
    ) {
        List<PushGoldenDatasetPort.OverlapCandidate> overlaps =
            analyzeOverlap(dataset.id(), rows, references);
        Set<UUID> nearSources = new HashSet<>();
        overlaps.forEach(value -> nearSources.add(value.sourceItemId()));
        return artifacts.storeGoldenDatasetImport(
                dataset.projectId(), dataset.id(), importId, parsed.bytes()
            )
            .map(stored -> verifyImportArtifact(
                stored, dataset, importId, parsed
            ))
            .flatMap(importLocator -> Flux.fromIterable(rows)
                .concatMap(row -> artifacts.storeGoldenDatasetSource(
                        dataset.projectId(), dataset.id(), row.id(),
                        row.content()
                    )
                    .map(stored -> new PushGoldenDatasetPort.ImportSourceItem(
                        row.id(), row.ordinal(), row.sourceKey(),
                        parsed.sourceCreatedAt(),
                        verifySourceArtifact(stored, dataset, row),
                        row.contentSha256(), row.normalizedSha256(),
                        row.semanticFingerprint(),
                        row.templateFamilyFingerprint(),
                        mapper.valueToTree(row.sliceCodes()),
                        nearSources.contains(row.id())
                    )), 1)
                .collectList()
                .flatMap(storedRows -> persistImport(
                    identity, dataset, expectedRevision, idempotencyKey,
                    correlationId, parsed, importId, importLocator, rows,
                    storedRows, overlaps, aiExecution
                )));
    }

    private Mono<PushGoldenDatasetPort.CorpusImportReceipt> persistImport(
        PushActor identity,
        PushGoldenDatasetPort.ImportDataset dataset,
        long expectedRevision,
        String idempotencyKey,
        UUID correlationId,
        ParsedArtifact parsed,
        UUID importId,
        String importLocator,
        List<PreparedRow> rows,
        List<PushGoldenDatasetPort.ImportSourceItem> storedRows,
        List<PushGoldenDatasetPort.OverlapCandidate> overlaps,
        PushGoldenAiExecution aiExecution
    ) {
        Map<String, Object> manifest = manifest(
            dataset, parsed, importId, rows, overlaps
        );
        Map<String, Object> request = new LinkedHashMap<>();
        request.put("schemaVersion",
            "push-quality-golden-dataset-import-command-v1");
        request.put("goldenDatasetId", dataset.id());
        request.put("evaluatorCode", dataset.evaluatorCode());
        request.put("expectedRevision", expectedRevision);
        request.put("manifest", manifest);
        String requestFingerprint = canonicalizer.sha256(request);
        UUID actorUserId = actorUserId(identity);
        return datasets.importCorpus(new PushGoldenDatasetPort.ImportCorpus(
            importId,
            PushStableIds.forFact(
                dataset.id(), "golden-dataset-event",
                "CORPUS_IMPORTED:" + requestFingerprint
            ),
            dataset.id(), dataset.projectId(), dataset.evaluatorCode(),
            expectedRevision, parsed.filename(), parsed.sha256(),
            parsed.bytes().length, importLocator, parsed.sourceCreatedAt(),
            mapper.valueToTree(manifest), requestFingerprint,
            sha256(idempotencyKey), actor(identity), actorUserId,
            correlationId == null ? UUID.randomUUID() : correlationId,
            clock.instant(), storedRows, overlaps, aiExecution
        )).switchIfEmpty(Mono.error(new PushQualityFailure(
            CONFLICT, "GOLDEN_DATASET_IMPORT_CONFLICT_OR_STALE"
        )));
    }

    private List<PreparedRow> prepareRows(
        UUID projectId,
        UUID goldenDatasetId,
        UUID importId,
        List<CorpusRow> source,
        InputSelection selection
    ) {
        List<PreparedRow> rows = new ArrayList<>(source.size());
        Set<Integer> ordinals = new HashSet<>();
        Set<String> sourceKeys = new HashSet<>();
        Set<String> exact = new HashSet<>();
        Set<String> normalized = new HashSet<>();
        Set<String> semantic = new HashSet<>();
        Set<String> templates = new HashSet<>();
        Set<String> inputExact = new HashSet<>();
        Set<String> inputNormalized = new HashSet<>();
        Set<String> inputSemantic = new HashSet<>();
        Set<String> inputTemplates = new HashSet<>();
        for (CorpusRow row : source) {
            if (row == null || row.ordinal() < 1 || row.content() == null) {
                throw invalid("GOLDEN_DATASET_IMPORT_ROW_INVALID");
            }
            String sourceKey = required(row.sourceKey(), "sourceKey", 240);
            List<String> slices = normalizeSlices(row.sliceCodes());
            var evidence = PushGoldenIsolationEvidenceBuilder.build(
                projectId, row.content());
            var full = evidence.full();
            String contentHash = full.exact();
            String normalizedHash = full.normalized();
            String semanticHash = full.semantic();
            String templateHash = full.template();
            if (!ordinals.add(row.ordinal()) || !sourceKeys.add(sourceKey)) {
                throw invalid(
                    "GOLDEN_DATASET_IMPORT_SOURCE_KEYS_NOT_UNIQUE"
                );
            }
            if (!exact.add(contentHash)) {
                throw invalid("GOLDEN_DATASET_IMPORT_EXACT_OVERLAP");
            }
            if (!normalized.add(normalizedHash)) {
                throw invalid("GOLDEN_DATASET_IMPORT_NORMALIZED_OVERLAP");
            }
            if (!semantic.add(semanticHash)) {
                throw invalid("GOLDEN_DATASET_IMPORT_SEMANTIC_OVERLAP");
            }
            if (!templates.add(templateHash)) {
                throw invalid("GOLDEN_DATASET_IMPORT_TEMPLATE_OVERLAP");
            }
            InputProjection projected = selection.project(evidence);
            if (projected == null) {
                throw invalid("GOLDEN_DATASET_SOURCE_INPUT_INCOMPLETE");
            }
            if (!inputExact.add(projected.exact())) {
                throw invalid("GOLDEN_DATASET_IMPORT_EXACT_OVERLAP");
            }
            if (!inputNormalized.add(projected.normalized())) {
                throw invalid("GOLDEN_DATASET_IMPORT_NORMALIZED_OVERLAP");
            }
            if (!inputSemantic.add(projected.semantic())) {
                throw invalid("GOLDEN_DATASET_IMPORT_SEMANTIC_OVERLAP");
            }
            if (!inputTemplates.add(projected.template())) {
                throw invalid("GOLDEN_DATASET_IMPORT_TEMPLATE_OVERLAP");
            }
            UUID rowId = PushStableIds.forFact(
                goldenDatasetId, "golden-dataset-source-item",
                importId + ":" + row.ordinal() + ":" + sourceKey
            );
            rows.add(new PreparedRow(
                rowId, row.ordinal(), sourceKey, row.content(), contentHash,
                normalizedHash, semanticHash, templateHash,
                full.nearFeatureIds(), projected, slices
            ));
        }
        rows.sort(java.util.Comparator.comparingInt(PreparedRow::ordinal));
        return List.copyOf(rows);
    }

    private List<PushGoldenDatasetPort.OverlapCandidate> analyzeOverlap(
        UUID goldenDatasetId,
        List<PreparedRow> rows,
        List<ResolvedReference> references
    ) {
        return analyzeOverlap(goldenDatasetId, rows, new IndexedReferences(references));
    }

    private List<PushGoldenDatasetPort.OverlapCandidate> analyzeOverlap(
        UUID goldenDatasetId,
        List<PreparedRow> rows,
        IndexedReferences references
    ) {
        List<PushGoldenDatasetPort.OverlapCandidate> result =
            new ArrayList<>();
        List<Set<String>> rawFeatures = new ArrayList<>();
        List<Set<String>> projectedFeatures = new ArrayList<>();
        for (PreparedRow row : rows) {
            rawFeatures.add(row.nearFeatureIds());
            projectedFeatures.add(row.inputProjection().nearFeatureIds());
        }
        var rawIndex = new PushGoldenOverlapIndex(rawFeatures);
        var projectedIndex = new PushGoldenOverlapIndex(projectedFeatures);
        for (int sourceIndex = 0; sourceIndex < rows.size(); sourceIndex++) {
            PreparedRow source = rows.get(sourceIndex);
            for (ResolvedReference reference : references.values()) {
                rejectHardOverlap(source, reference);
            }
            Map<Integer, Double> matches = rawIndex.matches(
                rawFeatures.get(sourceIndex)
            );
            projectedIndex.matches(projectedFeatures.get(sourceIndex))
                .forEach((index, similarity) -> matches.merge(
                    index, similarity, Math::max
                ));
            // Each index uses a consistent total feature order and verifies full
            // Jaccard for every retained pair; splitting scopes loses no matches.
            references.raw().matches(source.nearFeatureIds()).forEach((index, similarity) ->
                matches.merge(rows.size() + index, similarity, Math::max));
            references.projected().matches(source.inputProjection().nearFeatureIds())
                .forEach((index, similarity) ->
                    matches.merge(rows.size() + index, similarity, Math::max));
            for (Map.Entry<Integer, Double> match : matches.entrySet()) {
                int candidateIndex = match.getKey();
                if (candidateIndex < rows.size()) {
                    if (candidateIndex >= sourceIndex) continue;
                    PreparedRow candidate = rows.get(candidateIndex);
                    addNear(goldenDatasetId, result, source, "IMPORT_ARTIFACT",
                        "import-source:" + candidate.id(),
                        candidate.contentSha256(), match.getValue());
                } else {
                    ResolvedReference reference = references.values().get(
                        candidateIndex - rows.size()
                    );
                    addNear(goldenDatasetId, result, source,
                        reference.reference().candidateScope(),
                        reference.reference().candidateKey(),
                        reference.contentSha256(), match.getValue());
                }
            }
        }
        result.sort(java.util.Comparator
            .comparing(PushGoldenDatasetPort.OverlapCandidate::sourceItemId)
            .thenComparing(
                PushGoldenDatasetPort.OverlapCandidate::candidateScope)
            .thenComparing(
                PushGoldenDatasetPort.OverlapCandidate::candidateKey));
        if (result.size() > MAX_NEAR_MATCH_CANDIDATES) {
            throw invalid("GOLDEN_DATASET_IMPORT_OVERLAP_QUEUE_TOO_LARGE");
        }
        return List.copyOf(result);
    }

    private static void rejectHardOverlap(
        PreparedRow row,
        ResolvedReference reference
    ) {
        if (row.contentSha256().equals(reference.contentSha256())) {
            throw invalid("GOLDEN_DATASET_IMPORT_EXACT_OVERLAP");
        }
        if (row.normalizedSha256().equals(reference.normalizedSha256())) {
            throw invalid("GOLDEN_DATASET_IMPORT_NORMALIZED_OVERLAP");
        }
        if (row.semanticFingerprint().equals(
            reference.semanticFingerprint())) {
            throw invalid("GOLDEN_DATASET_IMPORT_SEMANTIC_OVERLAP");
        }
        if (row.templateFamilyFingerprint().equals(
            reference.templateFamilyFingerprint())) {
            throw invalid("GOLDEN_DATASET_IMPORT_TEMPLATE_OVERLAP");
        }
        InputProjection left = row.inputProjection();
        InputProjection right = reference.inputProjection();
        // Historical content without all target-consumed fields cannot form
        // this projection. Full raw-reference checks above still apply.
        if (right == null) return;
        if (left.exact().equals(right.exact())) {
            throw invalid("GOLDEN_DATASET_IMPORT_EXACT_OVERLAP");
        }
        if (left.normalized().equals(right.normalized())) {
            throw invalid("GOLDEN_DATASET_IMPORT_NORMALIZED_OVERLAP");
        }
        if (left.semantic().equals(right.semantic())) {
            throw invalid("GOLDEN_DATASET_IMPORT_SEMANTIC_OVERLAP");
        }
        if (left.template().equals(right.template())) {
            throw invalid("GOLDEN_DATASET_IMPORT_TEMPLATE_OVERLAP");
        }
    }

    private static void addNear(
        UUID goldenDatasetId,
        List<PushGoldenDatasetPort.OverlapCandidate> target,
        PreparedRow source,
        String scope,
        String candidateKey,
        String candidateHash,
        double similarity
    ) {
        if (similarity < PushGoldenOverlapFingerprint.NEAR_MATCH_THRESHOLD) {
            return;
        }
        String fact = source.id() + ":" + scope + ":" + candidateKey;
        target.add(new PushGoldenDatasetPort.OverlapCandidate(
            PushStableIds.forFact(
                goldenDatasetId, "golden-dataset-overlap", fact
            ),
            source.id(), "NEAR", scope, candidateKey, candidateHash,
            similarity
        ));
    }

    private Flux<ResolvedReference> resolveReferences(
        UUID projectId,
        Flux<PushGoldenDatasetPort.IsolationReference> references,
        InputSelection selection,
        int concurrency
    ) {
        return resolveReferences(projectId, references, selection,
            concurrency, false);
    }

    private Flux<ResolvedReference> resolveReferences(
        UUID projectId,
        Flux<PushGoldenDatasetPort.IsolationReference> references,
        InputSelection selection,
        int concurrency,
        boolean requireFullHistoricalEvidence
    ) {
        return Flux.defer(() -> {
            // Mutable values are reread every time. Only identical, freshly loaded
            // raw values share derived feature sets within this invocation; each
            // reference still validates its own locator, lineage and expected hashes.
            // Key by the exact content hash and retain only derived features.
            // The hash is the same canonical identity used by the isolation
            // evidence builder; no raw test payload is kept in this cache.
            var proofs = new ConcurrentHashMap<String, DerivedReference>();
            return references.collectList().flatMapMany(values -> Flux.fromIterable(values)
                .flatMapSequential(reference -> resolveReference(projectId,
                    reference, selection, proofs,
                    requireFullHistoricalEvidence), concurrency, 1));
        });
    }

    private Mono<ResolvedReference> resolveReference(
        UUID projectId,
        PushGoldenDatasetPort.IsolationReference reference,
        InputSelection selection,
        Map<String, DerivedReference> proofs,
        boolean requireFullHistoricalEvidence
    ) {
        return Mono.defer(() -> {
                if ("HISTORICAL_GOLDEN".equals(reference.storageKind())) {
                    if (requireFullHistoricalEvidence) {
                        return isolationEvidence.find(projectId,
                                reference.contentSha256(),
                                PushGoldenIsolationEvidenceBuilder
                                    .ALGORITHM_BUNDLE_VERSION)
                            .map(evidence -> resolveVerifiedEvidence(
                                projectId, reference, selection, evidence))
                            .switchIfEmpty(Mono.error(new PushQualityFailure(
                                CONFLICT,
                                "PUSH_DATASET_CONTROL_HISTORY_EVIDENCE_UNAVAILABLE"
                            )));
                    }
                    return Mono.just(resolveHistoricalFact(reference));
                }
                if (!"RUN".equals(reference.storageKind())
                    || reference.contentSha256() == null) {
                    return resolveRawReference(projectId, reference, selection, proofs);
                }
                // The reference identity/scope comes from the unchanged repository query.
                // An existing proof must validate; corruption is never hidden by a raw fallback.
                return isolationEvidence.find(projectId, reference.contentSha256(),
                        PushGoldenIsolationEvidenceBuilder.ALGORITHM_BUNDLE_VERSION)
                    .map(evidence -> resolveVerifiedEvidence(
                        projectId, reference, selection, evidence))
                    .switchIfEmpty(Mono.defer(() -> resolveRawReference(
                        projectId, reference, selection, proofs)));
            })
            .onErrorMap(error -> error instanceof PushQualityFailure
                ? error : new PushQualityFailure(CONFLICT,
                "GOLDEN_DATASET_OVERLAP_REFERENCE_UNAVAILABLE", error));
    }

    /**
     * The retired shared corpus contributes immutable exact/normalized facts,
     * not a payload locator.  Those two collision guards remain mandatory;
     * semantic and near features are intentionally absent because no legacy
     * value is reopened after the DB-only migration.
     */
    private static ResolvedReference resolveHistoricalFact(
        PushGoldenDatasetPort.IsolationReference reference
    ) {
        if (reference.contentSha256() == null
            || !SHA256.matcher(reference.contentSha256()).matches()
            || reference.normalizedSha256() == null
            || !SHA256.matcher(reference.normalizedSha256()).matches()
            || reference.ownerId() == null || reference.sourceItemId() == null
            || reference.artifactLocator() != null
            || reference.inlineContent() != null) {
            throw new PushQualityFailure(
                CONFLICT, "GOLDEN_HISTORICAL_SOURCE_FACT_INVALID"
            );
        }
        return new ResolvedReference(
            reference, reference.contentSha256(), reference.normalizedSha256(),
            null, null, Set.of(), null
        );
    }

    private ResolvedReference resolveVerifiedEvidence(
        UUID projectId,
        PushGoldenDatasetPort.IsolationReference reference,
        InputSelection selection,
        PushGoldenIsolationEvidence evidence
    ) {
        try {
            PushGoldenIsolationEvidenceBuilder.verify(evidence);
        } catch (IllegalArgumentException invalid) {
            throw new PushQualityFailure(CONFLICT,
                "GOLDEN_ISOLATION_EVIDENCE_INVALID", invalid);
        }
        if (!projectId.equals(evidence.projectId())
            || !Objects.equals(reference.contentSha256(), evidence.fullContentHash())) {
            throw new PushQualityFailure(CONFLICT,
                "GOLDEN_ISOLATION_EVIDENCE_SCOPE_MISMATCH");
        }
        return resolved(reference, evidence.full(), selection.project(evidence));
    }

    private static ResolvedReference resolved(
        PushGoldenDatasetPort.IsolationReference reference,
        PushGoldenIsolationEvidence.Projection full,
        InputProjection inputProjection
    ) {
        verifyReferenceHash(reference.contentSha256(), full.exact());
        verifyReferenceHash(reference.normalizedSha256(), full.normalized());
        verifyReferenceHash(reference.semanticFingerprint(), full.semantic());
        verifyReferenceHash(reference.templateFamilyFingerprint(), full.template());
        return new ResolvedReference(lightweightReference(reference), full.exact(),
            full.normalized(), full.semantic(), full.template(),
            full.nearFeatureIds(), inputProjection);
    }

    private Mono<ResolvedReference> resolveRawReference(
        UUID projectId,
        PushGoldenDatasetPort.IsolationReference reference,
        InputSelection selection,
        Map<String, DerivedReference> proofs
    ) {
        Mono<NormalizedContent> content = switch (reference.storageKind()) {
            case "INLINE" -> Mono.justOrEmpty(reference.inlineContent());
            case "RUN" -> artifacts.readContentRevision(
                projectId, reference.ownerId(),
                reference.artifactLocator()
            );
            case "PER_EVALUATOR_GOLDEN" -> artifacts.readGoldenDatasetSource(
                projectId, reference.ownerId(), reference.sourceItemId(),
                reference.artifactLocator()
            );
            default -> Mono.error(new PushQualityFailure(
                CONFLICT,
                "GOLDEN_DATASET_OVERLAP_REFERENCE_KIND_INVALID"
            ));
        };
        return content.map(value -> {
                String exactHash = PushContentFingerprints.normalizedContentHash(value);
                DerivedReference derived = proofs.computeIfAbsent(exactHash, ignored -> {
                    PushGoldenIsolationEvidence evidence =
                        PushGoldenIsolationEvidenceBuilder.build(projectId, value);
                    return new DerivedReference(evidence.full(), selection.project(evidence));
                });
                return resolved(reference, derived.full(), derived.inputProjection());
            })
            .switchIfEmpty(Mono.error(new PushQualityFailure(
                CONFLICT, "GOLDEN_DATASET_OVERLAP_REFERENCE_UNAVAILABLE"
            )));
    }

    /**
     * Drop inline content once its immutable derived features are computed.
     */
    private static PushGoldenDatasetPort.IsolationReference lightweightReference(
        PushGoldenDatasetPort.IsolationReference reference
    ) {
        if (reference.inlineContent() == null) return reference;
        return new PushGoldenDatasetPort.IsolationReference(
            reference.storageKind(), reference.candidateScope(),
            reference.candidateKey(), reference.contentSha256(),
            reference.normalizedSha256(), reference.semanticFingerprint(),
            reference.templateFamilyFingerprint(), reference.ownerId(),
            reference.sourceItemId(), reference.artifactLocator(), null
        );
    }

    private static void verifyReferenceHash(
        String expected,
        String actual
    ) {
        if (expected != null && !expected.equals(actual)) {
            throw new PushQualityFailure(
                CONFLICT, "GOLDEN_DATASET_OVERLAP_REFERENCE_HASH_MISMATCH"
            );
        }
    }

    private Map<String, Object> manifest(
        PushGoldenDatasetPort.ImportDataset dataset,
        ParsedArtifact artifact,
        UUID importId,
        List<PreparedRow> rows,
        List<PushGoldenDatasetPort.OverlapCandidate> overlaps
    ) {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("schemaVersion", IMPORT_MANIFEST_VERSION);
        result.put("projectId", dataset.projectId());
        result.put("goldenDatasetId", dataset.id());
        result.put("evaluatorCode", dataset.evaluatorCode());
        result.put("importId", importId);
        result.put("sourceCutoffAt", dataset.sourceCutoffAt().toString());
        result.put("sourceCreatedAt", artifact.sourceCreatedAt().toString());
        result.put("artifactName", artifact.filename());
        result.put("artifactSha256", artifact.sha256());
        result.put("artifactSizeBytes", artifact.bytes().length);
        result.put("normalizationVersion",
            PushGoldenOverlapFingerprint.NORMALIZATION_VERSION);
        result.put("semanticFingerprintVersion",
            PushGoldenIsolationFingerprint.SEMANTIC_VERSION);
        result.put("templateFingerprintVersion",
            PushGoldenIsolationFingerprint.TEMPLATE_VERSION);
        result.put("nearMatchAlgorithm",
            PushGoldenOverlapFingerprint.NEAR_MATCH_ALGORITHM);
        result.put("nearMatchThreshold",
            PushGoldenOverlapFingerprint.NEAR_MATCH_THRESHOLD);
        result.put("rowCount", rows.size());
        result.put("items", rows.stream().map(row -> Map.of(
            "id", row.id(),
            "ordinal", row.ordinal(),
            "sourceKey", row.sourceKey(),
            "contentSha256", row.contentSha256(),
            "normalizedSha256", row.normalizedSha256(),
            "semanticFingerprint", row.semanticFingerprint(),
            "templateFamilyFingerprint", row.templateFamilyFingerprint(),
            "sliceCodes", row.sliceCodes()
        )).toList());
        result.put("nearMatches", overlaps.stream().map(value -> Map.of(
            "sourceItemId", value.sourceItemId(),
            "candidateScope", value.candidateScope(),
            "candidateKey", value.candidateKey(),
            "candidateHash", value.candidateHash(),
            "similarity", value.similarity()
        )).toList());
        return Map.copyOf(result);
    }

    private static String verifyImportArtifact(
        StoredArtifact stored,
        PushGoldenDatasetPort.ImportDataset dataset,
        UUID importId,
        ParsedArtifact parsed
    ) {
        String expected = "pushquality://projects/" + dataset.projectId()
            + "/golden-datasets/" + dataset.id() + "/imports/" + importId;
        if (stored == null || !expected.equals(stored.locator())
            || stored.plaintextBytes() != parsed.bytes().length
            || !parsed.sha256().equals(stored.plaintextSha256())) {
            throw new PushQualityFailure(
                CONFLICT,
                "GOLDEN_DATASET_IMPORT_ARTIFACT_VERIFICATION_FAILED"
            );
        }
        return stored.locator();
    }

    private static String verifySourceArtifact(
        StoredArtifact stored,
        PushGoldenDatasetPort.ImportDataset dataset,
        PreparedRow row
    ) {
        String expected = "pushquality://projects/" + dataset.projectId()
            + "/golden-datasets/" + dataset.id() + "/source/" + row.id();
        if (stored == null || stored.plaintextBytes() < 1
            || !expected.equals(stored.locator())) {
            throw new PushQualityFailure(
                CONFLICT,
                "GOLDEN_DATASET_SOURCE_ARTIFACT_VERIFICATION_FAILED"
            );
        }
        return stored.locator();
    }

    private Mono<byte[]> readArtifact(byte[] content) {
        Objects.requireNonNull(content, "content");
        if (content.length == 0) {
            return Mono.error(invalid("GOLDEN_DATASET_CORPUS_FILE_EMPTY"));
        }
        if (content.length > MAX_ARTIFACT_BYTES) {
            return Mono.error(new PayloadTooLargeException(MAX_ARTIFACT_BYTES));
        }
        return Mono.just(content.clone());
    }

    private Mono<ParsedArtifact> parseArtifact(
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
                        throw invalid("GOLDEN_DATASET_CORPUS_CSV_INVALID");
                    }
                    if (!preflight.headers().equals(
                        PushCandidateInputContract.CANONICAL_HEADERS
                    )) {
                        throw invalid(
                            "GOLDEN_DATASET_CANONICAL_COLUMNS_REQUIRED"
                        );
                    }
                    List<CsvRow> parsedRows = new ArrayList<>(
                        preflight.totalRows()
                    );
                    long parsed = parser.parse(
                        new ByteArrayInputStream(bytes),
                        ColumnMapping.canonical(), parsedRows::add
                    );
                    if (parsed != parsedRows.size()
                        || parsed != preflight.totalRows()) {
                        throw invalid(
                            "GOLDEN_DATASET_CORPUS_ROW_COUNT_MISMATCH"
                        );
                    }
                    Set<String> sourceKeys = new HashSet<>();
                    List<CorpusRow> corpusRows = parsedRows.stream()
                        .map(row -> corpusRow(row, sourceKeys))
                        .toList();
                    return new ParsedArtifact(
                        filename, bytes, sha256(bytes), sourceCreatedAt,
                        corpusRows
                    );
                } catch (PushQualityFailure failure) {
                    throw failure;
                } catch (RuntimeException failure) {
                    throw new PushQualityFailure(
                        BAD_REQUEST, "GOLDEN_DATASET_CORPUS_CSV_INVALID",
                        failure
                    );
                }
            })
            .subscribeOn(Schedulers.boundedElastic());
    }

    private static CorpusRow corpusRow(
        CsvRow row,
        Set<String> sourceKeys
    ) {
        String sourceKey = row.id() == null ? "" : row.id().trim();
        if (sourceKey.isEmpty() || !sourceKeys.add(sourceKey)) {
            throw invalid(
                "GOLDEN_DATASET_SOURCE_ID_REQUIRED_AND_UNIQUE"
            );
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
        NormalizedContent content = new NormalizedContent(
            title, description, insightTitle, insightDescription
        );
        return new CorpusRow(
            Math.toIntExact(row.rowNumber()), sourceKey, content,
            slices(content)
        );
    }

    private static List<String> normalizeSlices(List<String> source) {
        List<String> result = source.stream()
            .filter(Objects::nonNull)
            .map(String::trim)
            .filter(value -> !value.isEmpty())
            .distinct()
            .sorted()
            .toList();
        if (result.isEmpty() || result.stream().anyMatch(value ->
            value.length() > 100 || !value.matches("[A-Z0-9_:-]+"))) {
            throw invalid("GOLDEN_DATASET_IMPORT_SLICE_CODES_INVALID");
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
        String filename = value == null ? "" : value.trim();
        if (!SAFE_FILENAME.matcher(filename).matches()
            || !filename.toLowerCase(java.util.Locale.ROOT).endsWith(".csv")) {
            throw invalid("GOLDEN_DATASET_CORPUS_CSV_FILENAME_INVALID");
        }
        return filename;
    }

    private static String required(
        String value,
        String field,
        int maximum
    ) {
        String normalized = value == null ? "" : value.trim();
        if (normalized.isEmpty() || normalized.length() > maximum) {
            throw invalid(
                "GOLDEN_DATASET_IMPORT_" + field.toUpperCase() + "_INVALID"
            );
        }
        return normalized;
    }

    private static String idempotencyKey(String value) {
        String normalized = value == null ? "" : value.trim();
        if (normalized.length() < 16 || normalized.length() > 128) {
            throw invalid(
                "IDEMPOTENCY_KEY_MUST_HAVE_16_TO_128_CHARACTERS"
            );
        }
        return normalized;
    }

    private static String actor(PushActor identity) {
        if (identity == null || !identity.trustedForWorkflow()) {
            throw new PushQualityFailure(
                UNAUTHORIZED, "TRUSTED_GOLDEN_CURATOR_REQUIRED"
            );
        }
        String value = identity.userId() == null
            ? identity.username().orElse(null) : identity.userId();
        if (value == null || value.isBlank()) {
            throw new PushQualityFailure(
                UNAUTHORIZED, "TRUSTED_GOLDEN_CURATOR_REQUIRED"
            );
        }
        return value.trim();
    }

    private static UUID actorUserId(PushActor identity) {
        try {
            return UUID.fromString(actor(identity));
        } catch (IllegalArgumentException invalid) {
            throw new PushQualityFailure(
                UNAUTHORIZED, "LOCAL_HUMAN_USER_ID_REQUIRED"
            );
        }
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
