package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.application.port.evaluation.PushEvaluationMetadataPort;
import com.svedentsov.qa.pushquality.application.port.evaluation.PushEvaluationMetadataPort.DraftState;
import com.svedentsov.qa.pushquality.application.port.evaluation.PushEvaluationMetadataPort.UpdateMetadata;
import com.svedentsov.qa.pushquality.application.port.identity.PushActor;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.RunStatus;
import com.svedentsov.qa.pushquality.domain.PushEvaluationQueryContracts.SourceState;
import com.svedentsov.qa.pushquality.domain.PushEvaluationQueryContracts.StatusProjection;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.util.Objects;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static com.svedentsov.qa.pushquality.application.PushQualityFailure.FailureKind.CONFLICT;
import static com.svedentsov.qa.pushquality.application.PushQualityFailure.FailureKind.GONE;
import static com.svedentsov.qa.pushquality.application.PushQualityFailure.FailureKind.NOT_FOUND;
import static com.svedentsov.qa.pushquality.application.PushQualityFailure.FailureKind.PRECONDITION_FAILED;
import static com.svedentsov.qa.pushquality.application.PushQualityFailure.FailureKind.PRECONDITION_REQUIRED;
import static com.svedentsov.qa.pushquality.application.PushQualityFailure.FailureKind.UNPROCESSABLE_ENTITY;

/** Validates and saves the display metadata while an uploaded audit is a draft. */
@Service
public final class PushEvaluationMetadataService {

    private static final String RUN_NOT_FOUND = "PUSH_EVALUATION_RUN_NOT_FOUND";
    private static final Pattern DRAFT_ETAG = Pattern.compile(
        "\\\"push-draft-(0|[1-9][0-9]*)\\\""
    );

    private final PushEvaluationMetadataPort metadata;
    private final PushProjectScopeAuthorizer projectAuthorizer;
    private final PushRunReadPort runReads;

    public PushEvaluationMetadataService(
        PushEvaluationMetadataPort metadata,
        PushProjectScopeAuthorizer projectAuthorizer,
        PushRunReadPort runReads
    ) {
        this.metadata = Objects.requireNonNull(metadata, "metadata");
        this.projectAuthorizer = Objects.requireNonNull(
            projectAuthorizer,
            "projectAuthorizer"
        );
        this.runReads = Objects.requireNonNull(runReads, "runReads");
    }

    public Mono<StatusProjection> update(
        UUID runId,
        String ifMatch,
        String auditName,
        String auditDescription
    ) {
        return Mono.defer(() -> {
            Objects.requireNonNull(runId, "runId");
            long expectedVersion = expectedVersion(ifMatch);
            NormalizedMetadata normalized = normalize(
                auditName,
                auditDescription
            );
            return metadata.findDraft(runId)
                .switchIfEmpty(Mono.error(notFound()))
                .flatMap(state -> projectAuthorizer
                    .requireProjectAccess(state.projectId())
                    .flatMap(actor -> requireOwner(state, actor)
                        .then(Mono.defer(() -> {
                            checkEditable(state, expectedVersion);
                            return metadata.updateMetadata(new UpdateMetadata(
                                runId,
                                state.projectId(),
                                state.ownerId(),
                                expectedVersion,
                                normalized.auditName(),
                                normalized.auditDescription()
                            ));
                        }))
                        .flatMap(updated -> updated
                            ? freshStatus(state.projectId(), runId)
                            : classifyCasLoss(
                                runId,
                                state.projectId(),
                                actor,
                                expectedVersion
                            ))));
        });
    }

