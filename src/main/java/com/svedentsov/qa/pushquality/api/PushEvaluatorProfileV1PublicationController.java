package com.svedentsov.qa.pushquality.api;

import com.svedentsov.qa.pushquality.application.PushEvaluatorProfileBindingResolver;
import com.svedentsov.qa.pushquality.application.PushEvaluatorProfileDefaultPort.DefaultEvent;
import com.svedentsov.qa.pushquality.application.PushEvaluatorProfileDefaultService;
import com.svedentsov.qa.pushquality.application.PushEvaluatorProfileDefaultService.DefaultSelection;
import com.svedentsov.qa.pushquality.application.PushEvaluatorProfilePublicationPort.StoredPublication;
import com.svedentsov.qa.pushquality.application.PushEvaluatorProfilePublicationService;
import com.svedentsov.qa.pushquality.application.PushQualityFailure;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorProfileContracts;
import com.svedentsov.qa.pushquality.domain.StrictJsonInput;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * API v1 for immutable configurable evaluator-plan publications.
 */
@RestController
@RequestMapping("/api/v1/projects/{projectId}")
@Tag(name = "Push Quality Configurable Evaluators")
@Validated
public class PushEvaluatorProfileV1PublicationController {

    private final PushEvaluatorProfilePublicationService service;
    private final PushEvaluatorProfileDefaultService defaults;

    public PushEvaluatorProfileV1PublicationController(
        PushEvaluatorProfilePublicationService service,
        PushEvaluatorProfileDefaultService defaults
    ) {
        this.service = Objects.requireNonNull(service, "service");
        this.defaults = Objects.requireNonNull(defaults, "defaults");
    }

    @Operation(operationId = "publishPushEvaluatorProfileV1")
    @PostMapping(
        value = "/push-evaluation-profiles/{profileId}/versions/"
            + "{profileVersion}/evaluator-publication",
        consumes = MediaType.APPLICATION_JSON_VALUE,
        produces = MediaType.APPLICATION_JSON_VALUE
    )
    public Mono<ResponseEntity<StoredPublicationResponse>> publish(
        @PathVariable UUID projectId,
        @PathVariable UUID profileId,
        @PathVariable @Min(1) long profileVersion,
        @Valid @RequestBody PublishRequest request
    ) {
        List<PushEvaluatorProfileBindingResolver.RequestedBinding> bindings =
            request.bindings().stream()
                .map(binding -> new PushEvaluatorProfileBindingResolver
                    .RequestedBinding(
                    binding.evaluatorCode(),
                    binding.evaluatorVersionId(),
                    Map.of(),
                    binding.referenceBindings(),
                    binding.referenceEntryBindings()
                ))
                .toList();
        return service.publishBindings(
                projectId,
                profileId,
                profileVersion,
                bindings
            )
            .map(StoredPublicationResponse::from)
            .map(PushEvaluatorProfileV1PublicationController::noStore)
            .switchIfEmpty(Mono.error(new PushQualityFailure(
                PushQualityFailure.FailureKind.UNPROCESSABLE_ENTITY,
                "PROFILE_V1_PUBLICATION_RESPONSE_NOT_CREATED"
            )));
    }

    @Operation(operationId = "getPushEvaluatorProfileV1Publication")
    @GetMapping(
        value = "/push-evaluation-profiles/{profileId}/versions/"
            + "{profileVersion}/evaluator-publication",
        produces = MediaType.APPLICATION_JSON_VALUE
    )
    public Mono<ResponseEntity<StoredPublicationResponse>> find(
        @PathVariable UUID projectId,
        @PathVariable UUID profileId,
        @PathVariable @Min(1) long profileVersion
    ) {
        return service.find(projectId, profileId, profileVersion)
            .map(StoredPublicationResponse::from)
            .map(PushEvaluatorProfileV1PublicationController::noStore)
            .switchIfEmpty(Mono.just(notFound()));
    }

    @Operation(operationId = "getPushEvaluatorProfileV1Default")
    @GetMapping(
        value = "/push-evaluation-profiles/evaluator-default",
        produces = MediaType.APPLICATION_JSON_VALUE
    )
    public Mono<ResponseEntity<DefaultSelectionResponse>> currentDefault(
        @PathVariable UUID projectId
    ) {
        return defaults.current(projectId)
            .map(DefaultSelectionResponse::from)
            .map(PushEvaluatorProfileV1PublicationController::noStore)
            .switchIfEmpty(Mono.just(notFound()));
    }

