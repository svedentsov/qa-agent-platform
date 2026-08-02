package com.svedentsov.qa.pushquality.api;

import com.svedentsov.qa.pushquality.application.PushPersonalizationService;
import com.svedentsov.qa.pushquality.domain.PushPersonalizationContracts
        .ActionMetadata;
import com.svedentsov.qa.pushquality.domain.PushPersonalizationContracts
        .BanditPolicy;
import com.svedentsov.qa.pushquality.domain.PushPersonalizationContracts
        .BanditPolicyPayload;
import com.svedentsov.qa.pushquality.domain.PushPersonalizationContracts
        .BanditReadiness;
import com.svedentsov.qa.pushquality.domain.PushPersonalizationContracts
        .Experiment;
import com.svedentsov.qa.pushquality.domain.PushPersonalizationContracts
        .ExperimentPayload;
import com.svedentsov.qa.pushquality.domain.PushPersonalizationContracts
        .ExperimentSummary;
import com.svedentsov.qa.pushquality.domain.PushPersonalizationContracts
        .IncrementalLiftReport;
import com.svedentsov.qa.pushquality.domain.PushPersonalizationContracts
        .OfflinePolicyEvaluationReport;
import com.svedentsov.qa.pushquality.domain.PushPersonalizationContracts
        .OfflinePolicyEvaluationRequest;
import com.svedentsov.qa.pushquality.domain.PushPersonalizationContracts
        .OutcomeEvent;
import com.svedentsov.qa.pushquality.domain.PushPersonalizationContracts
        .OutcomeType;
import com.svedentsov.qa.pushquality.domain.PushPersonalizationContracts
        .PersonalizationAction;
import com.svedentsov.qa.pushquality.domain.PushPersonalizationContracts
        .PersonalizationActionSummary;
import com.svedentsov.qa.pushquality.domain.PushPersonalizationContracts
        .PersonalizationDecision;
import com.svedentsov.qa.pushquality.domain.PushPersonalizationContracts
        .SendEvent;
import com.svedentsov.qa.pushquality.domain.PushPersonalizationContracts
        .SendEventType;
import com.svedentsov.qa.pushquality.domain.PushPersonalizationContracts
        .ShuffleTestReport;
import com.svedentsov.qa.pushquality.domain.PushPersonalizationContracts
        .UserContextPayload;
import com.svedentsov.qa.pushquality.domain.PushPersonalizationContracts
        .UserContextSnapshot;
import com.svedentsov.qa.pushquality.domain.PushPersonalizationContracts
        .UserContextSummary;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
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

import java.math.BigDecimal;
import java.net.URI;
import java.time.Instant;
import java.util.UUID;

/**
 * Project-scoped API for privacy-safe online experimentation and analysis.
 */
@RestController
@RequestMapping(
        "/api/v1/projects/{projectId}/push-quality/personalization"
)
public final class PushPersonalizationController {

    private final PushPersonalizationService service;

    public PushPersonalizationController(
            PushPersonalizationService service
    ) {
        this.service = service;
    }

    @PostMapping("/contexts")
    public Mono<ResponseEntity<UserContextSnapshot>> publishContext(
            @PathVariable UUID projectId,
            @Valid @RequestBody PublishContextRequest request
    ) {
        return service.publishContext(
                        projectId,
                        request.subjectKeyHash(),
                        request.payload(),
                        request.expiresAt()
                )
                .map(context -> ResponseEntity
                        .created(location(
                                projectId,
                                "contexts",
                                context.id()
                        ))
                        .cacheControl(CacheControl.noStore())
                        .body(context));
    }

    @GetMapping("/contexts")
    public Flux<UserContextSummary> listContexts(
            @PathVariable UUID projectId,
            @RequestParam(defaultValue = "100") int limit
    ) {
        return service.listContexts(projectId, limit);
    }

    @GetMapping("/contexts/{contextId}")
    public Mono<ResponseEntity<UserContextSnapshot>> getContext(
            @PathVariable UUID projectId,
            @PathVariable UUID contextId
    ) {
        return service.getContext(projectId, contextId)
                .map(value -> immutable(value, value.payloadHash()));
    }

