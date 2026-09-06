package com.svedentsov.qa.pushquality.evaluatorquality.application;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.iam.security.PermissionDecisionService;
import com.svedentsov.qa.pushquality.application.PushProjectScopeAuthorizer;
import com.svedentsov.qa.pushquality.application.PushQualityFailure;
import com.svedentsov.qa.pushquality.application.port.identity.PushActor;
import com.svedentsov.qa.pushquality.domain.PushStableIds;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.Clock;
import java.util.*;
import java.util.stream.Collectors;

import static com.svedentsov.qa.iam.domain.IamPermissionCatalog
    .PUSH_QUALITY_EVALUATION_READ;
import static com.svedentsov.qa.iam.domain.IamPermissionCatalog
    .PUSH_QUALITY_GOLDEN_CURATE;
import static com.svedentsov.qa.pushquality.application.PushQualityFailure.FailureKind.*;

@Service
public final class PushGoldenDatasetService {

    private static final Set<String> WORKFLOW_ROLES = Set.of(
        "REVIEWER_A", "REVIEWER_B", "ADJUDICATOR", "QA_LEAD"
    );

    public record Registry(
        PushGoldenDatasetPort.Progress progress,
        List<PushGoldenDatasetPort.DatasetSummary> datasets
    ) {
        public Registry {
            datasets = List.copyOf(datasets);
        }
    }

    /**
     * The current program read model used by the canonical dataset catalog.
     * No Golden dataset identifiers are translated to materialization or
     * publication identifiers here.
     */
    public record CurrentCatalog(
        PushGoldenDatasetPort.Progress progress,
        List<PushGoldenDatasetPort.DatasetSummary> datasets
    ) {
        public CurrentCatalog {
            datasets = List.copyOf(datasets);
        }
    }

    public record ParticipantAssignment(
        UUID membershipId,
        UUID userId,
        String role,
        String assignmentReason
    ) {
    }

    private final PushProjectScopeAuthorizer projects;

    public record EvaluatorDatasets(List<PushGoldenDatasetPort.DatasetSummary> datasets, UUID nextAfterId) {
        public EvaluatorDatasets {
            datasets = List.copyOf(datasets);
        }
    }

    public Mono<EvaluatorDatasets> forEvaluator(UUID projectId, String evaluatorCode, UUID afterId, int limit) {
        if (evaluatorCode == null || !evaluatorCode.matches("^[A-Z][A-Z0-9_]{1,119}$") || limit < 1 || limit > 100) {
            return Mono.error(new PushQualityFailure(BAD_REQUEST, "GOLDEN_DATASET_PAGE_INVALID"));
        }
        return projects.requireProjectAccess(projectId)
            .then(permissions.require(PUSH_QUALITY_EVALUATION_READ))
            .then(Mono.defer(() -> datasets.listForEvaluator(projectId, evaluatorCode, afterId, limit + 1).collectList()))
            .map(rows -> new EvaluatorDatasets(rows.stream().limit(limit).toList(),
                rows.size() > limit ? rows.get(limit - 1).id() : null));
    }

    private final PermissionDecisionService permissions;
    private final PushGoldenDatasetPort datasets;
    private final ObjectMapper mapper;
    private final PushEvaluatorQualityCanonicalizer canonicalizer;
    private final Clock clock;

    @Autowired
    public PushGoldenDatasetService(
        PushProjectScopeAuthorizer projects,
        PermissionDecisionService permissions,
        PushGoldenDatasetPort datasets,
        ObjectMapper mapper
    ) {
        this(projects, permissions, datasets, mapper, Clock.systemUTC());
    }

