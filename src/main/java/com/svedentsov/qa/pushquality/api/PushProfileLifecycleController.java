package com.svedentsov.qa.pushquality.api;

import com.svedentsov.qa.pushquality.application.PushProfilePublicationLifecycleService;
import com.svedentsov.qa.pushquality.domain.PushProfilePublicationContracts.ProfileFamilySummary;
import com.svedentsov.qa.pushquality.domain.PushProfilePublicationContracts.ProfileVersionDetail;
import com.svedentsov.qa.pushquality.domain.PushProfilePublicationContracts.ProfileVersion;
import com.svedentsov.qa.pushquality.domain.StrictJsonInput;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.Objects;
import java.util.List;
import java.util.UUID;

import static com.svedentsov.qa.pushquality.application.PushProfilePageWindow.FAMILY_DEFAULT_LIMIT;
import static com.svedentsov.qa.pushquality.application.PushProfilePageWindow.VERSION_DEFAULT_LIMIT;

/**
 * Configurable profile publication, history and activation API.
 */
@RestController
@RequestMapping("/api/v1/projects/{projectId}")
@Tag(name = "Push Quality Profile Builder")
public final class PushProfileLifecycleController {

    private final PushProfilePublicationLifecycleService service;

    public PushProfileLifecycleController(
        PushProfilePublicationLifecycleService service
    ) {
        this.service = Objects.requireNonNull(service, "service");
    }

    @Operation(operationId = "listPushProfileV1Families")
    @GetMapping(
        value = "/push-evaluation-profile-families",
        produces = MediaType.APPLICATION_JSON_VALUE
    )
    public Flux<ProfileFamilySummary> families(
        @PathVariable UUID projectId,
        @RequestParam(defaultValue = FAMILY_DEFAULT_LIMIT) int limit,
        @RequestParam(defaultValue = "0") int offset
    ) {
        return service.families(projectId, limit, offset);
    }

    @Operation(operationId = "deletePushProfileV1Family")
    @DeleteMapping(
        value = "/push-evaluation-profile-families/{familyId}"
    )
    public Mono<ResponseEntity<Void>> deleteFamily(
        @PathVariable UUID projectId,
        @PathVariable UUID familyId,
        @RequestHeader(
            value = "Idempotency-Key",
            required = false
        ) String idempotencyKey
    ) {
        return service.removeFamily(projectId, familyId, idempotencyKey)
            .thenReturn(ResponseEntity.noContent()
                .cacheControl(CacheControl.noStore())
                .build());
    }

    @Operation(operationId = "listPushProfileV1Versions")
    @GetMapping(
        value = "/push-evaluation-profile-families/{familyId}/versions",
        produces = MediaType.APPLICATION_JSON_VALUE
    )
    public Flux<ProfileVersion> versions(
        @PathVariable UUID projectId,
        @PathVariable UUID familyId,
        @RequestParam(defaultValue = VERSION_DEFAULT_LIMIT) int limit,
        @RequestParam(defaultValue = "0") int offset
    ) {
        return service.versions(
            projectId,
            familyId,
            limit,
            offset
        );
    }

    @Operation(operationId = "getPushProfileV1Version")
    @GetMapping(
        value = "/push-evaluation-profile-families/{familyId}"
            + "/versions/{version}",
        produces = MediaType.APPLICATION_JSON_VALUE
    )
    public Mono<ResponseEntity<ProfileVersionDetail>> version(
        @PathVariable UUID projectId,
        @PathVariable UUID familyId,
        @PathVariable int version
    ) {
        return service.version(projectId, familyId, version)
            .map(detail -> ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(detail));
    }

    @Operation(operationId = "publishPushProfileV1Draft")
    @PostMapping(
        value = "/push-evaluation-profile-drafts/{draftId}/publish",
        produces = MediaType.APPLICATION_JSON_VALUE
    )
    public Mono<ResponseEntity<ProfileVersion>> publish(
        @PathVariable UUID projectId,
        @PathVariable UUID draftId,
        @RequestHeader(
            value = HttpHeaders.IF_MATCH,
            required = false
        ) String ifMatch,
        @RequestHeader(
            value = "Idempotency-Key",
            required = false
        ) String idempotencyKey
    ) {
        return service.publish(
                projectId,
                draftId,
                ifMatch,
                idempotencyKey
            )
            .map(PushProfileLifecycleController::noStore);
    }