    @PostMapping("/actions")
    public Mono<ResponseEntity<PersonalizationAction>> registerAction(
            @PathVariable UUID projectId,
            @Valid @RequestBody RegisterActionRequest request
    ) {
        return service.registerAction(
                        projectId,
                        request.actionRef(),
                        request.rowEvaluationId(),
                        request.metadata()
                )
                .map(action -> ResponseEntity
                        .created(location(
                                projectId,
                                "actions",
                                action.id()
                        ))
                        .cacheControl(CacheControl.noStore())
                        .body(action));
    }

    @GetMapping("/actions")
    public Flux<PersonalizationActionSummary> listActions(
            @PathVariable UUID projectId,
            @RequestParam(defaultValue = "100") int limit
    ) {
        return service.listActions(projectId, limit);
    }

    @GetMapping("/actions/{actionId}")
    public Mono<ResponseEntity<PersonalizationAction>> getAction(
            @PathVariable UUID projectId,
            @PathVariable UUID actionId
    ) {
        return service.getAction(projectId, actionId)
                .map(value -> immutable(value, value.metadataHash()));
    }

    @PostMapping("/experiments")
    public Mono<ResponseEntity<Experiment>> publishExperiment(
            @PathVariable UUID projectId,
            @Valid @RequestBody PublishExperimentRequest request
    ) {
        return service.publishExperiment(projectId, request.payload())
                .map(experiment -> ResponseEntity
                        .created(location(
                                projectId,
                                "experiments",
                                experiment.id()
                        ))
                        .cacheControl(CacheControl.noStore())
                        .body(experiment));
    }

    @GetMapping("/experiments")
    public Flux<ExperimentSummary> listExperiments(
            @PathVariable UUID projectId,
            @RequestParam(defaultValue = "100") int limit
    ) {
        return service.listExperiments(projectId, limit);
    }

    @GetMapping("/experiments/{experimentId}")
    public Mono<ResponseEntity<Experiment>> getExperiment(
            @PathVariable UUID projectId,
            @PathVariable UUID experimentId
    ) {
        return service.getExperiment(projectId, experimentId)
                .map(value -> immutable(value, value.payloadHash()));
    }

    @PostMapping("/decisions")
    public Mono<ResponseEntity<PersonalizationDecision>> decide(
            @PathVariable UUID projectId,
            @RequestHeader("Idempotency-Key") String idempotencyKey,
            @Valid @RequestBody DecisionRequest request
    ) {
        return service.decide(
                        projectId,
                        request.contextSnapshotId(),
                        request.experimentId(),
                        idempotencyKey
                )
                .map(decision -> ResponseEntity
                        .created(location(
                                projectId,
                                "decisions",
                                decision.id()
                        ))
                        .cacheControl(CacheControl.noStore())
                        .body(decision));
    }

    @GetMapping("/decisions/{decisionId}")
    public Mono<ResponseEntity<PersonalizationDecision>> getDecision(
            @PathVariable UUID projectId,
            @PathVariable UUID decisionId
    ) {
        return service.getDecision(projectId, decisionId)
                .map(value -> ResponseEntity.ok()
                        .cacheControl(CacheControl.noStore())
                        .body(value));
    }

    @PostMapping("/decisions/{decisionId}/send-events")
    public Mono<ResponseEntity<SendEvent>> recordSendEvent(
            @PathVariable UUID projectId,
            @PathVariable UUID decisionId,
            @RequestHeader("Idempotency-Key") String idempotencyKey,
            @Valid @RequestBody RecordSendEventRequest request
    ) {
        return service.recordSendEvent(
                        projectId,
                        decisionId,
                        request.eventType(),
                        request.providerReferenceHash(),
                        idempotencyKey,
                        request.occurredAt()
                )
                .map(value -> ResponseEntity
                        .status(HttpStatus.CREATED)
                        .cacheControl(CacheControl.noStore())
                        .body(value));
    }

    @PostMapping("/decisions/{decisionId}/outcomes")
    public Mono<ResponseEntity<OutcomeEvent>> recordOutcome(
            @PathVariable UUID projectId,
            @PathVariable UUID decisionId,
            @RequestHeader("Idempotency-Key") String idempotencyKey,
            @Valid @RequestBody RecordOutcomeRequest request
    ) {
        return service.recordOutcome(
                        projectId,
                        decisionId,
                        request.sendEventId(),
                        request.outcomeType(),
                        request.value(),
                        idempotencyKey,
                        request.occurredAt()
                )
                .map(value -> ResponseEntity
                        .status(HttpStatus.CREATED)
                        .cacheControl(CacheControl.noStore())
                        .body(value));
    }

