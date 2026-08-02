package com.svedentsov.qa.pushquality.api;

import com.svedentsov.qa.pushquality.application.PushProfileLifecycleService;
import com.svedentsov.qa.pushquality.domain.PushProfileLifecycleContracts
        .ProfileVersionDetailView;
import com.svedentsov.qa.pushquality.domain.PushProfileLifecycleContracts
        .ProfileVersionView;
import com.svedentsov.qa.pushquality.domain.StrictJsonInput;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.UUID;

import static com.svedentsov.qa.pushquality.application.PushProfilePageWindow
        .VERSION_DEFAULT_LIMIT;

/** Immutable publication lifecycle exposed to the visual profile builder. */
@RestController
@RequestMapping("/api/v1/projects/{projectId}")
@Tag(name = "Push Quality Profile Lifecycle")
public final class PushProfileLifecycleController {

    private final PushProfileLifecycleService service;

    public PushProfileLifecycleController(PushProfileLifecycleService service) {
        this.service = service;
    }

    @Operation(operationId = "listPushEvaluationProfileVersions")
    @GetMapping(
            value = "/push-evaluation-profile-families/{familyId}/versions",
            produces = MediaType.APPLICATION_JSON_VALUE
    )
    public Flux<ProfileVersionView> versions(
            @PathVariable UUID projectId,
            @PathVariable UUID familyId,
            @RequestParam(defaultValue = VERSION_DEFAULT_LIMIT) int limit,
            @RequestParam(defaultValue = "0") int offset
    ) {
        return service.versions(projectId, familyId, limit, offset);
    }

    @Operation(operationId = "getPushEvaluationProfileVersion")
    @GetMapping(
            value = "/push-evaluation-profile-families/{familyId}"
                    + "/versions/{version}",
            produces = MediaType.APPLICATION_JSON_VALUE
    )
    public Mono<ResponseEntity<ProfileVersionDetailView>> version(
            @PathVariable UUID projectId,
            @PathVariable UUID familyId,
            @PathVariable int version
    ) {
        return service.version(projectId, familyId, version)
                .map(detail -> ResponseEntity.ok()
                        .cacheControl(CacheControl.noStore())
                        .body(detail));
    }

    @Operation(operationId = "publishPushEvaluationProfileDraft")
    @PostMapping(
            value = "/push-evaluation-profile-drafts/{draftId}/publish",
            produces = MediaType.APPLICATION_JSON_VALUE
    )
    public Mono<ResponseEntity<ProfileVersionView>> publish(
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
                .map(version -> ResponseEntity.ok()
                        .cacheControl(CacheControl.noStore())
                        .body(version));
    }

    @Operation(operationId = "makeDefaultPushEvaluationProfileVersion")
    @PostMapping(
            value = "/push-evaluation-profile-families/{familyId}"
                    + "/versions/{version}/make-default",
            produces = MediaType.APPLICATION_JSON_VALUE
    )
    public Mono<ResponseEntity<ProfileVersionView>> makeDefault(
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
                .map(result -> ResponseEntity.ok()
                        .cacheControl(CacheControl.noStore())
                        .body(result));
    }

    @Operation(operationId = "retirePushEvaluationProfileVersion")
    @PostMapping(
            value = "/push-evaluation-profile-families/{familyId}"
                    + "/versions/{version}/retire",
            consumes = MediaType.APPLICATION_JSON_VALUE,
            produces = MediaType.APPLICATION_JSON_VALUE
    )
    public Mono<ResponseEntity<ProfileVersionView>> retire(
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
                .map(result -> ResponseEntity.ok()
                        .cacheControl(CacheControl.noStore())
                        .body(result));
    }

    public record RetireProfileRequest(
            @NotBlank String reasonCode
    ) implements StrictJsonInput {
    }
}