    @Operation(
        operationId =
            "publishExactSuccessorAndMakeDefaultPushProfileV1Draft"
    )
    @PostMapping(
        value = "/push-evaluation-profile-drafts/{draftId}"
            + "/publish-exact-successor-and-make-default",
        consumes = MediaType.APPLICATION_JSON_VALUE,
        produces = MediaType.APPLICATION_JSON_VALUE
    )
    public Mono<ResponseEntity<ProfileVersion>>
    publishExactSuccessorAndMakeDefault(
        @PathVariable UUID projectId,
        @PathVariable UUID draftId,
        @RequestHeader(
            value = HttpHeaders.IF_MATCH,
            required = false
        ) String ifMatch,
        @RequestHeader(
            value = "Idempotency-Key",
            required = false
        ) String idempotencyKey,
        @Valid @RequestBody PublishExactSuccessorAndMakeDefaultRequest request
    ) {
        return service.publishExactSuccessorAndMakeDefault(
                projectId,
                draftId,
                ifMatch,
                idempotencyKey,
                request.expectedSourceProfileId(),
                request.expectedSourceVersion(),
                request.expectedSourceSnapshotDigest(),
                request.expectedSourceDefault(),
                request.expectedTargetVersion(),
                request.expectedActiveEvaluatorCount(),
                request.expectedActiveEvaluatorCatalogDigest(),
                request.expectedActiveEvaluatorHeads().stream()
                    .map(head -> new PushProfilePublicationLifecycleService
                        .ExpectedEvaluatorHeadInput(
                            head.evaluatorCode(),
                            head.evaluatorVersionId(),
                            head.policyVersion()
                        ))
                    .toList()
            )
            .map(PushProfileLifecycleController::noStore);
    }

    @Operation(operationId = "makeDefaultPushProfileV1Version")
    @PostMapping(
        value = "/push-evaluation-profile-families/{familyId}"
            + "/versions/{version}/make-default",
        produces = MediaType.APPLICATION_JSON_VALUE
    )
    public Mono<ResponseEntity<ProfileVersion>> makeDefault(
        @PathVariable UUID projectId,
        @PathVariable UUID familyId,
        @PathVariable int version,
        @RequestHeader(
            value = "Idempotency-Key",
            required = false
        ) String idempotencyKey
    ) {
        return service.makeDefault(
                projectId,
                familyId,
                version,
                idempotencyKey
            )
            .map(PushProfileLifecycleController::noStore);
    }

    @Operation(operationId = "retirePushProfileV1Version")
    @PostMapping(
        value = "/push-evaluation-profile-families/{familyId}"
            + "/versions/{version}/retire",
        consumes = MediaType.APPLICATION_JSON_VALUE,
        produces = MediaType.APPLICATION_JSON_VALUE
    )
    public Mono<ResponseEntity<ProfileVersion>> retire(
        @PathVariable UUID projectId,
        @PathVariable UUID familyId,
        @PathVariable int version,
        @RequestHeader(
            value = "Idempotency-Key",
            required = false
        ) String idempotencyKey,
        @Valid @RequestBody RetireProfileRequest request
    ) {
        return service.retire(
                projectId,
                familyId,
                version,
                request.reasonCode(),
                idempotencyKey
            )
            .map(PushProfileLifecycleController::noStore);
    }

    private static ResponseEntity<ProfileVersion> noStore(
        ProfileVersion version
    ) {
        return ResponseEntity.ok()
            .cacheControl(CacheControl.noStore())
            .body(version);
    }

    public record RetireProfileRequest(
        @NotBlank String reasonCode
    ) implements StrictJsonInput {
    }

    public record PublishExactSuccessorAndMakeDefaultRequest(
        @NotNull UUID expectedSourceProfileId,
        @Min(1) int expectedSourceVersion,
        @NotBlank String expectedSourceSnapshotDigest,
        boolean expectedSourceDefault,
        @Min(1) int expectedTargetVersion,
        @Min(1) int expectedActiveEvaluatorCount,
        @NotBlank String expectedActiveEvaluatorCatalogDigest,
        @NotNull @Size(min = 1, max = 500)
        List<@Valid PushExactSuccessorEvaluatorHeadExpectation>
            expectedActiveEvaluatorHeads
    ) implements StrictJsonInput {
    }

    public record PushExactSuccessorEvaluatorHeadExpectation(
        @NotBlank String evaluatorCode,
        @NotNull UUID evaluatorVersionId,
        @NotBlank String policyVersion
    ) implements StrictJsonInput {
    }
}
