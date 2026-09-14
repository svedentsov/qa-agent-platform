package com.svedentsov.qa.pushquality.evaluatorquality.api;

import com.svedentsov.qa.pushquality.evaluatorquality.application
    .PushGoldenAiAuthorityService;
import com.svedentsov.qa.pushquality.domain.StrictJsonInput;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping(
    "/api/v1/projects/{projectId}/push-quality/golden-datasets"
)
public final class PushGoldenAiAuthorityController {

    private final PushGoldenAiAuthorityService authorities;
    private final PushEvaluatorQualityCapabilitiesService capabilities;

    public PushGoldenAiAuthorityController(
        PushGoldenAiAuthorityService authorities,
        PushEvaluatorQualityCapabilitiesService capabilities
    ) {
        this.authorities = authorities;
        this.capabilities = capabilities;
    }

    @PostMapping("/{goldenDatasetId}/authority/ai:configure-and-freeze")
    public Mono<ResponseEntity<AiAuthorityConfigurationV1>> configure(
        @PathVariable UUID projectId,
        @PathVariable UUID goldenDatasetId,
        @RequestHeader("If-Match") String ifMatch,
        @RequestHeader("Idempotency-Key") String idempotencyKey,
        @RequestHeader(value = "X-Correlation-Id", required = false)
        UUID correlationId,
        @RequestBody ConfigureAiAuthorityRequestV1 request
    ) {
        long revision = PushGoldenDatasetController.revision(ifMatch);
        List<PushGoldenAiAuthorityService.PrincipalProfile> principals =
            (request == null ? List.<AiPrincipalProfileV1>of()
                : request.principals()).stream()
                .map(value -> new PushGoldenAiAuthorityService
                    .PrincipalProfile(
                        value.role(), value.provider(), value.model(),
                        value.agentProfileHash(), value.instructionText()
                    ))
                .toList();
        return capabilities.requireCommandsEnabled(projectId)
            .then(Mono.defer(() -> authorities.configureAndFreeze(
                projectId, goldenDatasetId, revision,
                request != null && request.machineReviewConfirmed(),
                request == null ? null : request.rationale(),
                principals, idempotencyKey, correlationId
            )))
            .map(value -> ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .eTag(Long.toString(value.registry().aggregateRevision()))
                .body(AiAuthorityConfigurationV1.from(value)));
    }

    public record AiPrincipalProfileV1(
        String role,
        String provider,
        String model,
        String agentProfileHash,
        String instructionText
    ) implements StrictJsonInput {
    }

    public record ConfigureAiAuthorityRequestV1(
        boolean machineReviewConfirmed,
        String rationale,
        List<AiPrincipalProfileV1> principals
    ) implements StrictJsonInput {
        public ConfigureAiAuthorityRequestV1 {
            principals = List.copyOf(
                principals == null ? List.of() : principals
            );
        }
    }

    public record AiPrincipalV1(
        UUID principalUserId,
        UUID principalGrantId,
        String workflowRole,
        String provider,
        String model,
        String agentProfileHash,
        String instructionHash
    ) {
    }

    public record AiAuthorityConfigurationV1(
        UUID projectId,
        UUID goldenDatasetId,
        String evaluatorCode,
        String authorityModel,
        String authorityManifestHash,
        List<AiPrincipalV1> principals,
        String status,
        int participantCount,
        Instant sourceCutoffAt,
        long aggregateRevision,
        Instant configuredAt,
        boolean idempotentReplay
    ) {
        static AiAuthorityConfigurationV1 from(
            PushGoldenAiAuthorityService.Configuration value
        ) {
            var authority = value.authority();
            var registry = value.registry();
            return new AiAuthorityConfigurationV1(
                authority.projectId(), authority.goldenDatasetId(),
                authority.evaluatorCode(), authority.authorityModel(),
                registry.authorityManifestHash(),
                authority.principals().stream()
                    .map(principal -> new AiPrincipalV1(
                        principal.principalUserId(),
                        principal.principalGrantId(),
                        principal.workflowRole(), principal.provider(),
                        principal.model(), principal.agentProfileHash(),
                        principal.instructionHash()
                    )).toList(),
                registry.status(), registry.participantCount(),
                registry.sourceCutoffAt(), registry.aggregateRevision(),
                authority.configuredAt(),
                authority.idempotentReplay()
                    && registry.idempotentReplay()
            );
        }
    }
}
