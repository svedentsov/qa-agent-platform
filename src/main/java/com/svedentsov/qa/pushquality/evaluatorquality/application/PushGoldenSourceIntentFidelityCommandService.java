package com.svedentsov.qa.pushquality.evaluatorquality.application;

import com.svedentsov.qa.iam.security.PermissionDecisionService;
import com.svedentsov.qa.pushquality.application.PushProjectScopeAuthorizer;
import com.svedentsov.qa.pushquality.application.PushQualityFailure;
import com.svedentsov.qa.pushquality.application.port.identity.PushActor;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.time.Clock;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;
import java.util.regex.Pattern;

import static com.svedentsov.qa.iam.domain.IamPermissionCatalog.PUSH_QUALITY_GOLDEN_CURATE;
import static com.svedentsov.qa.pushquality.application.PushQualityFailure.FailureKind.*;

/**
 * Records exactly one human source-intent observation. It does not establish
 * readiness: the PostgreSQL gate remains the sole proof of two independent
 * approved MATCH observations.
 */
@Service
public final class PushGoldenSourceIntentFidelityCommandService {
    private static final Pattern SHA256 = Pattern.compile("[0-9a-f]{64}");
    private static final Pattern EVALUATOR_CODE = Pattern.compile(
        "[A-Z][A-Z0-9_]{1,119}"
    );

    private final PushProjectScopeAuthorizer projects;
    private final PermissionDecisionService permissions;
    private final PushGoldenSourceIntentFidelityService fidelity;
    private final PushGoldenSourceIntentFidelityAuditPort audit;
    private final Clock clock;

