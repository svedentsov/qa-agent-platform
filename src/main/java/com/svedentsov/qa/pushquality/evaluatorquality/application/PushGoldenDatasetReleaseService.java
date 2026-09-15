package com.svedentsov.qa.pushquality.evaluatorquality.application;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.iam.security.PermissionDecisionService;
import com.svedentsov.qa.pushquality.application.PushProjectScopeAuthorizer;
import com.svedentsov.qa.pushquality.application.PushQualityFailure;
import com.svedentsov.qa.pushquality.application.port.artifact
    .PushArtifactStorePort;
import com.svedentsov.qa.pushquality.application.port.identity.PushActor;
import com.svedentsov.qa.pushquality.domain.PushContentFingerprints;
import com.svedentsov.qa.pushquality.domain.PushStableIds;
import com.svedentsov.qa.pushquality.evaluatorquality.application
    .PushGoldenDatasetReleasePort.MaterializedSource;
import com.svedentsov.qa.pushquality.evaluatorquality.application
    .PushGoldenDatasetReleasePort.ReleaseCandidate;
import com.svedentsov.qa.pushquality.evaluatorquality.application
    .PushGoldenDatasetReleasePort.ReleaseContext;
import com.svedentsov.qa.pushquality.evaluatorquality.application
    .PushGoldenDatasetReleasePort.ReleaseSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.Clock;
import java.time.Instant;
import java.util.*;

import static com.svedentsov.qa.iam.domain.IamPermissionCatalog
    .PUSH_QUALITY_GOLDEN_CURATE;
import static com.svedentsov.qa.pushquality.application.PushQualityFailure.FailureKind.*;

/**
 * Materializes the exact HELD_OUT candidate for one evaluator dataset.
 * Control and publication are owned by the native successor pipeline.
 */
@Service
public final class PushGoldenDatasetReleaseService {

    private static final String HUMAN_AUTHORITY = "HUMAN_INDEPENDENT";
    private static final String AI_AUTHORITY = "AI_OPERATED";
    private static final String HUMAN_ASSURANCE = "HUMAN_REVIEW";
    private static final String AI_ASSURANCE = "INDEPENDENT_CONTROL";
    private final PushProjectScopeAuthorizer projects;
    private final PermissionDecisionService permissions;
    private final PushArtifactStorePort artifacts;
    private final PushGoldenDatasetPort datasets;
    private final PushGoldenDatasetReleasePort releases;
    private final ObjectMapper mapper;
    private final PushEvaluatorQualityCanonicalizer canonicalizer;
    private final Clock clock;

    @Autowired
    public PushGoldenDatasetReleaseService(
        PushProjectScopeAuthorizer projects,
        PermissionDecisionService permissions,
        PushArtifactStorePort artifacts,
        PushGoldenDatasetPort datasets,
        PushGoldenDatasetReleasePort releases,
        ObjectMapper mapper
    ) {
        this(
            projects, permissions, artifacts, datasets, releases, mapper,
            Clock.systemUTC()
        );
    }

    PushGoldenDatasetReleaseService(
        PushProjectScopeAuthorizer projects,
        PermissionDecisionService permissions,
        PushArtifactStorePort artifacts,
        PushGoldenDatasetPort datasets,
        PushGoldenDatasetReleasePort releases,
        ObjectMapper mapper,
        Clock clock
    ) {
        this.projects = Objects.requireNonNull(projects, "projects");
        this.permissions = Objects.requireNonNull(permissions, "permissions");
        this.artifacts = Objects.requireNonNull(artifacts, "artifacts");
        this.datasets = Objects.requireNonNull(datasets, "datasets");
        this.releases = Objects.requireNonNull(releases, "releases");
        this.mapper = Objects.requireNonNull(mapper, "mapper");
        this.canonicalizer = new PushEvaluatorQualityCanonicalizer(mapper);
        this.clock = Objects.requireNonNull(clock, "clock");
    }


