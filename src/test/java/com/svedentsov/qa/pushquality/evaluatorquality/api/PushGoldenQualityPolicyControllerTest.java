package com.svedentsov.qa.pushquality.evaluatorquality.api;

import com.svedentsov.qa.pushquality.evaluatorquality.application.PushGoldenQualityPolicyService;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushGoldenQualityPolicyService.PolicyPlan;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushGoldenQualityPolicyService.PolicyPublication;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushGoldenQualityPolicyService.PolicyStandard;
import com.svedentsov.qa.pushquality.evaluatorquality.domain.PushEvaluatorQualityContracts.RiskMode;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class PushGoldenQualityPolicyControllerTest {

    private static final UUID PROJECT = UUID.fromString(
        "76200000-0000-4000-8000-000000000001"
    );
    private static final UUID PROFILE = UUID.fromString(
        "76200000-0000-4000-8000-000000000002"
    );
    private static final UUID CORRELATION = UUID.fromString(
        "76200000-0000-4000-8000-000000000003"
    );
    private static final String HASH = "policy-set-hash-v1";

    @Test
    void returnsReadOnlyPlanWithExactPolicySetFence() {
        PushGoldenQualityPolicyService service =
            mock(PushGoldenQualityPolicyService.class);
        PushEvaluatorQualityCapabilitiesService capabilities =
            mock(PushEvaluatorQualityCapabilitiesService.class);
        when(service.plan(PROJECT, PROFILE)).thenReturn(Mono.just(plan()));
        PushGoldenQualityPolicyController controller =
            new PushGoldenQualityPolicyController(service, capabilities);

        var response = controller.plan(PROJECT, PROFILE).block();

        assertThat(response).isNotNull();
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getHeaders().getCacheControl()).isEqualTo("no-store");
        assertThat(response.getHeaders().getETag()).isEqualTo('"' + HASH + '"');
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().evaluatorCount()).isEqualTo(56);
        assertThat(response.getBody().createCount()).isEqualTo(55);
        verify(service).plan(PROJECT, PROFILE);
        verifyNoInteractions(capabilities);
    }

    @Test
    void publishesExactPlanOnlyBehindCommandGate() {
        PushGoldenQualityPolicyService service =
            mock(PushGoldenQualityPolicyService.class);
        PushEvaluatorQualityCapabilitiesService capabilities =
            mock(PushEvaluatorQualityCapabilitiesService.class);
        String idempotencyKey = "golden-policy-publish-key-0001";
        when(capabilities.requireCommandsEnabled(PROJECT))
            .thenReturn(Mono.empty());
        when(service.publish(
            PROJECT, PROFILE, '"' + HASH + '"',
            PushGoldenQualityPolicyService.CONFIRMATION,
            idempotencyKey, CORRELATION
        )).thenReturn(Mono.just(publication()));
        PushGoldenQualityPolicyController controller =
            new PushGoldenQualityPolicyController(service, capabilities);

        var response = controller.publish(
            PROJECT, '"' + HASH + '"', idempotencyKey, CORRELATION,
            new PushGoldenQualityPolicyController
                .PublishGoldenQualityPoliciesRequest(
                    PROFILE, PushGoldenQualityPolicyService.CONFIRMATION
                )
        ).block();

        assertThat(response).isNotNull();
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getHeaders().getCacheControl()).isEqualTo("no-store");
        assertThat(response.getHeaders().getETag()).isEqualTo('"' + HASH + '"');
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().publishedNowCount()).isEqualTo(55);
        verify(capabilities).requireCommandsEnabled(PROJECT);
        verify(service).publish(
            PROJECT, PROFILE, '"' + HASH + '"',
            PushGoldenQualityPolicyService.CONFIRMATION,
            idempotencyKey, CORRELATION
        );
    }

    @Test
    void disabledCommandGateNeverCallsPolicyService() {
        PushGoldenQualityPolicyService service =
            mock(PushGoldenQualityPolicyService.class);
        PushEvaluatorQualityCapabilitiesService capabilities =
            mock(PushEvaluatorQualityCapabilitiesService.class);
        when(capabilities.requireCommandsEnabled(PROJECT))
            .thenReturn(Mono.error(new IllegalStateException("disabled")));
        PushGoldenQualityPolicyController controller =
            new PushGoldenQualityPolicyController(service, capabilities);

        StepVerifier.create(controller.publish(
            PROJECT, '"' + HASH + '"',
            "golden-policy-publish-key-0002", null,
            new PushGoldenQualityPolicyController
                .PublishGoldenQualityPoliciesRequest(
                    PROFILE, PushGoldenQualityPolicyService.CONFIRMATION
                )
        )).expectErrorMessage("disabled").verify();

        verify(capabilities).requireCommandsEnabled(PROJECT);
        verifyNoInteractions(service);
    }

    private static PolicyPlan plan() {
        return new PolicyPlan(
            "READY", PROJECT, PROFILE, "catalog-digest", HASH,
            56, 1, 55, 0, 1,
            Map.of(RiskMode.BALANCED, 56), standard(), List.of(),
            Instant.parse("2026-09-01T04:00:00Z")
        );
    }

    private static PolicyPublication publication() {
        return new PolicyPublication(
            PROJECT, PROFILE, "catalog-digest", HASH,
            56, 55, 0, 1, 55, List.of(UUID.fromString(
                "76200000-0000-4000-8000-000000000004"
            )), Instant.parse("2026-09-01T04:01:00Z"), false
        );
    }

    private static PolicyStandard standard() {
        return new PolicyStandard(
            PushGoldenQualityPolicyService.STANDARD_VERSION,
            0.75, 0.95, 0.95, 0.05, true,
            60, 60, 0.95, 0.05, 10_000,
            Map.of("latencyP95Ms", 120_000.0)
        );
    }
}
