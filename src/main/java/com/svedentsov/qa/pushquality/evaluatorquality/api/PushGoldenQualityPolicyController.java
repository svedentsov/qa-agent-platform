package com.svedentsov.qa.pushquality.evaluatorquality.api;

import com.svedentsov.qa.pushquality.evaluatorquality.application.PushGoldenQualityPolicyService;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushGoldenQualityPolicyService.PolicyPlan;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushGoldenQualityPolicyService.PolicyPublication;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Mono;

import java.util.UUID;

@RestController
@RequestMapping(
    "/api/v1/projects/{projectId}/push-quality/golden-programs/quality-policies"
)
public final class PushGoldenQualityPolicyController {

    private final PushGoldenQualityPolicyService policies;
    private final PushEvaluatorQualityCapabilitiesService capabilities;

    public PushGoldenQualityPolicyController(
        PushGoldenQualityPolicyService policies,
        PushEvaluatorQualityCapabilitiesService capabilities
    ) {
        this.policies = policies;
        this.capabilities = capabilities;
    }

    @GetMapping("/plan")
    public Mono<ResponseEntity<PolicyPlan>> plan(
        @PathVariable UUID projectId,
        @RequestParam UUID profilePublicationId
    ) {
        return policies.plan(projectId, profilePublicationId)
            .map(value -> ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .eTag(value.policySetHash())
                .body(value));
    }

    @PostMapping("/publish")
    public Mono<ResponseEntity<PolicyPublication>> publish(
        @PathVariable UUID projectId,
        @RequestHeader(HttpHeaders.IF_MATCH) String ifMatch,
        @RequestHeader("Idempotency-Key") String idempotencyKey,
        @RequestHeader(value = "X-Correlation-Id", required = false)
        UUID correlationId,
        @RequestBody PublishGoldenQualityPoliciesRequest request
    ) {
        return capabilities.requireCommandsEnabled(projectId)
            .then(Mono.defer(() -> policies.publish(
                projectId, request.profilePublicationId(), ifMatch,
                request.confirmation(), idempotencyKey, correlationId
            )))
            .map(value -> ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .eTag(value.policySetHash())
                .body(value));
    }

    public record PublishGoldenQualityPoliciesRequest(
        UUID profilePublicationId,
        String confirmation
    ) {
    }
}