    PushGoldenDatasetService(
        PushProjectScopeAuthorizer projects,
        PermissionDecisionService permissions,
        PushGoldenDatasetPort datasets,
        ObjectMapper mapper,
        Clock clock
    ) {
        this.projects = Objects.requireNonNull(projects, "projects");
        this.permissions = Objects.requireNonNull(permissions, "permissions");
        this.datasets = Objects.requireNonNull(datasets, "datasets");
        this.mapper = Objects.requireNonNull(mapper, "mapper");
        this.canonicalizer = new PushEvaluatorQualityCanonicalizer(mapper);
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    public Mono<Registry> registry(UUID projectId, UUID programId) {
        return authorize(projectId)
            .then(Mono.defer(() -> programId == null
                ? datasets.findLatestProgramId(projectId)
                : Mono.just(programId)))
            .switchIfEmpty(Mono.error(new PushQualityFailure(
                NOT_FOUND, "GOLDEN_PROGRAM_NOT_FOUND"
            )))
            .flatMap(resolvedProgramId -> Mono.zip(
                datasets.progress(projectId, resolvedProgramId),
                datasets.list(projectId, resolvedProgramId).collectList()
            ))
            .switchIfEmpty(Mono.error(new PushQualityFailure(
                NOT_FOUND, "GOLDEN_DATASET_REGISTRY_NOT_FOUND"
            )))
            .map(value -> new Registry(value.getT1(), value.getT2()));
    }

    public Mono<CurrentCatalog> currentCatalog(UUID projectId) {
        return authorize(projectId)
            .then(datasets.findLatestProgramId(projectId))
            .flatMap(programId -> Mono.zip(
                datasets.progress(projectId, programId),
                datasets.list(projectId, programId).collectList()
            ))
            .map(value -> new CurrentCatalog(value.getT1(), value.getT2()))
            .defaultIfEmpty(new CurrentCatalog(null, List.of()));
    }

    public Mono<Set<UUID>> allBackingDatasetIds(UUID projectId) {
        return authorize(projectId)
            .thenMany(Flux.defer(() -> datasets.listBackingDatasetIds(projectId)))
            .collect(Collectors.toUnmodifiableSet());
    }

    public Mono<PushGoldenDatasetPort.DatasetSummary> find(
        UUID projectId,
        UUID goldenDatasetId
    ) {
        if (goldenDatasetId == null) {
            return Mono.error(new PushQualityFailure(
                NOT_FOUND, "GOLDEN_DATASET_NOT_FOUND"
            ));
        }
        return authorize(projectId)
            .then(datasets.find(projectId, goldenDatasetId))
            .switchIfEmpty(Mono.error(new PushQualityFailure(
                NOT_FOUND, "GOLDEN_DATASET_NOT_FOUND"
            )));
    }

    public Mono<PushGoldenDatasetPort.FrozenRegistry> freezeRegistry(
        UUID projectId,
        UUID goldenDatasetId,
        long expectedRevision,
        List<ParticipantAssignment> participants,
        String idempotencyKey,
        UUID correlationId
    ) {
        if (goldenDatasetId == null || expectedRevision < 1) {
            return Mono.error(new PushQualityFailure(
                BAD_REQUEST, "GOLDEN_DATASET_REVISION_INVALID"
            ));
        }
        String key = idempotencyKey(idempotencyKey);
        List<ParticipantAssignment> roster = validateRoster(participants);
        return projects.requireProjectAccess(projectId)
            .flatMap(identity -> permissions.require(PUSH_QUALITY_GOLDEN_CURATE)
                .thenReturn(identity))
            .flatMap(identity -> datasets.find(projectId, goldenDatasetId)
                .switchIfEmpty(Mono.error(new PushQualityFailure(
                    NOT_FOUND, "GOLDEN_DATASET_NOT_FOUND"
                )))
                .flatMap(dataset -> freezeRegistry(
                    identity, dataset, expectedRevision, roster, key,
                    correlationId
                )));
    }

    private Mono<PushGoldenDatasetPort.FrozenRegistry> freezeRegistry(
        PushActor identity,
        PushGoldenDatasetPort.DatasetSummary dataset,
        long expectedRevision,
        List<ParticipantAssignment> roster,
        String idempotencyKey,
        UUID correlationId
    ) {
        UUID actorUserId = actorUserId(identity);
        if (roster.stream().anyMatch(value -> actorUserId.equals(value.userId()))) {
            return Mono.error(new PushQualityFailure(
                BAD_REQUEST, "GOLDEN_DATASET_FIVE_DISTINCT_HUMANS_REQUIRED"
            ));
        }
        List<PushGoldenDatasetPort.ParticipantAssignment> assignments =
            roster.stream()
                .sorted(Comparator.comparing(ParticipantAssignment::role))
                .map(value -> new PushGoldenDatasetPort.ParticipantAssignment(
                    PushStableIds.forFact(
                        dataset.id(), "golden-dataset-participant",
                        value.role() + ":" + value.userId()
                    ),
                    value.membershipId(), value.userId(), value.role(),
                    value.assignmentReason(), "HUMAN", null
                ))
                .collect(java.util.stream.Collectors.toCollection(
                    java.util.ArrayList::new
                ));
        assignments.add(new PushGoldenDatasetPort.ParticipantAssignment(
            PushStableIds.forFact(
                dataset.id(), "golden-dataset-participant",
                "CURATOR:" + actorUserId
            ),
            null, actorUserId, "CURATOR",
            "Независимый куратор Golden-набора выбранной проверки.", "HUMAN", null
        ));
        assignments.sort(Comparator.comparing(
            PushGoldenDatasetPort.ParticipantAssignment::role
        ));

        Map<String, Object> snapshot = new LinkedHashMap<>();
        snapshot.put("schemaVersion",
            "push-quality-golden-dataset-registry-v1");
        snapshot.put("projectId", dataset.projectId());
        snapshot.put("programId", dataset.programId());
        snapshot.put("goldenDatasetId", dataset.id());
        snapshot.put("evaluatorCode", dataset.evaluatorCode());
        snapshot.put("anchorEvaluatorVersionId",
            dataset.anchorEvaluatorVersionId());
        snapshot.put("anchorEvaluatorVersion",
            dataset.anchorEvaluatorVersionNumber());
        snapshot.put("expectedRevision", expectedRevision);
        snapshot.put("participants", assignments.stream().map(value -> Map.of(
            "userId", value.userId(), "role", value.role()
        )).toList());
        String requestFingerprint = canonicalizer.sha256(snapshot);
        return datasets.freezeRegistry(new PushGoldenDatasetPort.FreezeRegistry(
            PushStableIds.forFact(
                dataset.id(), "golden-dataset-event",
                "REGISTRY_FROZEN:" + requestFingerprint
            ),
            dataset.projectId(), dataset.id(), expectedRevision,
            List.copyOf(assignments), mapper.valueToTree(snapshot),
            requestFingerprint,
            PushEvaluatorQualityPolicyService.sha256Text(idempotencyKey),
            actor(identity), actorUserId,
            correlationId == null ? UUID.randomUUID() : correlationId,
            clock.instant(), null
        )).switchIfEmpty(Mono.error(new PushQualityFailure(
            CONFLICT,
            "GOLDEN_DATASET_REGISTRY_CONFLICT_OR_IDEMPOTENCY_MISMATCH"
        )));
    }

    private Mono<Void> authorize(UUID projectId) {
        return projects.requireProjectAccess(projectId)
            .then(permissions.require(PUSH_QUALITY_EVALUATION_READ));
    }

    private static List<ParticipantAssignment> validateRoster(
        List<ParticipantAssignment> values
    ) {
        List<ParticipantAssignment> roster = List.copyOf(
            values == null ? List.of() : values
        );
        if (roster.size() != WORKFLOW_ROLES.size()
            || roster.stream().anyMatch(value -> value == null
            || value.membershipId() == null || value.userId() == null
            || value.role() == null
            || !WORKFLOW_ROLES.contains(value.role().trim())
            || value.assignmentReason() == null
            || value.assignmentReason().isBlank()
            || value.assignmentReason().trim().length() > 500)
            || roster.stream().map(value -> value.role().trim()).distinct()
            .count() != WORKFLOW_ROLES.size()
            || roster.stream().map(ParticipantAssignment::userId).distinct()
            .count() != WORKFLOW_ROLES.size()
            || roster.stream().map(ParticipantAssignment::membershipId).distinct()
            .count() != WORKFLOW_ROLES.size()) {
            throw new PushQualityFailure(
                BAD_REQUEST, "GOLDEN_DATASET_PARTICIPANT_ROSTER_INVALID"
            );
        }
        return roster.stream().map(value -> new ParticipantAssignment(
            value.membershipId(), value.userId(), value.role().trim(),
            value.assignmentReason().trim()
        )).toList();
    }

    private static String idempotencyKey(String value) {
        String key = value == null ? "" : value.trim();
        if (key.length() < 16 || key.length() > 128) {
            throw new PushQualityFailure(
                BAD_REQUEST, "IDEMPOTENCY_KEY_MUST_HAVE_16_TO_128_CHARACTERS"
            );
        }
        return key;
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
}
