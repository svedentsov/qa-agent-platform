package com.svedentsov.qa.pushquality.evaluatorquality.application;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.iam.security.PermissionDecisionService;
import com.svedentsov.qa.pushquality.application.PushProjectScopeAuthorizer;
import com.svedentsov.qa.pushquality.application.PushQualityFailure;
import com.svedentsov.qa.pushquality.dataset.application.PushDatasetTestRunPort;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetContracts.DatasetPurpose;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetTestRunContracts.ContaminationStatus;
import com.svedentsov.qa.pushquality.domain.PushIngestionContracts.NormalizedContent;
import com.svedentsov.qa.pushquality.domain.PushStableIds;
import com.svedentsov.qa.pushquality.domain.PushContentFingerprints;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

import static com.svedentsov.qa.iam.domain.IamPermissionCatalog.PUSH_QUALITY_EVALUATOR_APPROVE;
import static com.svedentsov.qa.iam.domain.IamPermissionCatalog.PUSH_QUALITY_EVALUATION_POLICY_MANAGE;
import static com.svedentsov.qa.pushquality.application.PushQualityFailure.FailureKind.CONFLICT;

/** Only this server audit may establish approval-grade independent-control CLEAN. */
@Service
public final class PushGoldenControlIsolationService {
    private final PushProjectScopeAuthorizer projects;
    private final PermissionDecisionService permissions;
    private final PushGoldenDatasetReleasePort releases;
    private final PushGoldenDatasetPort datasets;
    private final PushDatasetTestRunPort runs;
    private final PushGoldenDatasetCorpusService corpus;
    private final PushGoldenControlIsolationPort isolation;
    private final PushEvaluatorQualityCanonicalizer canonicalizer;
    private final Clock clock;

    public PushGoldenControlIsolationService(
        PushProjectScopeAuthorizer projects, PermissionDecisionService permissions,
        PushGoldenDatasetReleasePort releases, PushGoldenDatasetPort datasets,
        PushDatasetTestRunPort runs, PushGoldenDatasetCorpusService corpus,
        PushGoldenControlIsolationPort isolation, ObjectMapper mapper, Clock clock
    ) {
        this.projects = projects;
        this.permissions = permissions;
        this.releases = releases;
        this.datasets = datasets;
        this.runs = runs;
        this.corpus = corpus;
        this.isolation = isolation;
        this.canonicalizer = new PushEvaluatorQualityCanonicalizer(mapper);
        this.clock = clock;
    }

    public Mono<PushGoldenControlIsolationPort.Receipt> attest(
        UUID projectId, UUID goldenDatasetId, UUID candidateId,
        UUID controlDatasetId, UUID controlRevisionId, String idempotencyKey
    ) {
        if (projectId == null || goldenDatasetId == null || candidateId == null
            || controlDatasetId == null || controlRevisionId == null
            || idempotencyKey == null || idempotencyKey.isBlank()) {
            return Mono.error(failure("GOLDEN_CONTROL_ISOLATION_REQUEST_INVALID"));
        }
        String keyHash = canonicalizer.sha256(idempotencyKey);
        return projects.requireProjectAccess(projectId)
            .flatMap(identity -> permissions.require(PUSH_QUALITY_EVALUATOR_APPROVE)
                .then(permissions.require(PUSH_QUALITY_EVALUATION_POLICY_MANAGE))
                .thenReturn(identity))
            .flatMap(identity -> isolation.inProjectIsolationTransaction(projectId,
                () -> attestAuthorized(projectId, goldenDatasetId, candidateId,
                    controlDatasetId, controlRevisionId, keyHash,
                    identity.userId())))
            .onErrorMap(DataIntegrityViolationException.class,
                error -> failure("GOLDEN_CONTROL_ISOLATION_SEAL_CONFLICT"));
    }

