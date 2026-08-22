package com.svedentsov.qa.pushquality.evaluatorquality.api;

import com.svedentsov.qa.pushquality.evaluatorquality.application.PushEvaluatorQualityPolicyPort.StoredPolicy;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushEvaluatorQualityPolicyService;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushEvaluatorQualityPolicyService.PolicyDraft;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.net.URI;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/projects/{projectId}/push-evaluators/{evaluatorCode}/quality-policies")
public class PushEvaluatorQualityPolicyController {

    private final PushEvaluatorQualityPolicyService policies;
    private final PushEvaluatorQualityCapabilitiesService capabilities;

    public PushEvaluatorQualityPolicyController(
        PushEvaluatorQualityPolicyService policies,
        PushEvaluatorQualityCapabilitiesService capabilities
    ) {
        this.policies = policies;
        this.capabilities = capabilities;
    }

    @GetMapping
    public Flux<StoredPolicy> list(
        @PathVariable UUID projectId,
        @PathVariable String evaluatorCode
    ) {
        return policies.list(projectId, evaluatorCode);
    }

    @PostMapping
    public Mono<ResponseEntity<StoredPolicy>> createDraft(
        @PathVariable UUID projectId,
        @PathVariable String evaluatorCode,
        @RequestHeader("Idempotency-Key") String idempotencyKey,
        @RequestHeader(value = "X-Correlation-Id", required = false) UUID correlationId,
        @RequestBody PolicyDraft draft
    ) {
        return capabilities.requireCommandsEnabled(projectId).then(
            policies.createDraft(
                projectId, evaluatorCode, draft, idempotencyKey, correlationId
            )
        )
            .map(policy -> ResponseEntity.created(URI.create(
                    "/api/v1/projects/" + projectId
                    + "/push-evaluators/" + evaluatorCode
                    + "/quality-policies/" + policy.version()
                ))
                .cacheControl(CacheControl.noStore())
                .eTag(policy.contentHash())
                .body(policy));
    }

    @PostMapping("/{version}/publish")
    public Mono<ResponseEntity<StoredPolicy>> publish(
        @PathVariable UUID projectId,
        @PathVariable String evaluatorCode,
        @PathVariable long version,
        @RequestHeader(HttpHeaders.IF_MATCH) String ifMatch,
        @RequestHeader("Idempotency-Key") String idempotencyKey,
        @RequestHeader(value = "X-Correlation-Id", required = false) UUID correlationId
    ) {
        return capabilities.requireCommandsEnabled(projectId).then(
            policies.publish(
                projectId, evaluatorCode, version, ifMatch,
                idempotencyKey, correlationId
            )
        )
            .map(policy -> ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .eTag(policy.contentHash())
                .body(policy));
    }
}