    @GetMapping("/experiments/{experimentId}/shuffle-test")
    public Mono<ResponseEntity<ShuffleTestReport>> shuffleTest(
            @PathVariable UUID projectId,
            @PathVariable UUID experimentId,
            @RequestParam(defaultValue = "1000") int permutations
    ) {
        return service.shuffleTest(
                        projectId,
                        experimentId,
                        permutations
                )
                .map(PushPersonalizationController::noStore);
    }

    @GetMapping("/experiments/{experimentId}/lift")
    public Mono<ResponseEntity<IncrementalLiftReport>> lift(
            @PathVariable UUID projectId,
            @PathVariable UUID experimentId,
            @RequestParam OutcomeType outcomeType
    ) {
        return service.lift(projectId, experimentId, outcomeType)
                .map(PushPersonalizationController::noStore);
    }

    @PostMapping("/offline-policy-evaluations")
    public Mono<ResponseEntity<OfflinePolicyEvaluationReport>>
    evaluatePolicy(
            @PathVariable UUID projectId,
            @Valid @RequestBody OfflinePolicyEvaluationRequest request
    ) {
        return service.evaluatePolicy(projectId, request)
                .map(PushPersonalizationController::noStore);
    }

    @GetMapping("/experiments/{experimentId}/bandit-readiness")
    public Mono<ResponseEntity<BanditReadiness>> banditReadiness(
            @PathVariable UUID projectId,
            @PathVariable UUID experimentId
    ) {
        return service.banditReadiness(projectId, experimentId)
                .map(PushPersonalizationController::noStore);
    }

    @PostMapping("/experiments/{experimentId}/bandit-policies")
    public Mono<ResponseEntity<BanditPolicy>> publishBanditPolicy(
            @PathVariable UUID projectId,
            @PathVariable UUID experimentId,
            @Valid @RequestBody PublishBanditPolicyRequest request
    ) {
        return service.publishBanditPolicy(
                        projectId,
                        experimentId,
                        request.payload()
                )
                .map(value -> ResponseEntity
                        .status(HttpStatus.CREATED)
                        .cacheControl(CacheControl.noStore())
                        .body(value));
    }

    public record PublishContextRequest(
            @NotBlank
            @Pattern(regexp = "^[0-9a-f]{64}$")
            String subjectKeyHash,
            @Valid @NotNull UserContextPayload payload,
            @NotNull Instant expiresAt
    ) {
    }

    public record RegisterActionRequest(
            @NotBlank String actionRef,
            @NotNull UUID rowEvaluationId,
            @Valid @NotNull ActionMetadata metadata
    ) {
    }

    public record PublishExperimentRequest(
            @Valid @NotNull ExperimentPayload payload
    ) {
    }

    public record DecisionRequest(
            @NotNull UUID contextSnapshotId,
            @NotNull UUID experimentId
    ) {
    }

    public record RecordSendEventRequest(
            @NotNull SendEventType eventType,
            @Pattern(
                    regexp = "^[0-9a-f]{64}$",
                    message = "must be a lowercase SHA-256"
            )
            String providerReferenceHash,
            @NotNull Instant occurredAt
    ) {
    }

    public record RecordOutcomeRequest(
            UUID sendEventId,
            @NotNull OutcomeType outcomeType,
            BigDecimal value,
            @NotNull Instant occurredAt
    ) {
    }

    public record PublishBanditPolicyRequest(
            @Valid @NotNull BanditPolicyPayload payload
    ) {
    }

    private static URI location(
            UUID projectId,
            String collection,
            UUID id
    ) {
        return URI.create(
                "/api/v1/projects/" + projectId
                        + "/push-quality/personalization/"
                        + collection + '/' + id
        );
    }

    private static <T> ResponseEntity<T> immutable(
            T body,
            String etag
    ) {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .eTag(etag)
                .body(body);
    }

    private static <T> ResponseEntity<T> noStore(T body) {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(body);
    }
}