    @Operation(operationId = "selectPushEvaluatorProfileV1Default")
    @PostMapping(
        value = "/push-evaluation-profiles/evaluator-default",
        consumes = MediaType.APPLICATION_JSON_VALUE,
        produces = MediaType.APPLICATION_JSON_VALUE
    )
    public Mono<ResponseEntity<DefaultSelectionResponse>> selectDefault(
        @PathVariable UUID projectId,
        @Valid @RequestBody DefaultRequest request
    ) {
        return defaults.select(
                projectId,
                request.profileId(),
                request.profileVersion()
            )
            .map(DefaultSelectionResponse::from)
            .map(PushEvaluatorProfileV1PublicationController::noStore);
    }

    private static <T> ResponseEntity<T> noStore(T body) {
        return ResponseEntity.ok()
            .cacheControl(CacheControl.noStore())
            .body(body);
    }

    private static <T> ResponseEntity<T> notFound() {
        return ResponseEntity.notFound()
            .cacheControl(CacheControl.noStore())
            .build();
    }

    public record PublishRequest(
        @NotEmpty List<@Valid EvaluatorBindingRequest> bindings
    ) implements StrictJsonInput {
    }

    /**
     * A profile selects only an exact evaluator version.
     */
    public record EvaluatorBindingRequest(
        @NotBlank String evaluatorCode,
        @NotNull UUID evaluatorVersionId,
        Map<com.svedentsov.qa.pushquality.domain
            .PushProfileCatalogContracts.ReferenceType, UUID>
            referenceBindings,
        Map<com.svedentsov.qa.pushquality.domain
            .PushProfileCatalogContracts.ReferenceType, List<UUID>>
            referenceEntryBindings
    ) implements StrictJsonInput {
        public EvaluatorBindingRequest {
            referenceBindings = referenceBindings == null
                ? Map.of()
                : Map.copyOf(referenceBindings);
            referenceEntryBindings = referenceEntryBindings == null
                ? Map.of()
                : Map.copyOf(referenceEntryBindings);
        }

        public EvaluatorBindingRequest(
            String evaluatorCode,
            UUID evaluatorVersionId
        ) {
            this(evaluatorCode, evaluatorVersionId, Map.of(), Map.of());
        }
    }

    public record DefaultRequest(
        @NotNull UUID profileId,
        @Min(1) long profileVersion
    ) implements StrictJsonInput {
    }

    /**
     * Public V1 projection; storage implementation details never leak.
     */
    public record PublicationResponse(
        String publicationVersion,
        UUID projectId,
        UUID profileId,
        long profileVersion,
        List<PushEvaluatorProfileContracts.EvaluatorBinding> bindings,
        String executionPlanDigest,
        Instant publishedAt
    ) {
        static PublicationResponse from(
            PushEvaluatorProfileContracts.Publication value
        ) {
            return new PublicationResponse(
                PushEvaluatorProfileContracts.PUBLICATION_VERSION,
                value.projectId(),
                value.profileId(),
                value.profileVersion(),
                value.bindings(),
                value.executionPlanDigest(),
                value.publishedAt()
            );
        }
    }

    public record StoredPublicationResponse(
        UUID id,
        PublicationResponse publication,
        String publishedBy,
        Instant persistedAt
    ) {
        static StoredPublicationResponse from(StoredPublication value) {
            return new StoredPublicationResponse(
                value.id(),
                PublicationResponse.from(value.publication()),
                value.publishedBy(),
                value.persistedAt()
            );
        }
    }

    public record DefaultEventResponse(
        UUID id,
        UUID projectId,
        UUID publicationId,
        String selectedBy,
        Instant selectedAt
    ) {
        static DefaultEventResponse from(DefaultEvent value) {
            return new DefaultEventResponse(
                value.id(),
                value.projectId(),
                value.publicationId(),
                value.selectedBy(),
                value.selectedAt()
            );
        }
    }

    public record DefaultSelectionResponse(
        DefaultEventResponse event,
        StoredPublicationResponse publication
    ) {
        static DefaultSelectionResponse from(DefaultSelection value) {
            return new DefaultSelectionResponse(
                DefaultEventResponse.from(value.event()),
                StoredPublicationResponse.from(value.publication())
            );
        }
    }
}
