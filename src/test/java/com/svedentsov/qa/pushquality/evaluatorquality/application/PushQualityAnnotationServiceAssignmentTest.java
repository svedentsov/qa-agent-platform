package com.svedentsov.qa.pushquality.evaluatorquality.application;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.iam.security.PermissionDecisionService;
import com.svedentsov.qa.pushquality.application.PushProjectScopeAuthorizer;
import com.svedentsov.qa.pushquality.application.PushQualityFailure;
import com.svedentsov.qa.pushquality.application.port.artifact.PushArtifactStorePort;
import com.svedentsov.qa.pushquality.dataset.application.PushDatasetTestRunService;
import com.svedentsov.qa.pushquality.domain.PushIngestionContracts.NormalizedContent;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushQualityAnnotationPort.Assignment;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushQualityAnnotationPort.PrimaryVote;
import com.svedentsov.qa.pushquality.evaluatorquality.domain.PushEvaluatorQualityContracts.AnnotationRole;
import com.svedentsov.qa.shared.security.RequestIdentity;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class PushQualityAnnotationServiceAssignmentTest {

    private static final UUID PROJECT = uuid(1);
    private static final UUID BATCH = uuid(2);
    private static final UUID UNIT = uuid(3);
    private static final UUID ASSIGNMENT = uuid(4);
    private static final UUID RUN = uuid(5);
    private static final UUID ROW = uuid(6);
    private static final UUID GOLDEN_PROGRAM = uuid(7);
    private static final UUID GOLDEN_SOURCE = uuid(8);
    private static final Instant NOW = Instant.parse("2026-08-30T12:00:00Z");

    private PushQualityAnnotationPort annotations;
    private PushArtifactStorePort artifacts;
    private PushQualityAnnotationService service;

    @BeforeEach
    void setUp() {
        PushProjectScopeAuthorizer projects = mock(PushProjectScopeAuthorizer.class);
        PermissionDecisionService permissions = mock(PermissionDecisionService.class);
        annotations = mock(PushQualityAnnotationPort.class);
        artifacts = mock(PushArtifactStorePort.class);
        RequestIdentity identity = RequestIdentity.authenticated(
            "qa-lead", "qa-lead-id", List.of("ROLE_QA_LEAD"),
            List.of(), List.of(PROJECT.toString()), List.of()
        );
        when(projects.requireProjectAccess(PROJECT)).thenReturn(Mono.just(identity));
        when(permissions.require(anyString())).thenReturn(Mono.empty());
        when(artifacts.readContentRevision(PROJECT, RUN, "locator"))
            .thenReturn(Mono.just(new NormalizedContent("Title", "Body")));
        when(artifacts.readGoldenSource(
            PROJECT, GOLDEN_PROGRAM, GOLDEN_SOURCE, "golden-locator"
        )).thenReturn(Mono.just(new NormalizedContent(
            "Golden title", "Golden body"
        )));
        service = new PushQualityAnnotationService(
            projects, permissions, annotations,
            mock(PushEvaluatorQualityPilotPort.class),
            mock(PushEvaluatorQualityComparisonPort.class),
            mock(PushDatasetTestRunService.class), artifacts,
            new ObjectMapper().findAndRegisterModules(),
            Clock.fixed(NOW, ZoneOffset.UTC)
        );
    }

    @Test
    void reviewerAssignmentNeverLoadsOrReturnsPeerVotes() {
        when(annotations.claim(any())).thenReturn(Mono.just(
            assignment(AnnotationRole.REVIEWER_A)
        ));

        StepVerifier.create(service.claim(PROJECT, BATCH, false))
            .assertNext(result -> {
                assertThat(result.blind()).isTrue();
                assertThat(result.state()).isEqualTo("ASSIGNED");
                assertThat(result.primaryVotes()).isEmpty();
            })
            .verifyComplete();

        verify(annotations, never()).primaryVotesForAdjudication(
            any(), any(), any(), anyString(), any()
        );
    }

    @Test
    void adjudicatorReceivesExactlyTwoRoleOnlyImmutablePrimaryVotes() {
        when(annotations.claim(any())).thenReturn(Mono.just(
            assignment(AnnotationRole.ADJUDICATOR)
        ));
        when(annotations.primaryVotesForAdjudication(
            PROJECT, UNIT, ASSIGNMENT, "qa-lead-id", NOW
        )).thenReturn(Flux.just(
            new PrimaryVote(
                AnnotationRole.REVIEWER_A, "PASS", "Observed no violation.",
                NOW.minusSeconds(120)
            ),
            new PrimaryVote(
                AnnotationRole.REVIEWER_B, "FAIL", "Observed a violation.",
                NOW.minusSeconds(60)
            )
        ));

        StepVerifier.create(service.claim(PROJECT, BATCH, true))
            .assertNext(result -> {
                assertThat(result.blind()).isFalse();
                assertThat(result.state()).isEqualTo("DISAGREEMENT");
                assertThat(result.primaryVotes()).hasSize(2);
                assertThat(result.primaryVotes())
                    .extracting(PrimaryVote::role)
                    .containsExactly(AnnotationRole.REVIEWER_A, AnnotationRole.REVIEWER_B);
                assertThat(result.primaryVotes())
                    .extracting(PrimaryVote::rationale)
                    .containsExactly("Observed no violation.", "Observed a violation.");
            })
            .verifyComplete();
    }

    @Test
    void adjudicationFailsClosedWhenPrimaryVoteSetIsNotExact() {
        when(annotations.claim(any())).thenReturn(Mono.just(
            assignment(AnnotationRole.ADJUDICATOR)
        ));
        when(annotations.primaryVotesForAdjudication(
            PROJECT, UNIT, ASSIGNMENT, "qa-lead-id", NOW
        )).thenReturn(Flux.just(new PrimaryVote(
            AnnotationRole.REVIEWER_A, "PASS", "Only one vote.",
            NOW.minusSeconds(60)
        )));

        StepVerifier.create(service.claim(PROJECT, BATCH, true))
            .expectErrorSatisfies(error -> {
                assertThat(error).isInstanceOf(PushQualityFailure.class);
                assertThat(((PushQualityFailure) error).code())
                    .isEqualTo("ADJUDICATION_PRIMARY_VOTES_NOT_EXACT");
            })
            .verify();

        verify(artifacts, never()).readContentRevision(any(), any(), anyString());
    }

    @Test
    void goldenAssignmentReadsOnlyTheSeparateEncryptedGoldenSource() {
        when(annotations.claim(any())).thenReturn(Mono.just(
            goldenAssignment(AnnotationRole.REVIEWER_A)
        ));

        StepVerifier.create(service.claim(PROJECT, BATCH, false))
            .assertNext(result -> {
                assertThat(result.blind()).isTrue();
                assertThat(result.inputPreview())
                    .isEqualTo("Golden title\n\nGolden body");
            })
            .verifyComplete();

        verify(artifacts).readGoldenSource(
            PROJECT, GOLDEN_PROGRAM, GOLDEN_SOURCE, "golden-locator"
        );
        verify(artifacts, never()).readContentRevision(any(), any(), anyString());
    }

    private static Assignment assignment(AnnotationRole role) {
        return new Assignment(
            ASSIGNMENT, UNIT, BATCH, PROJECT, "TOV_TITLE_LENGTH", role, 1,
            "qa-lead-id", RUN, ROW, null, null, 1, "locator",
            NOW.plusSeconds(900), 0, 1
        );
    }

    private static Assignment goldenAssignment(AnnotationRole role) {
        return new Assignment(
            ASSIGNMENT, UNIT, BATCH, PROJECT, "TOV_TITLE_LENGTH", role, 1,
            "qa-lead-id", null, null, GOLDEN_PROGRAM, GOLDEN_SOURCE, 1,
            "golden-locator", NOW.plusSeconds(900), 0, 1
        );
    }

    private static UUID uuid(int suffix) {
        return UUID.fromString(
            "75320000-0000-0000-0000-" + String.format("%012d", suffix)
        );
    }
}
