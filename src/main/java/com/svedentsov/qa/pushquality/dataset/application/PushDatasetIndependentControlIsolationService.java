package com.svedentsov.qa.pushquality.dataset.application;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.svedentsov.qa.iam.security.PermissionDecisionService;
import com.svedentsov.qa.pushquality.application.PushProjectScopeAuthorizer;
import com.svedentsov.qa.pushquality.application.PushQualityFailure;
import com.svedentsov.qa.pushquality.application.port.identity.PushActor;
import com.svedentsov.qa.pushquality.dataset.application
    .PushDatasetIndependentControlIsolationPort.Receipt;
import com.svedentsov.qa.pushquality.dataset.application
    .PushDatasetIndependentControlIsolationPort.ReviewedItem;
import com.svedentsov.qa.pushquality.dataset.application
    .PushDatasetIndependentControlIsolationPort.RevisionScope;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetContracts
    .DatasetPurpose;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetTestRunContracts
    .ContaminationStatus;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetTestRunContracts
    .DatasetRevision;
import com.svedentsov.qa.pushquality.domain.PushIngestionContracts
    .NormalizedContent;
import com.svedentsov.qa.pushquality.evaluatorquality.application
    .PushEvaluatorQualityCanonicalizer;
import com.svedentsov.qa.pushquality.evaluatorquality.application
    .PushGoldenDatasetCorpusService;
import com.svedentsov.qa.pushquality.evaluatorquality.application
    .PushGoldenProgramPort;
import com.svedentsov.qa.pushquality.evaluatorquality.application
    .PushGoldenIsolationEvidenceBuilder;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;

import static com.svedentsov.qa.iam.domain.IamPermissionCatalog
    .PUSH_QUALITY_EVALUATOR_APPROVE;
import static com.svedentsov.qa.pushquality.application.PushQualityFailure
    .FailureKind.*;

/** Issues CLEAN only after a strict project-wide census in one PG snapshot. */
@Service
public final class PushDatasetIndependentControlIsolationService {

    private static final Pattern SAFE_IDEMPOTENCY_KEY = Pattern.compile(
        "[A-Za-z0-9._:-]{16,200}"
    );
    private static final Pattern SHA256 = Pattern.compile("[0-9a-f]{64}");
    private static final int MIN_REVIEWED_ITEMS = 120;
    private static final List<String> REQUIRED_CHECKS = List.of(
        "EXACT", "NORMALIZED", "SEMANTIC", "TEMPLATE", "NEAR"
    );
    private static final Set<String> CORPUS_EVIDENCE_KEYS = Set.of(
        "schemaVersion", "projectId", "profilePublicationId",
        "controlDatasetId", "controlRevisionId", "sourceCutoffAt",
        "sourceCount", "referenceCount", "comparableReferenceCount",
        "inputHash", "bindingHash", "referenceScopeHash",
        "analysisVersion", "normalizationVersion", "semanticVersion",
        "templateVersion", "nearMatchThreshold", "checks", "status",
        "containsSourceContent"
    );
    private static final Set<String> RECEIPT_EVIDENCE_KEYS = Set.of(
        "schemaVersion", "projectId", "profilePublicationId",
        "controlDatasetId", "controlRevisionId", "sourceCutoffAt",
        "sourceCount", "referenceCount", "comparableReferenceCount",
        "inputHash", "bindingHash", "referenceScopeHash",
        "analysisVersion", "normalizationVersion", "semanticVersion",
        "templateVersion", "nearMatchThreshold", "checks", "status",
        "containsSourceContent", "datasetId", "datasetContentSha256",
        "sourceReadyManifestId", "sourceReadyManifestSha256",
        "evaluatorCode", "evaluatorVersionId", "evaluatorVersionNumber",
        "reviewedItemCount", "actorSeparationSha256",
        "bindingCanonicalizerVersion", "sourceSnapshotSemantics"
    );

    private final PushProjectScopeAuthorizer projects;
    private final PermissionDecisionService permissions;
    private final PushDatasetIndependentControlIsolationPort receipts;
    private final PushDatasetTestRunPort runs;
    private final PushGoldenProgramPort programs;
    private final PushGoldenDatasetCorpusService corpus;
    private final PushEvaluatorQualityCanonicalizer canonicalizer;
    private final Clock clock;