    public Mono<ReleaseCandidate> materialize(
        UUID projectId,
        UUID goldenDatasetId,
        long expectedDatasetRevision,
        PushGoldenAiExecution aiExecution,
        String idempotencyKey,
        UUID correlationId
    ) {
        requireRevision(goldenDatasetId, expectedDatasetRevision);
        String keyHash = hashKey(idempotencyKey);
        return projects.requireProjectAccess(projectId)
            .flatMap(identity -> permissions.require(
                PUSH_QUALITY_GOLDEN_CURATE
            ).thenReturn(identity))
            .flatMap(identity -> Mono.zip(
                context(projectId, goldenDatasetId),
                releases.listReleaseSources(projectId, goldenDatasetId)
                    .sort(Comparator.comparingInt(ReleaseSource::ordinal)
                        .thenComparing(ReleaseSource::id))
                    .collectList()
            ).flatMap(parts -> materialize(
                identity, parts.getT1(), parts.getT2(),
                expectedDatasetRevision, aiExecution, keyHash,
                correlationId
            )));
    }


    Mono<ReleaseCandidate> materialize(
        PushActor identity,
        ReleaseContext context,
        List<ReleaseSource> sources,
        long expectedRevision,
        PushGoldenAiExecution aiExecution,
        String keyHash,
        UUID correlationId
    ) {
        boolean fresh = "READY_TO_PUBLISH".equals(context.status())
            && context.aggregateRevision() == expectedRevision
            && context.candidateId() == null;
        boolean replay = context.candidateId() != null;
        if (!fresh && !replay) {
            return Mono.error(new PushQualityFailure(
                CONFLICT, "GOLDEN_DATASET_RELEASE_NOT_READY_OR_STALE"
            ));
        }
        if (!"CLEAN".equals(context.contaminationStatus())
            || context.sourceManifestHash() == null
            || context.readinessHash() == null
            || context.attestationHash() == null
            || context.itemCount() < 120
            || sources.size() != context.itemCount()) {
            return Mono.error(new PushQualityFailure(
                CONFLICT, "GOLDEN_DATASET_RELEASE_EVIDENCE_INCOMPLETE"
            ));
        }
        String authorityModel = authorityModel(context.authorityModel());
        String assuranceModel = assuranceModel(
            authorityModel, context.assuranceModel()
        );
        if (AI_AUTHORITY.equals(authorityModel)
            && !sha256(context.authorityManifestHash())) {
            return Mono.error(new PushQualityFailure(
                CONFLICT,
                "GOLDEN_DATASET_AI_AUTHORITY_MANIFEST_REQUIRED"
            ));
        }
        if (AI_AUTHORITY.equals(authorityModel)) {
            validateAiExecution(aiExecution);
        } else if (aiExecution != null) {
            return Mono.error(new PushQualityFailure(
                BAD_REQUEST,
                "GOLDEN_DATASET_HUMAN_RELEASE_FORBIDS_AI_EXECUTION"
            ));
        }
        String actor = actor(identity);
        UUID actorUserId = actorUserId(identity);
        UUID candidateId = PushStableIds.forFact(
            context.goldenDatasetId(), "golden-dataset-release-candidate",
            keyHash
        );
        UUID datasetId = PushStableIds.forFact(
            candidateId, "golden-dataset-held-out", "1"
        );
        UUID revisionId = PushStableIds.forFact(
            candidateId, "golden-dataset-revision", "1"
        );
        UUID executionReceiptId = AI_AUTHORITY.equals(authorityModel)
            ? aiExecution.receiptId() : null;
        if (replay && !candidateId.equals(context.candidateId())) {
            return Mono.error(new PushQualityFailure(
                CONFLICT, "GOLDEN_DATASET_RELEASE_IDEMPOTENCY_CONFLICT"
            ));
        }
        Map<String, Object> fingerprint = new LinkedHashMap<>();
        fingerprint.put("schemaVersion",
            "push-quality-golden-dataset-release-command-v1");
        fingerprint.put("projectId", context.projectId());
        fingerprint.put("goldenDatasetId", context.goldenDatasetId());
        fingerprint.put("evaluatorCode", context.evaluatorCode());
        fingerprint.put("anchorEvaluatorVersionId",
            context.anchorEvaluatorVersionId());
        fingerprint.put("expectedDatasetRevision", expectedRevision);
        fingerprint.put("registryHash", context.registryHash());
        fingerprint.put("sourceManifestHash", context.sourceManifestHash());
        fingerprint.put("readinessHash", context.readinessHash());
        fingerprint.put("attestationHash", context.attestationHash());
        fingerprint.put("oracleContractHash", context.oracleContractHash());
        fingerprint.put("compatibilityPolicyHash",
            context.compatibilityPolicyHash());
        fingerprint.put("authorityModel", authorityModel);
        fingerprint.put("authorityManifestHash",
            context.authorityManifestHash() == null
                ? "NONE" : context.authorityManifestHash());
        fingerprint.put("assuranceModel", assuranceModel);
        if (aiExecution != null) {
            fingerprint.put("releaseExecutionReceiptId", executionReceiptId);
            fingerprint.put("principalGrantId",
                aiExecution.principalGrantId());
            fingerprint.put("traceId", aiExecution.traceId());
            fingerprint.put("executionInputHash", aiExecution.inputHash());
            fingerprint.put("attestationStrength",
                aiExecution.attestationStrength());
        }
        fingerprint.put("sources", sources.stream().map(source -> Map.of(
            "id", source.id(),
            "ordinal", source.ordinal(),
            "contentSha256", source.contentSha256(),
            "normalizedSha256", source.normalizedSha256(),
            "oracleHash", source.oracleHash()
        )).toList());
        String requestFingerprint = canonicalizer.sha256(fingerprint);
        Instant now = clock.instant();
        return Flux.fromIterable(sources)
            .flatMapSequential(source -> materializeSource(
                context, source
            ), 8)
            .collectList()
            .flatMap(materialized -> releases.materialize(
                new PushGoldenDatasetReleasePort.MaterializeRelease(
                    candidateId, datasetId, revisionId,
                    PushStableIds.forFact(
                        candidateId, "golden-dataset-revision-attestation",
                        "CLEAN"
                    ),
                    PushStableIds.forFact(
                        candidateId, "golden-dataset-event",
                        "RELEASE_MATERIALIZED"
                    ),
                    context.projectId(), context.goldenDatasetId(),
                    expectedRevision, actor, actorUserId, keyHash,
                    requestFingerprint, correlationId == null
                    ? UUID.randomUUID() : correlationId,
                    now, materialized, authorityModel,
                    context.authorityManifestHash(), assuranceModel,
                    executionReceiptId, aiExecution,
                    context.evaluatorCode()
                )
            ))
            .switchIfEmpty(Mono.error(new PushQualityFailure(
                CONFLICT, "GOLDEN_DATASET_RELEASE_MATERIALIZATION_CONFLICT"
            )));
    }