    Mono<PushGoldenControlIsolationPort.Receipt> attestAuthorized(
        UUID projectId, UUID goldenDatasetId, UUID candidateId,
        UUID controlDatasetId, UUID controlRevisionId, String keyHash, String actor
    ) {
        return Mono.zip(
            releases.findContext(projectId, goldenDatasetId),
            runs.findRevision(projectId, controlDatasetId, controlRevisionId),
            datasets.findFrozenInputBinding(projectId, goldenDatasetId)
        ).switchIfEmpty(Mono.error(failure("GOLDEN_CONTROL_ISOLATION_SCOPE_NOT_FOUND")))
            .flatMap(scope -> {
                var context = scope.getT1();
                var revision = scope.getT2();
                JsonNode binding = scope.getT3();
                if (!"AI_OPERATED".equals(context.authorityModel())
                    || !List.of("READY_TO_PUBLISH", "PUBLISHED").contains(context.status())
                    || !candidateId.equals(context.candidateId())
                    || controlDatasetId.equals(context.datasetId())
                    || controlRevisionId.equals(context.revisionId())
                    || revision.purpose() != DatasetPurpose.HELD_OUT
                    || revision.itemCount() < 120
                    || revision.contaminationStatus() == ContaminationStatus.CONTAMINATED) {
                    return Mono.error(failure("GOLDEN_CONTROL_ISOLATION_SCOPE_INVALID"));
                }
                String bindingHash = canonicalizer.sha256(binding);
                String requestHash = canonicalizer.sha256(Map.of(
                    "projectId", projectId, "goldenDatasetId", goldenDatasetId,
                    "candidateId", candidateId, "controlDatasetId", controlDatasetId,
                    "controlRevisionId", controlRevisionId,
                    "controlContentHash", revision.contentSha256(),
                    "bindingHash", bindingHash
                ));
                return isolation.find(projectId, controlRevisionId)
                    .flatMap(receipt -> {
                        if (!receipt.requestHash().equals(requestHash)
                            || !receipt.goldenDatasetId().equals(goldenDatasetId)
                            || !receipt.candidateId().equals(candidateId)
                            || revision.contaminationStatus() != ContaminationStatus.CLEAN) {
                            return Mono.error(failure("GOLDEN_CONTROL_ISOLATION_REPLAY_CONFLICT"));
                        }
                        return Mono.just(receipt.replayed());
                    })
                    .switchIfEmpty(Mono.defer(() -> runs.loadRevisionItems(controlRevisionId)
                        .sort(java.util.Comparator.comparingInt(
                            PushDatasetTestRunPort.RevisionItemSnapshot::ordinal))
                        .collectList().flatMap(items -> {
                            if (items.size() != revision.itemCount()) {
                                return Mono.error(failure("GOLDEN_CONTROL_ISOLATION_REVISION_INCOMPLETE"));
                            }
                            List<NormalizedContent> rows = items.stream().map(item ->
                                new NormalizedContent(item.input().title(), item.input().body(),
                                    item.input().insightTitle(), item.input().insightDescription())
                            ).toList();
                            Instant now = clock.instant();
                            return corpus.auditIndependentControl(projectId, goldenDatasetId,
                                controlDatasetId, controlRevisionId, rows, now)
                                .flatMap(evidence -> {
                                    validateEvidence(evidence, projectId, goldenDatasetId,
                                        controlDatasetId, controlRevisionId, rows.size(), bindingHash,
                                        canonicalizer.sha256(rows.stream().map(
                                            PushContentFingerprints::normalizedContentHash).toList()));
                                    String evidenceHash = canonicalizer.sha256(evidence);
                                    // The pre-run boundary is completion of the audit, not
                                    // its historical-reference cutoff at the start of the scan.
                                    Instant completedAt = clock.instant();
                                    UUID id = PushStableIds.forFact(goldenDatasetId,
                                        "independent-control-isolation", controlRevisionId.toString());
                                    return isolation.seal(new PushGoldenControlIsolationPort.Seal(
                                        id, projectId, goldenDatasetId, candidateId,
                                        context.evaluatorCode(), context.anchorEvaluatorVersionId(),
                                        controlDatasetId, controlRevisionId, revision.contentSha256(),
                                        rows.size(), canonicalizer.canonicalJson(binding), bindingHash,
                                        canonicalizer.canonicalJson(evidence), evidenceHash,
                                        evidence.path("referenceScopeHash").asText(), requestHash,
                                        keyHash, actor, completedAt
                                    )).flatMap(receipt -> runs.attestContamination(
                                        new PushDatasetTestRunPort.ContaminationAttestationCommand(
                                            PushStableIds.forFact(id, "clean", "v1"), projectId,
                                            controlDatasetId, controlRevisionId, ContaminationStatus.CLEAN,
                                            null, "Server-verified independent control isolation: " + evidenceHash,
                                            actor, requestHash, canonicalizer.sha256("control-clean:" + id), completedAt
                                        )).filter(clean -> clean.contaminationStatus() == ContaminationStatus.CLEAN)
                                        .switchIfEmpty(Mono.error(failure("GOLDEN_CONTROL_ISOLATION_CLEAN_FAILED")))
                                        .thenReturn(receipt));
                                });
                        })));
            });
    }

    private static void validateEvidence(JsonNode evidence, UUID projectId,
        UUID goldenDatasetId, UUID controlDatasetId, UUID controlRevisionId,
        int rowCount, String bindingHash, String inputHash) {
        if (evidence == null || !evidence.isObject()
            || !"ai-operated-golden-control-isolation-evidence-v1".equals(evidence.path("schemaVersion").asText())
            || !projectId.toString().equals(evidence.path("projectId").asText())
            || !goldenDatasetId.toString().equals(evidence.path("goldenDatasetId").asText())
            || !controlDatasetId.toString().equals(evidence.path("controlDatasetId").asText())
            || !controlRevisionId.toString().equals(evidence.path("controlRevisionId").asText())
            || evidence.path("sourceCount").asInt(-1) != rowCount
            || !Objects.equals(bindingHash, evidence.path("bindingHash").asText())
            || !Objects.equals(inputHash, evidence.path("inputHash").asText())
            || !"PASSED".equals(evidence.path("status").asText())
            || evidence.path("containsSourceContent").asBoolean(true)
            || evidence.path("referenceCount").asInt(-1) < 1
            || !evidence.path("referenceScopeHash").asText().matches("[0-9a-f]{64}")) {
            throw failure("GOLDEN_CONTROL_ISOLATION_EVIDENCE_INVALID");
        }
    }

    private static PushQualityFailure failure(String code) {
        return new PushQualityFailure(CONFLICT, code);
    }
}