    public PushDatasetIndependentControlIsolationService(
        PushProjectScopeAuthorizer projects,
        PermissionDecisionService permissions,
        PushDatasetIndependentControlIsolationPort receipts,
        PushDatasetTestRunPort runs,
        PushGoldenProgramPort programs,
        PushGoldenDatasetCorpusService corpus,
        ObjectMapper mapper,
        Clock clock
    ) {
        this.projects = Objects.requireNonNull(projects, "projects");
        this.permissions = Objects.requireNonNull(permissions, "permissions");
        this.receipts = Objects.requireNonNull(receipts, "receipts");
        this.runs = Objects.requireNonNull(runs, "runs");
        this.programs = Objects.requireNonNull(programs, "programs");
        this.corpus = Objects.requireNonNull(corpus, "corpus");
        this.canonicalizer = new PushEvaluatorQualityCanonicalizer(mapper);
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    public Mono<Receipt> attest(
        UUID projectId,
        UUID datasetId,
        UUID revisionId,
        UUID profilePublicationId,
        String idempotencyKey
    ) {
        String key = requireKey(idempotencyKey);
        if (projectId == null || datasetId == null || revisionId == null
            || profilePublicationId == null) {
            return Mono.error(failure(BAD_REQUEST,
                "PUSH_DATASET_CONTROL_ISOLATION_REQUEST_INVALID"));
        }
        String keyHash = canonicalizer.sha256(key);
        return projects.requireProjectAccess(projectId)
            .flatMap(actor -> permissions.require(PUSH_QUALITY_EVALUATOR_APPROVE)
                .thenReturn(actor))
            .flatMap(actor -> {
                String issuer = actor(actor);
                return receipts.inProjectIsolationTransaction(projectId,
                    () -> receipts.transactionCutoff().flatMap(cutoff ->
                        attestAtSnapshot(projectId, datasetId, revisionId,
                            profilePublicationId, issuer, keyHash, cutoff)));
            })
            .onErrorMap(error -> error instanceof PushQualityFailure
                ? error : failure(CONFLICT,
                    "PUSH_DATASET_CONTROL_ISOLATION_AUDIT_UNAVAILABLE",
                    error));
    }

    private Mono<Receipt> attestAtSnapshot(
        UUID projectId,
        UUID datasetId,
        UUID revisionId,
        UUID profilePublicationId,
        String issuer,
        String keyHash,
        Instant cutoff
    ) {
        return Mono.zip(
                runs.findRevision(projectId, datasetId, revisionId),
                receipts.findTemporalRevisionScope(projectId, datasetId,
                    revisionId),
                programs.findPublication(projectId, profilePublicationId)
            )
            .switchIfEmpty(Mono.error(failure(NOT_FOUND,
                "PUSH_DATASET_CONTROL_ISOLATION_SCOPE_NOT_FOUND")))
            .flatMap(scope -> {
                DatasetRevision revision = scope.getT1();
                RevisionScope temporal = scope.getT2();
                PushGoldenProgramPort.ProfilePublication publication =
                    scope.getT3();
                requireRevisionScope(projectId, datasetId, revisionId,
                    revision, temporal, cutoff);
                JsonNode exactBinding = exactPublicationBinding(
                    projectId, profilePublicationId, publication, temporal
                );
                String bindingHash = canonicalizer.sha256(exactBinding);
                String requestFingerprint = canonicalizer.sha256(Map.ofEntries(
                    Map.entry("schemaVersion",
                        "push-dataset-control-isolation-request-v1"),
                    Map.entry("projectId", projectId),
                    Map.entry("datasetId", datasetId),
                    Map.entry("revisionId", revisionId),
                    Map.entry("contentSha256", revision.contentSha256()),
                    Map.entry("sourceReadyManifestId",
                        temporal.sourceReadyManifestId()),
                    Map.entry("sourceReadyManifestSha256",
                        temporal.sourceReadyManifestSha256()),
                    Map.entry("profilePublicationId", profilePublicationId),
                    Map.entry("evaluatorCode", temporal.targetEvaluatorCode()),
                    Map.entry("evaluatorVersionId",
                        temporal.anchorEvaluatorVersionId()),
                    Map.entry("bindingSha256", bindingHash)
                ));
                return replayIfPresent(projectId, datasetId, revisionId,
                    issuer, keyHash, requestFingerprint, temporal,
                    profilePublicationId, exactBinding, bindingHash,
                    exactBinding.path("evaluatorVersion").asInt())
                    .switchIfEmpty(Mono.defer(() -> sealFresh(
                        projectId, datasetId, revisionId, profilePublicationId,
                        issuer, keyHash, requestFingerprint, bindingHash,
                        exactBinding, revision, temporal, cutoff
                    )));
            });
    }

    private Mono<Receipt> replayIfPresent(
        UUID projectId,
        UUID datasetId,
        UUID revisionId,
        String issuer,
        String keyHash,
        String requestFingerprint,
        RevisionScope temporal,
        UUID profilePublicationId,
        JsonNode exactBinding,
        String bindingHash,
        int evaluatorVersionNumber
    ) {
        return receipts.findByIdempotencyKey(projectId, issuer, keyHash)
            .switchIfEmpty(Mono.defer(() -> receipts.findByScope(
                projectId, datasetId, revisionId
            )))
            .flatMap(existing -> {
                verifyReceipt(existing, projectId, datasetId, revisionId,
                    requestFingerprint, temporal, profilePublicationId,
                    exactBinding, bindingHash, evaluatorVersionNumber);
                return Mono.just(existing.replayed());
            });
    }

    private Mono<Receipt> sealFresh(
        UUID projectId,
        UUID datasetId,
        UUID revisionId,
        UUID profilePublicationId,
        String issuer,
        String keyHash,
        String requestFingerprint,
        String bindingHash,
        JsonNode exactBinding,
        DatasetRevision revision,
        RevisionScope temporal,
        Instant cutoff
    ) {
        return receipts.listReviewedItems(projectId, datasetId, revisionId,
                temporal.sourceReadyManifestId())
            .collectList()
            .flatMap(items -> {
                List<ReviewedItem> ordered = validateReviewedItems(
                    items, temporal, revision.itemCount()
                );
                List<NormalizedContent> inputs = ordered.stream()
                    .map(PushDatasetIndependentControlIsolationService
                        ::inputContent)
                    .toList();
                String actorHash = actorSeparationHash(ordered);
                return corpus.auditStandaloneIndependentControl(
                        projectId, profilePublicationId, exactBinding,
                        datasetId, revisionId, inputs, cutoff
                    )
                    .flatMap(evidence -> sealEvidence(
                        projectId, datasetId, revisionId,
                        profilePublicationId, issuer, keyHash,
                        requestFingerprint, bindingHash, exactBinding,
                        revision, temporal, cutoff, ordered.size(), actorHash,
                        evidence
                    ));
            });
    }

    private Mono<Receipt> sealEvidence(
        UUID projectId,
        UUID datasetId,
        UUID revisionId,
        UUID profilePublicationId,
        String issuer,
        String keyHash,
        String requestFingerprint,
        String bindingHash,
        JsonNode exactBinding,
        DatasetRevision revision,
        RevisionScope temporal,
        Instant cutoff,
        int reviewedCount,
        String actorHash,
        JsonNode evidence
    ) {
        requireExactKeys(evidence, CORPUS_EVIDENCE_KEYS);
        ObjectNode audit = evidence.deepCopy();
        audit.put("datasetId", datasetId.toString());
        audit.put("datasetContentSha256", revision.contentSha256());
        audit.put("sourceReadyManifestId",
            temporal.sourceReadyManifestId().toString());
        audit.put("sourceReadyManifestSha256",
            temporal.sourceReadyManifestSha256());
        audit.put("evaluatorCode", temporal.targetEvaluatorCode());
        audit.put("evaluatorVersionId",
            temporal.anchorEvaluatorVersionId().toString());
        audit.put("evaluatorVersionNumber", exactBinding
            .path("evaluatorVersion").asInt());
        audit.put("reviewedItemCount", reviewedCount);
        audit.put("actorSeparationSha256", actorHash);
        audit.put("bindingCanonicalizerVersion",
            PushEvaluatorQualityCanonicalizer.VERSION);
        audit.put("sourceSnapshotSemantics",
            "PG_REPEATABLE_READ_STATEMENT_SNAPSHOT");
        requireExactKeys(audit, RECEIPT_EVIDENCE_KEYS);
        requireEvidence(audit, projectId, datasetId, revisionId,
            profilePublicationId, bindingHash, revision.itemCount(), cutoff);
        int referenceCount = audit.path("referenceCount").asInt(-1);
        int comparableCount = audit.path("comparableReferenceCount")
            .asInt(-1);
        String scopeHash = hashValue(audit, "referenceScopeHash");
        String evidenceHash = canonicalizer.sha256(audit);
        String auditCanonicalJson = canonicalizer.canonicalJson(audit);
        String bindingCanonicalJson = canonicalizer.canonicalJson(
            exactBinding);
        return receipts.seal(new PushDatasetIndependentControlIsolationPort
            .Seal(UUID.randomUUID(), projectId, datasetId, revisionId,
                revision.contentSha256(), temporal.sourceReadyManifestId(),
                temporal.sourceReadyManifestSha256(), profilePublicationId,
                temporal.targetEvaluatorCode(),
                temporal.anchorEvaluatorVersionId(),
                audit.path("evaluatorVersionNumber").asInt(),
                bindingCanonicalJson, bindingHash, cutoff, scopeHash,
                referenceCount, comparableCount, reviewedCount, actorHash,
                evidenceHash, auditCanonicalJson, auditCanonicalJson,
                keyHash, requestFingerprint, issuer, clock.instant()
            ))
            .switchIfEmpty(Mono.error(failure(CONFLICT,
                "PUSH_DATASET_CONTROL_ISOLATION_SEAL_CONFLICT")))
            .map(stored -> {
                verifyReceipt(stored, projectId, datasetId, revisionId,
                    requestFingerprint, temporal, profilePublicationId,
                    exactBinding, bindingHash,
                    audit.path("evaluatorVersionNumber")
                        .asInt());
                return stored;
            });
    }

    static void requireRevisionScope(
        UUID projectId,
        UUID datasetId,
        UUID revisionId,
        DatasetRevision revision,
        RevisionScope temporal,
        Instant cutoff
    ) {
        if (!projectId.equals(revision.projectId())
            || !datasetId.equals(revision.datasetId())
            || !revisionId.equals(revision.id())
            || !projectId.equals(temporal.projectId())
            || !datasetId.equals(temporal.datasetId())
            || !revisionId.equals(temporal.revisionId())
            || revision.purpose() != DatasetPurpose.HELD_OUT
            || !"HELD_OUT".equals(temporal.datasetPurpose())
            || !"HELD_OUT".equals(temporal.revisionPurpose())
            || !"HELD_OUT".equals(temporal.manifestPurpose())
            || revision.contaminationStatus() != ContaminationStatus.CLEAN
            || revision.createdAt() == null
            || revision.createdAt().isAfter(cutoff)
            || revision.itemCount() < MIN_REVIEWED_ITEMS
            || temporal.revisionItemCount() != revision.itemCount()
            || temporal.manifestItemCount() != revision.itemCount()
            || temporal.manifestRevision() != temporal.datasetRevision()
            || !Objects.equals(revision.contentSha256(),
                temporal.contentSha256())
            || !Objects.equals(revision.sourceReadyManifestId(),
                temporal.sourceReadyManifestId())
            || !Objects.equals(revision.sourceReadyManifestSha256(),
                temporal.sourceReadyManifestSha256())
            || !Objects.equals(temporal.manifestSha256(),
                temporal.sourceReadyManifestSha256())
            || temporal.manifestPublishedAt().isAfter(cutoff)
            || temporal.sourceReadyManifestId() == null
            || temporal.sourceReadyManifestSha256() == null
            || temporal.targetEvaluatorCode() == null
            || temporal.anchorEvaluatorVersionId() == null) {
            throw failure(CONFLICT,
                "PUSH_DATASET_CONTROL_ISOLATION_LINEAGE_INVALID");
        }
    }

    private JsonNode exactPublicationBinding(
        UUID projectId,
        UUID publicationId,
        PushGoldenProgramPort.ProfilePublication publication,
        RevisionScope temporal
    ) {
        JsonNode bindings = publication.bindings();
        if (!projectId.equals(publication.projectId())
            || !publicationId.equals(publication.id())
            || bindings == null || !bindings.isArray()
            || bindings.size() != publication.bindingCount()) {
            throw failure(CONFLICT,
                "PUSH_DATASET_CONTROL_ISOLATION_PUBLICATION_INVALID");
        }
        List<JsonNode> selected = new ArrayList<>();
        bindings.forEach(binding -> {
            if (temporal.targetEvaluatorCode().equals(
                    binding.path("evaluatorCode").asText(null))
                && temporal.anchorEvaluatorVersionId().toString().equals(
                    binding.path("evaluatorVersionId").asText(null))) {
                selected.add(binding);
            }
        });
        if (selected.size() != 1
            || selected.get(0).path("evaluatorVersion").asInt(0) < 1) {
            throw failure(CONFLICT,
                "PUSH_DATASET_CONTROL_ISOLATION_BINDING_MISMATCH");
        }
        return selected.get(0).deepCopy();
    }

    private List<ReviewedItem> validateReviewedItems(
        List<ReviewedItem> items,
        RevisionScope temporal,
        int revisionItemCount
    ) {
        if (items == null || items.size() < MIN_REVIEWED_ITEMS
            || items.size() != revisionItemCount
            || items.size() != temporal.revisionItemCount()
            || items.size() != temporal.manifestItemCount()) {
            throw failure(CONFLICT,
                "PUSH_DATASET_CONTROL_ISOLATION_REVIEW_COUNT_INVALID");
        }
        List<ReviewedItem> ordered = items.stream()
            .sorted(Comparator.comparingInt(ReviewedItem::ordinal))
            .toList();
        for (int index = 0; index < ordered.size(); index++) {
            ReviewedItem item = ordered.get(index);
            if (item.ordinal() != index + 1
                || item.itemId() == null
                || item.sourceItemVersionId() == null
                || !item.exactSourceLineage()
                || !hash(item.inputSha256())
                || !hash(item.oracleSha256())
                || !Objects.equals(item.inputSha256(),
                    item.manifestInputSha256())
                || !Objects.equals(item.oracleSha256(),
                    item.manifestOracleSha256())
                || !Objects.equals(item.labelStatus(),
                    item.finalLabelStatus())
                || !validReviewedState(item)) {
                throw failure(CONFLICT,
                    "PUSH_DATASET_CONTROL_ISOLATION_REVIEW_LINEAGE_INVALID");
            }
        }
        return List.copyOf(ordered);
    }

    private static boolean validReviewedState(ReviewedItem item) {
        boolean actorsSeparated = nonblank(item.labeledBy())
            && nonblank(item.reviewedBy())
            && !item.labeledBy().equals(item.reviewedBy());
        if (!actorsSeparated) return false;
        if ("REVIEWED".equals(item.finalLabelStatus())) {
            return "REVIEWED".equals(item.labelStatus())
                && "APPROVED".equals(item.reviewState())
                && "NOT_REQUIRED".equals(item.adjudicationState())
                && item.adjudicatedBy() == null;
        }
        return "ADJUDICATED".equals(item.finalLabelStatus())
            && "ADJUDICATED".equals(item.labelStatus())
            && "CONFLICT".equals(item.reviewState())
            && "RESOLVED".equals(item.adjudicationState())
            && nonblank(item.adjudicatedBy())
            && !item.adjudicatedBy().equals(item.labeledBy())
            && !item.adjudicatedBy().equals(item.reviewedBy());
    }

    private static NormalizedContent inputContent(ReviewedItem item) {
        JsonNode input = item.sourceInputSnapshot();
        if (input == null || !input.isObject()) {
            throw failure(CONFLICT,
                "PUSH_DATASET_CONTROL_ISOLATION_INPUT_UNAVAILABLE");
        }
        String title = input.path("title").asText(null);
        String body = input.path("body").asText(null);
        if (title == null || body == null) {
            throw failure(CONFLICT,
                "PUSH_DATASET_CONTROL_ISOLATION_INPUT_INVALID");
        }
        return new NormalizedContent(title, body,
            input.path("insightTitle").asText(null),
            input.path("insightDescription").asText(null));
    }

    private String actorSeparationHash(List<ReviewedItem> items) {
        List<Map<String, Object>> facts = new ArrayList<>(items.size());
        for (ReviewedItem item : items) {
            Map<String, Object> fact = new LinkedHashMap<>();
            fact.put("ordinal", item.ordinal());
            fact.put("itemId", item.itemId());
            fact.put("labeledBy", item.labeledBy());
            fact.put("reviewedBy", item.reviewedBy());
            fact.put("adjudicatedBy", item.adjudicatedBy());
            facts.add(fact);
        }
        return canonicalizer.sha256(facts);
    }

    static void requireEvidence(
        ObjectNode evidence,
        UUID projectId,
        UUID datasetId,
        UUID revisionId,
        UUID publicationId,
        String bindingHash,
        int itemCount,
        Instant cutoff
    ) {
        JsonNode checks = evidence.path("checks");
        List<String> checkNames = new ArrayList<>();
        if (checks.isArray()) checks.forEach(value ->
            checkNames.add(value.asText("")));
        if (!"push-dataset-independent-control-isolation-v1".equals(
                evidence.path("schemaVersion").asText())
            || !projectId.toString().equals(
                evidence.path("projectId").asText())
            || !datasetId.toString().equals(
                evidence.path("controlDatasetId").asText())
            || !revisionId.toString().equals(
                evidence.path("controlRevisionId").asText())
            || !publicationId.toString().equals(
                evidence.path("profilePublicationId").asText())
            || !bindingHash.equals(evidence.path("bindingHash").asText())
            || !cutoff.toString().equals(
                evidence.path("sourceCutoffAt").asText())
            || evidence.path("sourceCount").asInt(-1) != itemCount
            || !"PASSED".equals(evidence.path("status").asText())
            || !evidence.path("containsSourceContent").isBoolean()
            || evidence.path("containsSourceContent").asBoolean()
            || !REQUIRED_CHECKS.equals(checkNames)
            || !"PG_REPEATABLE_READ_STATEMENT_SNAPSHOT".equals(
                evidence.path("sourceSnapshotSemantics").asText())
            || !PushEvaluatorQualityCanonicalizer.VERSION.equals(
                evidence.path("bindingCanonicalizerVersion").asText())
            || !hash(evidence.path("datasetContentSha256").asText(null))
            || !hash(evidence.path("sourceReadyManifestSha256")
                .asText(null))
            || evidence.path("evaluatorVersionNumber").asInt(0) < 1
            || evidence.path("reviewedItemCount").asInt(-1) != itemCount
            || !hash(evidence.path("actorSeparationSha256")
                .asText(null))
            || evidence.path("referenceCount").asInt(-1) < 0
            || evidence.path("comparableReferenceCount").asInt(-1) < 0
            || evidence.path("comparableReferenceCount").asInt(-1)
                > evidence.path("referenceCount").asInt(-1)
            || !hash(evidence.path("inputHash").asText(null))
            || !hash(evidence.path("referenceScopeHash").asText(null))) {
            throw failure(CONFLICT,
                "PUSH_DATASET_CONTROL_ISOLATION_EVIDENCE_INVALID");
        }
    }

    private void verifyReceipt(
        Receipt receipt,
        UUID projectId,
        UUID datasetId,
        UUID revisionId,
        String requestFingerprint,
        RevisionScope temporal,
        UUID publicationId,
        JsonNode exactBinding,
        String bindingHash,
        int evaluatorVersionNumber
    ) {
        if (receipt == null || receipt.auditEvidence() == null
            || !receipt.auditEvidence().isObject()
            || receipt.sourceCutoffAt() == null) {
            throw failure(CONFLICT,
                "PUSH_DATASET_CONTROL_ISOLATION_REPLAY_CONFLICT");
        }
        ObjectNode storedEvidence = (ObjectNode) receipt.auditEvidence();
        requireExactKeys(storedEvidence, RECEIPT_EVIDENCE_KEYS);
        requireEvidence(storedEvidence, projectId, datasetId, revisionId,
            publicationId, bindingHash, receipt.reviewedItemCount(),
            receipt.sourceCutoffAt());
        if (!"CLEAN".equals(receipt.status())
            || !projectId.equals(receipt.projectId())
            || !datasetId.equals(receipt.datasetId())
            || !revisionId.equals(receipt.revisionId())
            || !Objects.equals(receipt.contentSha256(),
                temporal.contentSha256())
            || !Objects.equals(receipt.sourceReadyManifestId(),
                temporal.sourceReadyManifestId())
            || !Objects.equals(receipt.sourceReadyManifestSha256(),
                temporal.sourceReadyManifestSha256())
            || !publicationId.equals(receipt.profilePublicationId())
            || !Objects.equals(receipt.evaluatorCode(),
                temporal.targetEvaluatorCode())
            || !Objects.equals(receipt.evaluatorVersionId(),
                temporal.anchorEvaluatorVersionId())
            || receipt.evaluatorVersionNumber() != evaluatorVersionNumber
            || !bindingHash.equals(receipt.bindingSha256())
            || receipt.bindingSnapshot() == null
            || !receipt.bindingSnapshot().equals(exactBinding)
            || !bindingHash.equals(canonicalizer.sha256(
                receipt.bindingSnapshot()))
            || !requestFingerprint.equals(receipt.requestFingerprint())
            || receipt.reviewedItemCount() < MIN_REVIEWED_ITEMS
            || !hash(receipt.evidenceSha256())
            || !hash(receipt.referenceScopeSha256())
            || !hash(receipt.actorSeparationSha256())
            || !receipt.evidenceSha256().equals(
                canonicalizer.sha256(receipt.auditEvidence()))
            || !receipt.actorSeparationSha256().equals(
                receipt.auditEvidence().path("actorSeparationSha256")
                    .asText())
            || receipt.reviewedItemCount() != receipt.auditEvidence()
                .path("reviewedItemCount").asInt(-1)
            || !receipt.sourceCutoffAt().toString().equals(
                receipt.auditEvidence().path("sourceCutoffAt").asText())
            || receipt.referenceCount() != receipt.auditEvidence()
                .path("referenceCount").asInt(-1)
            || receipt.comparableReferenceCount() != receipt.auditEvidence()
                .path("comparableReferenceCount").asInt(-1)
            || !receipt.referenceScopeSha256().equals(
                receipt.auditEvidence().path("referenceScopeHash").asText())
            || !receipt.contentSha256().equals(
                receipt.auditEvidence().path("datasetContentSha256").asText())
            || !receipt.sourceReadyManifestId().toString().equals(
                receipt.auditEvidence().path("sourceReadyManifestId")
                    .asText())
            || !receipt.sourceReadyManifestSha256().equals(
                receipt.auditEvidence().path("sourceReadyManifestSha256")
                    .asText())
            || !receipt.evaluatorCode().equals(
                receipt.auditEvidence().path("evaluatorCode").asText())
            || !receipt.evaluatorVersionId().toString().equals(
                receipt.auditEvidence().path("evaluatorVersionId").asText())
            || receipt.evaluatorVersionNumber() != receipt.auditEvidence()
                .path("evaluatorVersionNumber").asInt(-1)
            || !bindingHash.equals(receipt.auditEvidence()
                .path("bindingHash").asText())) {
            throw failure(CONFLICT,
                "PUSH_DATASET_CONTROL_ISOLATION_REPLAY_CONFLICT");
        }
    }

    private String requireKey(String value) {
        String key = value == null ? "" : value.trim();
        if (!SAFE_IDEMPOTENCY_KEY.matcher(key).matches()) {
            throw failure(BAD_REQUEST,
                "PUSH_DATASET_CONTROL_IDEMPOTENCY_KEY_INVALID");
        }
        return key;
    }

    private static String actor(PushActor identity) {
        if (identity == null || !identity.trustedForWorkflow()
            || !nonblank(identity.userId())) {
            throw failure(UNAUTHORIZED,
                "PUSH_DATASET_CONTROL_AUTHENTICATED_ACTOR_REQUIRED");
        }
        return identity.userId().trim();
    }

    private static String hashValue(JsonNode node, String field) {
        String value = node.path(field).asText(null);
        if (!hash(value)) {
            throw failure(CONFLICT,
                "PUSH_DATASET_CONTROL_ISOLATION_EVIDENCE_INVALID");
        }
        return value;
    }

    private static boolean hash(String value) {
        return value != null && SHA256.matcher(value).matches();
    }

    private static void requireExactKeys(
        JsonNode value,
        Set<String> allowed
    ) {
        if (value == null || !value.isObject()) {
            throw failure(CONFLICT,
                "PUSH_DATASET_CONTROL_ISOLATION_EVIDENCE_INVALID");
        }
        Set<String> actual = new java.util.HashSet<>();
        value.fieldNames().forEachRemaining(actual::add);
        if (!allowed.equals(actual)) {
            throw failure(CONFLICT,
                "PUSH_DATASET_CONTROL_ISOLATION_EVIDENCE_SCHEMA_INVALID");
        }
    }

    private static boolean nonblank(String value) {
        return value != null && !value.isBlank();
    }

    private static PushQualityFailure failure(
        PushQualityFailure.FailureKind kind,
        String code
    ) {
        return new PushQualityFailure(kind, code);
    }

    private static PushQualityFailure failure(
        PushQualityFailure.FailureKind kind,
        String code,
        Throwable cause
    ) {
        return new PushQualityFailure(kind, code, cause);
    }
}
