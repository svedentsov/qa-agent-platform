package com.svedentsov.qa.pushquality.dataset.application;

import com.svedentsov.qa.iam.security.PermissionDecisionService;
import com.svedentsov.qa.pushquality.application.PushProjectScopeAuthorizer;
import com.svedentsov.qa.pushquality.application.PushQualityFailure;
import com.svedentsov.qa.pushquality.application.port.identity.PushActor;
import com.svedentsov.qa.pushquality.dataset.application.PushDatasetTestRunPort.CreateReadyManifestRevisionCommand;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetTestRunContracts.DatasetRevision;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.time.Clock;
import java.util.Objects;
import java.util.UUID;

import static com.svedentsov.qa.iam.domain.IamPermissionCatalog.PUSH_QUALITY_DATASET_EDIT;
import static com.svedentsov.qa.pushquality.application.PushQualityFailure.FailureKind.*;

/** Freezes only the exact current ready manifest and its temporal item versions. */
@Service
public final class PushDatasetReadyRevisionFreezeService {

    private final PushProjectScopeAuthorizer projects;
    private final PermissionDecisionService permissions;
    private final PushDatasetTestRunPort revisions;
    private final Clock clock;

    public PushDatasetReadyRevisionFreezeService(
        PushProjectScopeAuthorizer projects,
        PermissionDecisionService permissions,
        PushDatasetTestRunPort revisions,
        Clock clock
    ) {
        this.projects = Objects.requireNonNull(projects, "projects");
        this.permissions = Objects.requireNonNull(permissions, "permissions");
        this.revisions = Objects.requireNonNull(revisions, "revisions");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    public Mono<DatasetRevision> freeze(
        UUID projectId,
        UUID datasetId,
        UUID revisionId,
        String ifMatch
    ) {
        long expectedRevision = PushDatasetEtag.requireRevision(ifMatch);
        return projects.requireProjectAccess(projectId)
            .flatMap(identity -> permissions.require(PUSH_QUALITY_DATASET_EDIT)
                .thenReturn(identity))
            .flatMap(identity -> revisions.createReadyManifestRevision(
                new CreateReadyManifestRevisionCommand(
                    Objects.requireNonNull(revisionId, "revisionId"),
                    projectId,
                    datasetId,
                    expectedRevision,
                    actor(identity),
                    clock.instant()
                )
            ))
            .onErrorMap(IllegalStateException.class,
                PushDatasetReadyRevisionFreezeService::mapRepositoryFailure);
    }

    private static String actor(PushActor identity) {
        if (identity.userId() != null && !identity.userId().isBlank()) {
            return identity.userId().trim();
        }
        String username = identity.username().orElse(null);
        if (username != null && !username.isBlank()) {
            return username.trim();
        }
        throw new PushQualityFailure(UNAUTHORIZED, "AUTHENTICATED_ACTOR_REQUIRED");
    }

    private static PushQualityFailure mapRepositoryFailure(
        IllegalStateException error
    ) {
        String code = error.getMessage();
        if (code == null || !code.matches("[A-Z][A-Z0-9_]{2,119}")) {
            code = "PUSH_DATASET_READY_REVISION_FREEZE_FAILED";
        }
        var kind = switch (code) {
            case "PUSH_DATASET_NOT_FOUND" -> NOT_FOUND;
            case "PUSH_DATASET_REVISION_CONFLICT" -> PRECONDITION_FAILED;
            case "PUSH_DATASET_NO_READY_ITEMS",
                 "PUSH_DATASET_SCREENING_FREEZE_FORBIDDEN" ->
                UNPROCESSABLE_ENTITY;
            default -> CONFLICT;
        };
        return new PushQualityFailure(kind, code);
    }
}