    private Mono<StatusProjection> classifyCasLoss(
        UUID runId,
        UUID projectId,
        PushActor actor,
        long expectedVersion
    ) {
        return metadata.findDraft(runId)
            .switchIfEmpty(Mono.error(notFound()))
            .flatMap(current -> {
                if (!current.projectId().equals(projectId)
                    || !Objects.equals(current.ownerId(), actor.userId())) {
                    return Mono.error(notFound());
                }
                checkEditableState(current);
                if (current.version() != expectedVersion) {
                    return Mono.error(new PushQualityFailure(
                        PRECONDITION_FAILED,
                        "PUSH_EVALUATION_DRAFT_VERSION_MISMATCH"
                    ));
                }
                return Mono.error(new PushQualityFailure(
                    CONFLICT,
                    "PUSH_EVALUATION_METADATA_UPDATE_CONFLICT"
                ));
            });
    }

    private Mono<StatusProjection> freshStatus(
        UUID projectId,
        UUID runId
    ) {
        return runReads.findStatus(projectId, runId)
            .switchIfEmpty(Mono.error(notFound()));
    }

    private static Mono<Void> requireOwner(
        DraftState state,
        PushActor actor
    ) {
        if (actor == null || actor.userId() == null
            || !state.ownerId().equals(actor.userId())) {
            return Mono.error(notFound());
        }
        return Mono.empty();
    }

    private static void checkEditable(
        DraftState state,
        long expectedVersion
    ) {
        checkEditableState(state);
        if (state.version() != expectedVersion) {
            throw new PushQualityFailure(
                PRECONDITION_FAILED,
                "PUSH_EVALUATION_DRAFT_VERSION_MISMATCH"
            );
        }
    }

    private static void checkEditableState(DraftState state) {
        if (state.sourceState() != SourceState.AVAILABLE
            || state.retentionDeadline() == null
            || !state.retentionDeadline().isAfter(state.observedAt())) {
            throw new PushQualityFailure(GONE, "PUSH_EVALUATION_DRAFT_EXPIRED");
        }
        if (state.status() != RunStatus.UPLOADED
            || state.startedAt() != null) {
            throw new PushQualityFailure(
                CONFLICT,
                "PUSH_EVALUATION_DRAFT_NOT_EDITABLE"
            );
        }
    }

    private static long expectedVersion(String ifMatch) {
        if (ifMatch == null || ifMatch.isBlank()) {
            throw new PushQualityFailure(
                PRECONDITION_REQUIRED,
                "PUSH_EVALUATION_IF_MATCH_REQUIRED"
            );
        }
        Matcher matcher = DRAFT_ETAG.matcher(ifMatch.trim());
        if (!matcher.matches()) {
            throw new PushQualityFailure(
                PRECONDITION_FAILED,
                "PUSH_EVALUATION_IF_MATCH_INVALID"
            );
        }
        try {
            return Long.parseLong(matcher.group(1));
        } catch (NumberFormatException error) {
            throw new PushQualityFailure(
                PRECONDITION_FAILED,
                "PUSH_EVALUATION_IF_MATCH_INVALID",
                error
            );
        }
    }

    private static NormalizedMetadata normalize(
        String auditName,
        String auditDescription
    ) {
        String name = auditName == null ? "" : auditName.trim();
        if (name.isEmpty() || name.length() > 160 || hasControl(name)) {
            throw new PushQualityFailure(
                UNPROCESSABLE_ENTITY,
                "PUSH_EVALUATION_AUDIT_NAME_INVALID"
            );
        }
        String description = auditDescription == null
            ? null
            : auditDescription.trim();
        if (description != null && description.isEmpty()) {
            description = null;
        }
        if (description != null
            && (description.length() > 1000 || hasControl(description))) {
            throw new PushQualityFailure(
                UNPROCESSABLE_ENTITY,
                "PUSH_EVALUATION_AUDIT_DESCRIPTION_INVALID"
            );
        }
        return new NormalizedMetadata(name, description);
    }

    private static boolean hasControl(String value) {
        return value.codePoints().anyMatch(Character::isISOControl);
    }

    private static PushQualityFailure notFound() {
        return new PushQualityFailure(NOT_FOUND, RUN_NOT_FOUND);
    }

    private record NormalizedMetadata(
        String auditName,
        String auditDescription
    ) {
    }
}