    private Mono<MaterializedSource> materializeSource(
        ReleaseContext context,
        ReleaseSource source
    ) {
        return artifacts.readGoldenDatasetSource(
                context.projectId(), context.goldenDatasetId(), source.id(),
                source.artifactLocator()
            )
            .switchIfEmpty(Mono.error(new PushQualityFailure(
                CONFLICT, "GOLDEN_DATASET_RELEASE_SOURCE_UNAVAILABLE"
            )))
            .map(content -> {
                String contentHash = PushContentFingerprints
                    .normalizedContentHash(content);
                String normalizedHash = PushGoldenOverlapFingerprint
                    .normalizedHash(content);
                if (!contentHash.equals(source.contentSha256())
                    || !normalizedHash.equals(source.normalizedSha256())) {
                    throw new PushQualityFailure(
                        CONFLICT,
                        "GOLDEN_DATASET_RELEASE_SOURCE_HASH_MISMATCH"
                    );
                }
                return new MaterializedSource(
                    source.id(), source.ordinal(), source.sourceKey(),
                    source.contentSha256(), source.normalizedSha256(),
                    source.sliceCodes(), source.oracleSnapshot(),
                    source.oracleHash(), source.finalLabel(), content
                );
            })
            .onErrorMap(error -> error instanceof PushQualityFailure
                ? error : new PushQualityFailure(
                CONFLICT,
                "GOLDEN_DATASET_RELEASE_SOURCE_UNAVAILABLE", error
            ));
    }

