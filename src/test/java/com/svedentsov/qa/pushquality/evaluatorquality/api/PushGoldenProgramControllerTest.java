package com.svedentsov.qa.pushquality.evaluatorquality.api;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushGoldenProgramPort;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushGoldenProgramService;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class PushGoldenProgramControllerTest {

    @Test
    void eligibleParticipantsAreNoStoreAndDoNotRequireCommandFlag() {
        UUID projectId = UUID.fromString(
            "75710000-0000-4000-8000-000000000010"
        );
        var participant = new PushGoldenProgramPort.EligibleParticipant(
            UUID.fromString("75710000-0000-4000-8000-000000000011"),
            UUID.fromString("75710000-0000-4000-8000-000000000012"),
            "reviewer-a", "Reviewer A", true, false, false
        );
        PushGoldenProgramService service = mock(PushGoldenProgramService.class);
        PushEvaluatorQualityCapabilitiesService capabilities =
            mock(PushEvaluatorQualityCapabilitiesService.class);
        when(service.eligibleParticipants(projectId))
            .thenReturn(Mono.just(List.of(participant)));
        PushGoldenProgramController controller =
            new PushGoldenProgramController(service, capabilities);

        var response = controller.eligibleParticipants(projectId).block();

        assertThat(response).isNotNull();
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getHeaders().getCacheControl()).isEqualTo("no-store");
        assertThat(response.getBody()).singleElement().satisfies(value -> {
            assertThat(value.membershipId()).isEqualTo(participant.membershipId());
            assertThat(value.displayName()).isEqualTo("Reviewer A");
            assertThat(value.canAnnotate()).isTrue();
        });
        verify(service).eligibleParticipants(projectId);
        verifyNoInteractions(capabilities);
    }

    @Test
    void preflightIsReadOnlyNoStoreAndKeepsAllBlockers() throws Exception {
        UUID projectId = UUID.fromString(
            "75710000-0000-4000-8000-000000000001"
        );
        UUID publicationId = UUID.fromString(
            "75710000-0000-4000-8000-000000000002"
        );
        UUID profileId = UUID.fromString(
            "75710000-0000-4000-8000-000000000003"
        );
        Instant now = Instant.parse("2026-08-31T16:45:00Z");
        var profile = new PushGoldenProgramPort.ProfilePublication(
            publicationId, projectId, profileId, 37, "a".repeat(64),
            95, new ObjectMapper().readTree("[]"), now
        );
        var preflight = new PushGoldenProgramService.GoldenPreflight(
            "BLOCKED", "BLOCKED", now, profile, "b".repeat(64), 56, 55, 1,
            new PushGoldenProgramService.SamplePolicy(
                120, 60, 600, 60, 60, 20, 0.80, 0.05
            ),
            new PushGoldenProgramPort.ParticipantReadiness(
                0, 0, 0, 0, 0, false, false
            ),
            new PushGoldenProgramPort.ExistingEvidence(
                0, 0, 0, null, null, null, null, 0
            ),
            List.of(),
            List.of(new PushGoldenProgramService.Blocker(
                "PROFILE_EVALUATOR_VERSION_DRIFT",
                "Профиль устарел.", List.of("TOV_PRODUCT_SCENARIO_FIT")
            )),
            List.of(new PushGoldenProgramService.Blocker(
                "PROFILE_EVALUATOR_VERSION_DRIFT",
                "Профиль устарел.", List.of("TOV_PRODUCT_SCENARIO_FIT")
            ))
        );
        PushGoldenProgramService service = mock(PushGoldenProgramService.class);
        when(service.preflight(projectId, publicationId))
            .thenReturn(Mono.just(preflight));
        PushGoldenProgramController controller =
            new PushGoldenProgramController(
                service,
                mock(PushEvaluatorQualityCapabilitiesService.class)
            );

        var response = controller.preflight(projectId, publicationId).block();

        assertThat(response).isNotNull();
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getHeaders().getCacheControl()).isEqualTo("no-store");
        assertThat(response.getBody()).isSameAs(preflight);
        assertThat(response.getBody().blockers()).singleElement()
            .satisfies(blocker -> assertThat(blocker.evaluatorCodes())
                .containsExactly("TOV_PRODUCT_SCENARIO_FIT"));
        verify(service).preflight(projectId, publicationId);
    }

    @Test
    void createsDraftOnlyBehindCommandGateAndReturnsCreated() {
        UUID projectId = UUID.fromString(
            "75810000-0000-4000-8000-000000000001"
        );
        UUID publicationId = UUID.fromString(
            "75810000-0000-4000-8000-000000000002"
        );
        UUID programId = UUID.fromString(
            "75810000-0000-4000-8000-000000000003"
        );
        Instant now = Instant.parse("2026-08-31T18:50:00Z");
        PushGoldenProgramService service = mock(PushGoldenProgramService.class);
        PushEvaluatorQualityCapabilitiesService capabilities =
            mock(PushEvaluatorQualityCapabilitiesService.class);
        when(capabilities.requireCommandsEnabled(projectId))
            .thenReturn(Mono.empty());
        when(service.createDraft(
            projectId, publicationId, "golden-draft-key-0001", null
        )).thenReturn(Mono.just(new PushGoldenProgramPort.DraftProgram(
            programId, projectId, publicationId, "DRAFT", 56,
            "a".repeat(64), "b".repeat(64), "c".repeat(64),
            1, now, false
        )));
        PushGoldenProgramController controller =
            new PushGoldenProgramController(service, capabilities);

        var response = controller.createDraft(
            projectId, "golden-draft-key-0001", null,
            new PushGoldenProgramController.CreateGoldenDraftRequestV1(
                publicationId
            )
        ).block();

        assertThat(response).isNotNull();
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(response.getHeaders().getCacheControl()).isEqualTo("no-store");
        assertThat(response.getHeaders().getETag()).isEqualTo("\"1\"");
        assertThat(response.getHeaders().getLocation()).hasToString(
            "/api/v1/projects/" + projectId
                + "/push-quality/golden-programs/" + programId
        );
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().evaluatorPlanCount()).isEqualTo(56);
        assertThat(response.getBody().idempotentReplay()).isFalse();
        verify(capabilities).requireCommandsEnabled(projectId);
        verify(service).createDraft(
            projectId, publicationId, "golden-draft-key-0001", null
        );
    }

    @Test
    void createsSuccessorBehindCommandGateWithExactPredecessorRevision() {
        UUID projectId = UUID.fromString(
            "75810000-0000-4000-8000-000000000011"
        );
        UUID predecessorId = UUID.fromString(
            "75810000-0000-4000-8000-000000000012"
        );
        UUID publicationId = UUID.fromString(
            "75810000-0000-4000-8000-000000000013"
        );
        UUID successorId = UUID.fromString(
            "75810000-0000-4000-8000-000000000014"
        );
        Instant now = Instant.parse("2026-09-09T00:20:00Z");
        PushGoldenProgramService service = mock(PushGoldenProgramService.class);
        PushEvaluatorQualityCapabilitiesService capabilities =
            mock(PushEvaluatorQualityCapabilitiesService.class);
        when(capabilities.requireCommandsEnabled(projectId))
            .thenReturn(Mono.empty());
        when(service.createSuccessorDraft(
            projectId, predecessorId, 9, publicationId,
            "golden-successor-key-0001", null
        )).thenReturn(Mono.just(new PushGoldenProgramPort.DraftProgram(
            successorId, projectId, publicationId, "DRAFT", 60,
            "a".repeat(64), "b".repeat(64), "c".repeat(64),
            1, now, false
        )));
        PushGoldenProgramController controller =
            new PushGoldenProgramController(service, capabilities);

        var response = controller.createSuccessorDraft(
            projectId, predecessorId, "\"9\"",
            "golden-successor-key-0001", null,
            new PushGoldenProgramController.CreateGoldenDraftRequestV1(
                publicationId
            )
        ).block();

        assertThat(response).isNotNull();
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(response.getHeaders().getETag()).isEqualTo("\"1\"");
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().id()).isEqualTo(successorId);
        verify(capabilities).requireCommandsEnabled(projectId);
        verify(service).createSuccessorDraft(
            projectId, predecessorId, 9, publicationId,
            "golden-successor-key-0001", null
        );
    }

    @Test
    void disabledCommandGateNeverCallsDraftService() {
        UUID projectId = UUID.randomUUID();
        PushGoldenProgramService service = mock(PushGoldenProgramService.class);
        PushEvaluatorQualityCapabilitiesService capabilities =
            mock(PushEvaluatorQualityCapabilitiesService.class);
        when(capabilities.requireCommandsEnabled(projectId))
            .thenReturn(Mono.error(new IllegalStateException("disabled")));
        PushGoldenProgramController controller =
            new PushGoldenProgramController(service, capabilities);

        StepVerifier.create(controller.createDraft(
            projectId, "golden-draft-key-0002", null,
            new PushGoldenProgramController.CreateGoldenDraftRequestV1(
                UUID.randomUUID()
            )
        )).expectErrorMessage("disabled").verify();

        verifyNoInteractions(service);
    }

}
