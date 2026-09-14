package com.svedentsov.qa.pushquality.evaluatorquality.api;

import com.svedentsov.qa.pushquality.evaluatorquality.application
    .PushGoldenAiAuthorityPort;
import com.svedentsov.qa.pushquality.evaluatorquality.application
    .PushGoldenAiAuthorityService;
import com.svedentsov.qa.pushquality.evaluatorquality.application
    .PushGoldenDatasetPort;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class PushGoldenAiAuthorityControllerTest {

    @Test
    void rejectsHashOnlyCompatibilityEvenWhenGlobalUnknownPropertiesAreIgnored() {
        var mapper=new com.fasterxml.jackson.databind.ObjectMapper()
            .disable(com.fasterxml.jackson.databind.DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES);
        var oldProfile=mapper.createObjectNode().put("role","REVIEWER_A").put("provider","LOCAL_AI")
            .put("model","technical-model").put("agentProfileHash","1".repeat(64)).put("instructionHash","2".repeat(64));
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> mapper.convertValue(oldProfile,
            PushGoldenAiAuthorityController.AiPrincipalProfileV1.class)).isInstanceOf(IllegalArgumentException.class);
        oldProfile.remove("instructionHash");
        String text="  Exact CASE\r\n"+UUID.randomUUID()+"  ";
        oldProfile.put("instructionText",text);
        var profile=mapper.convertValue(oldProfile,PushGoldenAiAuthorityController.AiPrincipalProfileV1.class);
        assertThat(profile.instructionText().equals(text)).isTrue();
    }

    private static final UUID PROJECT = UUID.fromString(
        "77120000-0000-4000-8000-000000000001"
    );
    private static final UUID DATASET = UUID.fromString(
        "77120000-0000-4000-8000-000000000002"
    );
    private static final Instant NOW = Instant.parse(
        "2026-09-06T12:00:00Z"
    );

    @Test
    void exposesExplicitMachineAuthorityWithoutHumanReviewClaim() {
        var service = mock(PushGoldenAiAuthorityService.class);
        var capabilities = mock(PushEvaluatorQualityCapabilitiesService.class);
        when(capabilities.requireCommandsEnabled(PROJECT))
            .thenReturn(Mono.empty());
        List<PushGoldenAiAuthorityController.AiPrincipalProfileV1> requestRows =
            List.of(
                profile("CURATOR", '1'),
                profile("REVIEWER_A", '2'),
                profile("REVIEWER_B", '3'),
                profile("ADJUDICATOR", '4'),
                profile("QA_LEAD", '5')
            );
        List<PushGoldenAiAuthorityPort.Principal> principals = requestRows
            .stream()
            .map(value -> new PushGoldenAiAuthorityPort.Principal(
                UUID.randomUUID(), UUID.randomUUID(), value.role(),
                value.provider(), value.model(), value.agentProfileHash(),
                com.svedentsov.qa.pushquality.evaluatorquality.application.PushEvaluatorQualityPolicyService.sha256Text(value.instructionText())
            )).toList();
        var configuration = new PushGoldenAiAuthorityService.Configuration(
            new PushGoldenAiAuthorityPort.ConfiguredAuthority(
                PROJECT, DATASET, "TOV_MESSAGE_SPECIFICITY", "AI_OPERATED",
                "a".repeat(64), principals, 2, NOW, false
            ),
            new PushGoldenDatasetPort.FrozenRegistry(
                DATASET, PROJECT, "TOV_MESSAGE_SPECIFICITY",
                "REGISTRY_FROZEN", 5, "b".repeat(64), "AI_OPERATED",
                "a".repeat(64), NOW, 3, NOW, false
            )
        );
        when(service.configureAndFreeze(
            PROJECT, DATASET, 1, true,
            "Изолированные роли AI для независимого процесса.",
            requestRows.stream().map(value ->
                new PushGoldenAiAuthorityService.PrincipalProfile(
                    value.role(), value.provider(), value.model(),
                    value.agentProfileHash(), value.instructionText()
                )).toList(),
            "ai-authority-controller-key-0001", null
        )).thenReturn(Mono.just(configuration));
        var controller = new PushGoldenAiAuthorityController(
            service, capabilities
        );
        var request = new PushGoldenAiAuthorityController
            .ConfigureAiAuthorityRequestV1(
                true,
                "Изолированные роли AI для независимого процесса.",
                requestRows
            );

        var response = controller.configure(
            PROJECT, DATASET, "\"1\"",
            "ai-authority-controller-key-0001", null, request
        ).block();

        assertThat(response).isNotNull();
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getHeaders().getETag()).isEqualTo("\"3\"");
        assertThat(response.getHeaders().getCacheControl()).isEqualTo(
            "no-store"
        );
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().authorityModel())
            .isEqualTo("AI_OPERATED");
        assertThat(response.getBody().principals()).hasSize(5);
        assertThat(response.getBody().toString())
            .doesNotContainIgnoringCase("human-reviewed");
        verify(capabilities).requireCommandsEnabled(PROJECT);
    }

    private static PushGoldenAiAuthorityController.AiPrincipalProfileV1 profile(
        String role,
        char marker
    ) {
        return new PushGoldenAiAuthorityController.AiPrincipalProfileV1(
            role, "LOCAL_AI_RUNTIME", "vendor-neutral-model-v1",
            String.valueOf(marker).repeat(64), "Exact technical instruction for " + role
        );
    }
}