    public PushGoldenSourceIntentFidelityCommandService(
        PushProjectScopeAuthorizer projects,
        PermissionDecisionService permissions,
        PushGoldenSourceIntentFidelityService fidelity,
        PushGoldenSourceIntentFidelityAuditPort audit,
        Clock clock
    ) {
        this.projects = Objects.requireNonNull(projects, "projects");
        this.permissions = Objects.requireNonNull(permissions, "permissions");
        this.fidelity = Objects.requireNonNull(fidelity, "fidelity");
        this.audit = Objects.requireNonNull(audit, "audit");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    /**
     * Browser-supplied values deliberately exclude actor, reviewer role and
     * observedAt. The server derives all three from trusted state.
     */
    public record RecordObservationCommand(
        UUID programId,
        String evaluatorCode,
        UUID waveId,
        UUID sourceItemId,
        UUID intentEventId,
        PushGoldenSourceIntentFidelity.Verdict verdict,
        String observedContentSha256,
        String evidenceHash,
        long waveRevision
    ) {
        @Override
        public String toString() {
            return "SourceIntentFidelityObservationCommand[REDACTED]";
        }
    }

    /**
     * Metadata-only acknowledgement of one persisted observation, never gate approval.
     */
    public record ObservationReceipt(
        UUID observationId,
        UUID projectId,
        UUID goldenDatasetId,
        UUID waveId,
        UUID sourceItemId,
        PushGoldenSourceIntentFidelity.Verdict verdict,
        PushGoldenSourceIntentFidelity.ReviewerRole reviewerRole,
        long datasetRevision,
        long waveRevision,
        Instant recordedAt
    ) {
    }

    public Mono<ObservationReceipt> record(
        UUID projectId,
        UUID goldenDatasetId,
        String ifMatch,
        RecordObservationCommand command
    ) {
        return Mono.defer(() -> {
            UUID commandId = UUID.randomUUID();
            Mono<PushActor> authorization = Mono.defer(() ->
                projects.requireProjectAccess(projectId)
                    .flatMap(identity -> permissions.require(
                        PUSH_QUALITY_GOLDEN_CURATE
                    ).thenReturn(identity))
            );
            return authorization
                .switchIfEmpty(Mono.error(failure(
                    UNAUTHORIZED,
                    "SOURCE_INTENT_FIDELITY_AUTHORIZATION_EMPTY"
                )))
                .onErrorResume(error -> refuse(
                    commandId,
                    projectId,
                    goldenDatasetId,
                    command,
                    error
                ))
                .flatMap(identity -> recordAuthorized(
                    commandId, identity, projectId, goldenDatasetId, ifMatch,
                    command
                ));
        });
    }

    private Mono<ObservationReceipt> recordAuthorized(
        UUID commandId,
        PushActor identity,
        UUID projectId,
        UUID goldenDatasetId,
        String ifMatch,
        RecordObservationCommand command
    ) {
        final Prepared prepared;
        final UUID actorUserId;
        try {
            prepared = prepare(projectId, goldenDatasetId, ifMatch, command);
            actorUserId = trustedActor(identity);
        } catch (PushQualityFailure failure) {
            return refuse(commandId, projectId, goldenDatasetId, command, failure);
        }

        return fidelity.findActiveLocalHumanReviewerRole(
                prepared.scope(), actorUserId
            )
            .switchIfEmpty(Mono.defer(() -> refuse(
                commandId,
                projectId,
                goldenDatasetId,
                command,
                failure(CONFLICT, "SOURCE_INTENT_FIDELITY_REVIEWER_NOT_ELIGIBLE")
            )))
            .flatMap(reviewerRole -> {
                Instant observedAt = clock.instant();
                UUID observationId = UUID.randomUUID();
                var observation = new PushGoldenSourceIntentFidelity.Observation(
                    observationId,
                    prepared.scope(),
                    prepared.sourceItemId(),
                    prepared.intentEventId(),
                    actorUserId,
                    reviewerRole,
                    prepared.verdict(),
                    prepared.observedContentSha256(),
                    prepared.evidenceHash(),
                    prepared.datasetRevision(),
                    prepared.waveRevision(),
                    observedAt
                );
                return fidelity.record(observation)
                    .thenReturn(new ObservationReceipt(
                        observationId,
                        projectId,
                        goldenDatasetId,
                        prepared.scope().waveId(),
                        prepared.sourceItemId(),
                        prepared.verdict(),
                        reviewerRole,
                        prepared.datasetRevision(),
                        prepared.waveRevision(),
                        observedAt
                    ))
                    .onErrorResume(PushQualityFailure.class, failure ->
                        refuse(
                            commandId,
                            projectId,
                            goldenDatasetId,
                            command,
                            failure
                        )
                    );
            });
    }

    private <T> Mono<T> refuse(
        UUID commandId,
        UUID projectId,
        UUID goldenDatasetId,
        RecordObservationCommand command,
        Throwable failure
    ) {
        return Mono.defer(() -> audit.refused(
                new PushGoldenSourceIntentFidelityAuditPort.Refusal(
                    projectId,
                    goldenDatasetId,
                    command == null ? null : command.waveId(),
                    command == null ? null : command.sourceItemId(),
                    commandId,
                    refusalCode(failure),
                    clock.instant()
                )
            ))
            .then(Mono.error(failure));
    }

    private static String refusalCode(Throwable failure) {
        return failure instanceof PushQualityFailure typed
            ? typed.code()
            : "SOURCE_INTENT_FIDELITY_AUTHORIZATION_FAILED";
    }

    private static Prepared prepare(
        UUID projectId,
        UUID goldenDatasetId,
        String ifMatch,
        RecordObservationCommand command
    ) {
        if (projectId == null || goldenDatasetId == null || command == null
            || command.programId() == null || command.waveId() == null
            || command.sourceItemId() == null || command.intentEventId() == null
            || command.verdict() == null
            || !EVALUATOR_CODE.matcher(nullToEmpty(command.evaluatorCode())).matches()
            || !SHA256.matcher(nullToEmpty(command.observedContentSha256())).matches()
            || !SHA256.matcher(nullToEmpty(command.evidenceHash())).matches()
            || command.waveRevision() < 1) {
            throw failure(BAD_REQUEST, "SOURCE_INTENT_FIDELITY_REQUEST_INVALID");
        }
        long datasetRevision = datasetRevision(ifMatch);
        var scope = new PushGoldenSourceIntentFidelity.Scope(
            projectId,
            command.programId(),
            goldenDatasetId,
            command.evaluatorCode(),
            command.waveId()
        );
        return new Prepared(
            scope,
            command.sourceItemId(),
            command.intentEventId(),
            command.verdict(),
            command.observedContentSha256(),
            command.evidenceHash(),
            datasetRevision,
            command.waveRevision()
        );
    }

    private static UUID trustedActor(PushActor identity) {
        if (identity == null
            || identity.trustLevel() != PushActor.TrustLevel.AUTHENTICATED
            || !identity.trustedForWorkflow()
            || identity.userId() == null
            || identity.userId().isBlank()) {
            throw failure(UNAUTHORIZED, "SOURCE_INTENT_FIDELITY_ACTOR_REQUIRED");
        }
        try {
            return UUID.fromString(identity.userId().trim());
        } catch (IllegalArgumentException invalid) {
            throw failure(UNAUTHORIZED, "SOURCE_INTENT_FIDELITY_ACTOR_REQUIRED");
        }
    }

    private static long datasetRevision(String ifMatch) {
        if (ifMatch == null || ifMatch.isBlank()) {
            throw failure(
                PRECONDITION_REQUIRED,
                "SOURCE_INTENT_FIDELITY_DATASET_REVISION_REQUIRED"
            );
        }
        String normalized = ifMatch.trim();
        if (normalized.length() > 64 || normalized.contains(",")) {
            throw failure(
                PRECONDITION_REQUIRED,
                "SOURCE_INTENT_FIDELITY_DATASET_REVISION_INVALID"
            );
        }
        if (normalized.startsWith("W/")) {
            normalized = normalized.substring(2).trim();
        }
        if (normalized.length() >= 2
            && normalized.startsWith("\"")
            && normalized.endsWith("\"")) {
            normalized = normalized.substring(1, normalized.length() - 1);
        }
        if (!normalized.matches("[1-9][0-9]{0,18}")) {
            throw failure(
                PRECONDITION_REQUIRED,
                "SOURCE_INTENT_FIDELITY_DATASET_REVISION_INVALID"
            );
        }
        try {
            return Long.parseLong(normalized);
        } catch (NumberFormatException invalid) {
            throw failure(
                PRECONDITION_REQUIRED,
                "SOURCE_INTENT_FIDELITY_DATASET_REVISION_INVALID"
            );
        }
    }

    private static String nullToEmpty(String value) {
        return value == null ? "" : value;
    }

    private static PushQualityFailure failure(
        PushQualityFailure.FailureKind kind,
        String code
    ) {
        return new PushQualityFailure(kind, code);
    }

    private record Prepared(
        PushGoldenSourceIntentFidelity.Scope scope,
        UUID sourceItemId,
        UUID intentEventId,
        PushGoldenSourceIntentFidelity.Verdict verdict,
        String observedContentSha256,
        String evidenceHash,
        long datasetRevision,
        long waveRevision
    ) {
    }
}
