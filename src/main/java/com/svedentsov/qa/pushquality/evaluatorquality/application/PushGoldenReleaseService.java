package com.svedentsov.qa.pushquality.evaluatorquality.application;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.iam.security.PermissionDecisionService;
import com.svedentsov.qa.pushquality.application.PushProjectScopeAuthorizer;
import com.svedentsov.qa.pushquality.application.PushQualityFailure;
import com.svedentsov.qa.pushquality.application.port.artifact.PushArtifactStorePort;
import com.svedentsov.qa.pushquality.domain.PushContentFingerprints;
import com.svedentsov.qa.pushquality.domain.PushStableIds;
import com.svedentsov.qa.pushquality.evaluatorquality.application
    .PushGoldenReleasePort.MaterializedSource;
import com.svedentsov.qa.pushquality.evaluatorquality.application
    .PushGoldenReleasePort.ReleaseCandidate;
import com.svedentsov.qa.pushquality.evaluatorquality.application
    .PushGoldenReleasePort.ReleaseContext;
import com.svedentsov.qa.pushquality.evaluatorquality.application
    .PushGoldenReleasePort.ReleaseDecision;
import com.svedentsov.qa.pushquality.evaluatorquality.application
    .PushGoldenReleasePort.ReleaseSource;
import com.svedentsov.qa.shared.security.RequestIdentity;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.Clock;
import java.time.Instant;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

import static com.svedentsov.qa.iam.domain.IamPermissionCatalog
    .PUSH_QUALITY_EVALUATOR_APPROVE;
import static com.svedentsov.qa.iam.domain.IamPermissionCatalog
    .PUSH_QUALITY_EVALUATION_READ;
import static com.svedentsov.qa.iam.domain.IamPermissionCatalog
    .PUSH_QUALITY_GOLDEN_CURATE;
import static com.svedentsov.qa.pushquality.application.PushQualityFailure
    .FailureKind.BAD_REQUEST;
import static com.svedentsov.qa.pushquality.application.PushQualityFailure
    .FailureKind.CONFLICT;
import static com.svedentsov.qa.pushquality.application.PushQualityFailure
    .FailureKind.NOT_FOUND;
import static com.svedentsov.qa.pushquality.application.PushQualityFailure
    .FailureKind.UNAUTHORIZED;

/**
 * Creates one immutable all-evaluator HELD_OUT release candidate and keeps
 * its human QA-lead decision separate from the curator command.
 */
@Service
public final class PushGoldenReleaseService {

    private static final Set<String> VERDICTS = Set.of(
        "APPROVED", "REJECTED"
    );

    private final PushProjectScopeAuthorizer projects;
    private final PermissionDecisionService permissions;
    private final PushArtifactStorePort artifacts;
    private final PushGoldenReleasePort releases;
    private final PushEvaluatorQualityCanonicalizer canonicalizer;
    private final Clock clock;

    @Autowired
    public PushGoldenReleaseService(
        PushProjectScopeAuthorizer projects,
        PermissionDecisionService permissions,
        PushArtifactStorePort artifacts,
        PushGoldenReleasePort releases,
        ObjectMapper mapper
    ) {
        this(
            projects, permissions, artifacts, releases, mapper,
            Clock.systemUTC()
        );
    }

