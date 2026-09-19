package com.svedentsov.qa.pushquality.evaluatorquality.api;

import com.svedentsov.qa.iam.security.PermissionDecisionService;
import com.svedentsov.qa.pushquality.application.PushProjectScopeAuthorizer;
import com.svedentsov.qa.pushquality.application.PushQualityFailure;
import com.svedentsov.qa.pushquality.application.port.identity.PushActor;
import com.svedentsov.qa.pushquality.domain.StrictJsonInput;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushGoldenNativeControlPort;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushGoldenNativeControlService;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import reactor.core.publisher.Mono;

import java.net.URI;
import java.util.UUID;

import static com.svedentsov.qa.iam.domain.IamPermissionCatalog.PUSH_QUALITY_GOLDEN_CURATE;
import static com.svedentsov.qa.pushquality.application.PushQualityFailure.FailureKind.BAD_REQUEST;
import static com.svedentsov.qa.pushquality.application.PushQualityFailure.FailureKind.UNAUTHORIZED;

/**
 * Explicit operator command for a new published evaluator/profile version.
 * It is intentionally separate from the worker's proven technical recovery.
 */
@RestController
@RequestMapping("/api/v1/projects/{projectId}/push-quality/golden-pipeline-runs")
public final class PushGoldenIndependentControlSuccessorController {
    public record StartIndependentControlSuccessorRequestV1(
        UUID parentControlId,
        UUID evaluatorVersionId,
        UUID profilePublicationId,
        String publishedFingerprint
    ) implements StrictJsonInput {
    }

    public record IndependentControlSuccessorV1(
        UUID id,
        UUID projectId,
        UUID programId,
        UUID goldenDatasetId,
        String evaluatorCode,
        UUID parentRunId,
        UUID parentControlId,
        UUID runId,
        UUID controlId,
        UUID controlDatasetId,
        UUID evaluatorVersionId,
        UUID profilePublicationId,
        String publishedFingerprint,
        String state,
        boolean idempotentReplay
    ) {
        static IndependentControlSuccessorV1 from(PushGoldenNativeControlPort.IndependentSuccessor value) {
            return new IndependentControlSuccessorV1(value.id(), value.projectId(), value.programId(), value.goldenDatasetId(),
                value.evaluatorCode(), value.parentRunId(), value.parentControlId(), value.successorRunId(), value.controlId(),
                value.controlDatasetId(), value.evaluatorVersionId(), value.profilePublicationId(), value.publishedFingerprint(),
                value.state(), value.idempotentReplay());
        }
    }

    private final PushProjectScopeAuthorizer projects;
    private final PermissionDecisionService permissions;
    private final PushGoldenNativeControlService controls;

    public PushGoldenIndependentControlSuccessorController(PushProjectScopeAuthorizer projects,
                                                           PermissionDecisionService permissions, PushGoldenNativeControlService controls) {
        this.projects = java.util.Objects.requireNonNull(projects, "projects");
        this.permissions = java.util.Objects.requireNonNull(permissions, "permissions");
        this.controls = java.util.Objects.requireNonNull(controls, "controls");
    }

    @PostMapping("/{parentRunId}/independent-control-successors")
    public Mono<ResponseEntity<IndependentControlSuccessorV1>> create(
        @PathVariable UUID projectId,
        @PathVariable UUID parentRunId,
        @RequestHeader("Idempotency-Key") String idempotencyKey,
        @RequestBody StartIndependentControlSuccessorRequestV1 request
    ) {
        if (request == null)
            return Mono.error(new PushQualityFailure(BAD_REQUEST, "GOLDEN_NATIVE_CONTROL_SUCCESSOR_REQUEST_REQUIRED"));
        return projects.requireProjectAccess(projectId)
            .flatMap(identity -> permissions.require(PUSH_QUALITY_GOLDEN_CURATE).thenReturn(identity))
            .flatMap(identity -> Mono.defer(() -> controls.createIndependentSuccessor(
                new PushGoldenNativeControlService.IndependentSuccessorRequest(
                    projectId, parentRunId, request.parentControlId(), actor(identity), request.evaluatorVersionId(),
                    request.profilePublicationId(), request.publishedFingerprint(), idempotencyKey))))
            .map(value -> ResponseEntity.status(value.idempotentReplay() ? HttpStatus.OK : HttpStatus.ACCEPTED)
                .location(URI.create("/api/v1/projects/" + projectId + "/push-quality/golden-pipeline-runs/" + value.successorRunId()))
                .cacheControl(CacheControl.noStore()).body(IndependentControlSuccessorV1.from(value)));
    }

    private static UUID actor(PushActor identity) {
        if (identity == null || !identity.trustedForWorkflow() || identity.userId() == null || identity.userId().isBlank())
            throw new PushQualityFailure(UNAUTHORIZED, "GOLDEN_NATIVE_CONTROL_SUCCESSOR_ACTOR_REQUIRED");
        try {
            return UUID.fromString(identity.userId().trim());
        } catch (IllegalArgumentException exception) {
            throw new PushQualityFailure(BAD_REQUEST, "GOLDEN_NATIVE_CONTROL_SUCCESSOR_ACTOR_INVALID");
        }
    }
}