    private static void validateAiExecution(
        PushGoldenAiExecution execution
    ) {
        if (execution == null) {
            throw new PushQualityFailure(
                BAD_REQUEST, "GOLDEN_DATASET_AI_EXECUTION_EVIDENCE_INVALID"
            );
        }
    }

    private static String authorityModel(String value) {
        String normalized = value == null ? "" : value.trim().toUpperCase(
            java.util.Locale.ROOT
        );
        if (!Set.of(HUMAN_AUTHORITY, AI_AUTHORITY).contains(normalized)) {
            throw new PushQualityFailure(
                CONFLICT, "GOLDEN_DATASET_AUTHORITY_MODEL_INVALID"
            );
        }
        return normalized;
    }

    private static String assuranceModel(
        String authorityModel,
        String assuranceModel
    ) {
        String authority = authorityModel(authorityModel);
        String expected = AI_AUTHORITY.equals(authority)
            ? AI_ASSURANCE : HUMAN_ASSURANCE;
        String normalized = assuranceModel == null
            ? "" : assuranceModel.trim().toUpperCase(
            java.util.Locale.ROOT
        );
        if (!expected.equals(normalized)) {
            throw new PushQualityFailure(
                CONFLICT, "GOLDEN_DATASET_ASSURANCE_MODEL_INVALID"
            );
        }
        return normalized;
    }

    private static boolean sha256(String value) {
        return value != null && value.matches("[0-9a-f]{64}");
    }

    private Mono<ReleaseContext> context(
        UUID projectId,
        UUID goldenDatasetId
    ) {
        return releases.findContext(projectId, goldenDatasetId)
            .switchIfEmpty(Mono.error(new PushQualityFailure(
                NOT_FOUND, "GOLDEN_DATASET_NOT_FOUND"
            )));
    }

    private static void requireRevision(UUID id, long revision) {
        requireId(id, "GOLDEN_DATASET_NOT_FOUND");
        if (revision < 1) {
            throw new PushQualityFailure(
                BAD_REQUEST, "GOLDEN_DATASET_REVISION_INVALID"
            );
        }
    }

    private static void requireId(UUID id, String code) {
        if (id == null) throw new PushQualityFailure(NOT_FOUND, code);
    }

    private static String hashKey(String value) {
        String key = value == null ? "" : value.trim();
        if (key.length() < 16 || key.length() > 128) {
            throw new PushQualityFailure(
                BAD_REQUEST,
                "IDEMPOTENCY_KEY_MUST_HAVE_16_TO_128_CHARACTERS"
            );
        }
        return PushEvaluatorQualityPolicyService.sha256Text(key);
    }

    private static String required(
        String value,
        String field,
        int limit
    ) {
        String result = value == null ? "" : value.trim();
        if (result.isEmpty() || result.length() > limit) {
            throw new PushQualityFailure(
                BAD_REQUEST, "GOLDEN_DATASET_RELEASE_" + field + "_INVALID"
            );
        }
        return result;
    }

    private static String actor(PushActor identity) {
        if (identity == null || !identity.trustedForWorkflow()) {
            throw new PushQualityFailure(
                UNAUTHORIZED, "TRUSTED_LOCAL_HUMAN_REQUIRED"
            );
        }
        String value = identity.userId() == null
            ? identity.username().orElse(null) : identity.userId();
        if (value == null || value.isBlank()) {
            throw new PushQualityFailure(
                UNAUTHORIZED, "TRUSTED_LOCAL_HUMAN_REQUIRED"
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
}