    PushGoldenReleaseService(
        PushProjectScopeAuthorizer projects,
        PermissionDecisionService permissions,
        PushArtifactStorePort artifacts,
        PushGoldenReleasePort releases,
        ObjectMapper mapper,
        Clock clock
    ) {
        this.projects = Objects.requireNonNull(projects, "projects");
        this.permissions = Objects.requireNonNull(permissions, "permissions");
        this.artifacts = Objects.requireNonNull(artifacts, "artifacts");
        this.releases = Objects.requireNonNull(releases, "releases");
        this.canonicalizer = new PushEvaluatorQualityCanonicalizer(
            Objects.requireNonNull(mapper, "mapper")
        );
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    public Mono<ReleaseCandidate> materialize(
        UUID projectId,
        UUID programId,
        long expectedProgramRevision,
        String idempotencyKey,
        UUID correlationId
    ) {
        requireRevision(programId, expectedProgramRevision);
        String key = idempotencyKey(idempotencyKey);
        return projects.requireProjectAccess(projectId)
            .flatMap(identity -> permissions.require(PUSH_QUALITY_GOLDEN_CURATE)
                .thenReturn(identity))
            .flatMap(identity -> Mono.zip(
                context(projectId, programId),
                releases.listReleaseSources(projectId, programId)
                    .sort(Comparator.comparingInt(ReleaseSource::ordinal)
                        .thenComparing(ReleaseSource::id))
                    .collectList()
            ).flatMap(parts -> materialize(
                identity, parts.getT1(), parts.getT2(),
                expectedProgramRevision, key, correlationId
            )));
    }

    public Mono<ReleaseContext> view(UUID projectId, UUID programId) {
        if (programId == null) {
            throw new PushQualityFailure(
                NOT_FOUND, "GOLDEN_PROGRAM_NOT_FOUND"
            );
        }
        return projects.requireProjectAccess(projectId)
            .flatMap(ignored -> permissions.require(
                PUSH_QUALITY_EVALUATION_READ
            ))
            .then(context(projectId, programId));
    }

    public Mono<ReleaseDecision> decide(
        UUID projectId,
        UUID programId,
        UUID candidateId,
        long expectedProgramRevision,
        String verdict,
        String rationale,
        String idempotencyKey,
        UUID correlationId
    ) {
        requireRevision(programId, expectedProgramRevision);
        if (candidateId == null) {
            throw new PushQualityFailure(
                BAD_REQUEST, "GOLDEN_RELEASE_CANDIDATE_REQUIRED"
            );
        }
        String normalizedVerdict = requiredUpper(verdict, "verdict", 32);
        if (!VERDICTS.contains(normalizedVerdict)) {
            throw new PushQualityFailure(
                BAD_REQUEST, "GOLDEN_RELEASE_VERDICT_INVALID"
            );
        }
        String normalizedRationale = required(rationale, "rationale", 2000);
        if (normalizedRationale.length() < 10) {
            throw new PushQualityFailure(
                BAD_REQUEST, "GOLDEN_RELEASE_RATIONALE_TOO_SHORT"
            );
        }
        String key = idempotencyKey(idempotencyKey);
        return projects.requireProjectAccess(projectId)
            .flatMap(identity -> permissions.require(
                PUSH_QUALITY_EVALUATOR_APPROVE
            ).thenReturn(identity))
            .flatMap(identity -> context(projectId, programId)
                .flatMap(context -> decide(
                    identity, context, candidateId,
                    expectedProgramRevision, normalizedVerdict,
                    normalizedRationale, key, correlationId
                )));
    }

    private Mono<ReleaseCandidate> materialize(
        RequestIdentity identity,
        ReleaseContext context,
        List<ReleaseSource> sources,
        long expectedProgramRevision,
        String idempotencyKey,
        UUID correlationId
    ) {
        String actor = actor(identity);
        UUID actorUserId = actorUserId(identity);
        String keyHash = PushEvaluatorQualityPolicyService.sha256Text(
            idempotencyKey
        );
        UUID candidateId = PushStableIds.forFact(
            context.programId(), "golden-release-candidate", keyHash
        );
        UUID datasetId = PushStableIds.forFact(
            candidateId, "golden-release-dataset", "HELD_OUT"
        );
        UUID revisionId = PushStableIds.forFact(
            candidateId, "golden-release-revision", "1"
        );
        UUID eventId = PushStableIds.forFact(
            candidateId, "golden-program-event",
            "GOLDEN_RELEASE_MATERIALIZED"
        );
        boolean fresh = "LABELING".equals(context.status())
            && context.aggregateRevision() == expectedProgramRevision
            && context.candidateId() == null;
        boolean replay = context.candidateId() != null
            && context.candidateId().equals(candidateId)
            && datasetId.equals(context.datasetId())
            && revisionId.equals(context.revisionId());
        if ((!fresh && !replay)
            || !"READY_TO_PUBLISH".equals(context.systemRecommendation())) {
            return Mono.error(new PushQualityFailure(
                CONFLICT, "GOLDEN_RELEASE_NOT_READY_OR_STALE"
            ));
        }
        if (sources.size() != context.selectedItemCount()
            || context.evaluatorCount() < 1
            || context.selectedItemCount() < 1) {
            return Mono.error(new PushQualityFailure(
                CONFLICT, "GOLDEN_RELEASE_SOURCE_SET_INCOMPLETE"
            ));
        }
        Map<String, Object> fingerprint = new LinkedHashMap<>();
        fingerprint.put("schemaVersion",
            "push-quality-golden-release-materialize-command-v1");
        fingerprint.put("projectId", context.projectId());
        fingerprint.put("programId", context.programId());
        fingerprint.put("expectedProgramRevision", expectedProgramRevision);
        fingerprint.put("registryHash", context.registryHash());
        fingerprint.put("sourceManifestHash", context.sourceManifestHash());
        fingerprint.put("profilePublicationId",
            context.profilePublicationId());
        fingerprint.put("executionPlanDigest",
            context.executionPlanDigest());
        fingerprint.put("selectedItemCount", context.selectedItemCount());
        fingerprint.put("evaluatorCount", context.evaluatorCount());
        fingerprint.put("sources", sources.stream().map(source -> Map.of(
            "id", source.id(),
            "ordinal", source.ordinal(),
            "contentSha256", source.contentSha256(),
            "normalizedSha256", source.normalizedSha256()
        )).toList());
        String requestFingerprint = canonicalizer.sha256(fingerprint);
        Instant now = clock.instant();
        return Flux.fromIterable(sources)
            .flatMapSequential(source -> materializeSource(context, source), 8)
            .collectList()
            .flatMap(materialized -> releases.materialize(
                new PushGoldenReleasePort.MaterializeRelease(
                    candidateId, datasetId, revisionId, eventId,
                    context.projectId(), context.programId(),
                    expectedProgramRevision, context.evaluatorCount(),
                    actor, actorUserId,
                    keyHash, requestFingerprint,
                    correlationId == null ? UUID.randomUUID()
                        : correlationId,
                    now, materialized
                )
            ))
            .switchIfEmpty(Mono.error(new PushQualityFailure(
                CONFLICT, "GOLDEN_RELEASE_MATERIALIZATION_CONFLICT"
            )));
    }

    private Mono<MaterializedSource> materializeSource(
        ReleaseContext context,
        ReleaseSource source
    ) {
        return artifacts.readGoldenSource(
                context.projectId(), context.programId(), source.id(),
                source.encryptedArtifactLocator()
            )
            .switchIfEmpty(Mono.error(new PushQualityFailure(
                CONFLICT, "GOLDEN_RELEASE_SOURCE_ARTIFACT_UNAVAILABLE"
            )))
            .map(content -> {
                String contentHash = PushContentFingerprints
                    .normalizedContentHash(content);
                String normalizedHash = PushGoldenOverlapFingerprint
                    .normalizedHash(content);
                if (!contentHash.equals(source.contentSha256())
                    || !normalizedHash.equals(source.normalizedSha256())) {
                    throw new PushQualityFailure(
                        CONFLICT, "GOLDEN_RELEASE_SOURCE_HASH_MISMATCH"
                    );
                }
                return new MaterializedSource(
                    source.id(), source.ordinal(), source.sourceKey(),
                    source.contentSha256(), source.normalizedSha256(),
                    source.sliceCodes(), content
                );
            })
            .onErrorMap(error -> error instanceof PushQualityFailure
                ? error : new PushQualityFailure(
                    CONFLICT,
                    "GOLDEN_RELEASE_SOURCE_ARTIFACT_UNAVAILABLE", error
                ));
    }

    private Mono<ReleaseDecision> decide(
        RequestIdentity identity,
        ReleaseContext context,
        UUID candidateId,
        long expectedProgramRevision,
        String verdict,
        String rationale,
        String idempotencyKey,
        UUID correlationId
    ) {
        boolean fresh = "READY_TO_PUBLISH".equals(context.status())
            && context.aggregateRevision() == expectedProgramRevision;
        boolean replay = Set.of("PUBLISHED", "CANCELLED")
            .contains(context.status());
        if ((!fresh && !replay)
            || !candidateId.equals(context.candidateId())
            || context.datasetId() == null
            || context.revisionId() == null
            || context.releaseHash() == null
            || !"READY_TO_PUBLISH".equals(context.systemRecommendation())) {
            return Mono.error(new PushQualityFailure(
                CONFLICT, "GOLDEN_RELEASE_DECISION_NOT_READY_OR_STALE"
            ));
        }
        String actor = actor(identity);
        UUID actorUserId = actorUserId(identity);
        String keyHash = PushEvaluatorQualityPolicyService.sha256Text(
            idempotencyKey
        );
        UUID decisionId = PushStableIds.forFact(
            candidateId, "golden-release-decision", keyHash
        );
        UUID contaminationEventId = PushStableIds.forFact(
            decisionId, "golden-contamination-event", verdict
        );
        UUID programEventId = PushStableIds.forFact(
            decisionId, "golden-program-event", verdict
        );
        Map<String, Object> fingerprint = new LinkedHashMap<>();
        fingerprint.put("schemaVersion",
            "push-quality-golden-release-decision-command-v1");
        fingerprint.put("projectId", context.projectId());
        fingerprint.put("programId", context.programId());
        fingerprint.put("candidateId", candidateId);
        fingerprint.put("expectedProgramRevision", expectedProgramRevision);
        fingerprint.put("systemRecommendation",
            context.systemRecommendation());
        fingerprint.put("releaseHash", context.releaseHash());
        fingerprint.put("verdict", verdict);
        fingerprint.put("rationale", rationale);
        return releases.decide(new PushGoldenReleasePort.DecideRelease(
                decisionId, contaminationEventId, programEventId,
                context.projectId(), context.programId(), candidateId,
                expectedProgramRevision, verdict, rationale,
                context.systemRecommendation(), context.releaseHash(),
                actor, actorUserId, keyHash,
                canonicalizer.sha256(fingerprint),
                correlationId == null ? UUID.randomUUID() : correlationId,
                clock.instant()
            ))
            .switchIfEmpty(Mono.error(new PushQualityFailure(
                CONFLICT, "GOLDEN_RELEASE_DECISION_CONFLICT"
            )));
    }

    private Mono<ReleaseContext> context(UUID projectId, UUID programId) {
        return releases.findContext(projectId, programId)
            .switchIfEmpty(Mono.error(new PushQualityFailure(
                NOT_FOUND, "GOLDEN_PROGRAM_NOT_FOUND"
            )));
    }

    private static void requireRevision(UUID programId, long revision) {
        if (programId == null) {
            throw new PushQualityFailure(
                NOT_FOUND, "GOLDEN_PROGRAM_NOT_FOUND"
            );
        }
        if (revision < 1) {
            throw new PushQualityFailure(
                BAD_REQUEST, "GOLDEN_PROGRAM_REVISION_INVALID"
            );
        }
    }

    private static String idempotencyKey(String value) {
        String result = value == null ? "" : value.trim();
        if (result.length() < 16 || result.length() > 128) {
            throw new PushQualityFailure(
                BAD_REQUEST,
                "IDEMPOTENCY_KEY_MUST_HAVE_16_TO_128_CHARACTERS"
            );
        }
        return result;
    }

    private static String required(String value, String field, int limit) {
        String result = value == null ? "" : value.trim();
        if (result.isEmpty() || result.length() > limit) {
            throw new PushQualityFailure(
                BAD_REQUEST, "GOLDEN_RELEASE_" + field.toUpperCase()
                    + "_INVALID"
            );
        }
        return result;
    }

    private static String requiredUpper(
        String value,
        String field,
        int limit
    ) {
        return required(value, field, limit)
            .toUpperCase(java.util.Locale.ROOT);
    }

    private static String actor(RequestIdentity identity) {
        if (identity == null || !identity.trustedForWorkflow()) {
            throw new PushQualityFailure(
                UNAUTHORIZED, "TRUSTED_LOCAL_HUMAN_REQUIRED"
            );
        }
        String value = identity.userId() == null
            ? identity.username() : identity.userId();
        if (value == null || value.isBlank()) {
            throw new PushQualityFailure(
                UNAUTHORIZED, "TRUSTED_LOCAL_HUMAN_REQUIRED"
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
}
