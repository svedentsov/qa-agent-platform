package com.svedentsov.qa.pushquality.evaluatorquality.application;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.iam.security.PermissionDecisionService;
import com.svedentsov.qa.pushquality.application.PushProjectScopeAuthorizer;
import com.svedentsov.qa.pushquality.application.PushQualityFailure;
import com.svedentsov.qa.pushquality.application.port.identity.PushActor;
import com.svedentsov.qa.pushquality.evaluatorquality.application
    .PushGoldenDatasetService.ParticipantAssignment;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static com.svedentsov.qa.iam.domain.IamPermissionCatalog.PUSH_QUALITY_EVALUATION_READ;
import static com.svedentsov.qa.iam.domain.IamPermissionCatalog.PUSH_QUALITY_GOLDEN_CURATE;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class PushGoldenDatasetServiceTest {

    private static final UUID PROJECT = UUID.fromString(
        "76910000-0000-4000-8000-000000000001"
    );
    private static final UUID PROGRAM = UUID.fromString(
        "76910000-0000-4000-8000-000000000002"
    );
    private static final UUID DATASET = UUID.fromString(
        "76910000-0000-4000-8000-000000000003"
    );
    private static final UUID ACTOR = UUID.fromString(
        "76910000-0000-4000-8000-000000000004"
    );

    private PushProjectScopeAuthorizer projects;
    private PermissionDecisionService permissions;
    private PushGoldenDatasetPort port;
    private PushGoldenDatasetService service;

    @BeforeEach
    void setUp() {
        projects = mock(PushProjectScopeAuthorizer.class);
        permissions = mock(PermissionDecisionService.class);
        port = mock(PushGoldenDatasetPort.class);
        when(projects.requireProjectAccess(PROJECT)).thenReturn(Mono.just(
            new PushActor(ACTOR.toString(), Optional.of("reader"), PushActor.TrustLevel.AUTHENTICATED)
        ));
        when(permissions.require(PUSH_QUALITY_EVALUATION_READ))
            .thenReturn(Mono.empty());
        when(permissions.require(PUSH_QUALITY_GOLDEN_CURATE))
            .thenReturn(Mono.empty());
        service = new PushGoldenDatasetService(
            projects, permissions, port,
            new ObjectMapper().findAndRegisterModules()
        );
    }

    @Test
    void returnsOracleFreeRegistryAfterProjectAndPermissionChecks() {
        var summary = summary(DATASET, "TOV_MESSAGE_SPECIFICITY", "PUBLISHED", 9);
        var progress = new PushGoldenDatasetPort.Progress(
            PROJECT,
            PROGRAM,
            1,
            0,
            1,
            54,
            56,
            false,
            "READINESS",
            "RUNNING",
            1,
            56,
            0,
            0,
            0,
            0,
            0,
            0,
            0,
            0,
            0,
            0,
            null,
            Instant.parse("2026-09-13T08:00:00Z"),
            Instant.parse("2026-09-13T08:01:00Z"),
            false,
            900,
            null
        );
        when(port.progress(PROJECT, PROGRAM)).thenReturn(Mono.just(progress));
        when(port.list(PROJECT, PROGRAM)).thenReturn(Flux.just(summary));

        StepVerifier.create(service.registry(PROJECT, PROGRAM))
            .assertNext(registry -> {
                assertThat(registry.progress()).isEqualTo(progress);
                assertThat(registry.datasets()).containsExactly(summary);
                assertThat(registry.datasets().getFirst().evaluatorCode())
                    .isEqualTo("TOV_MESSAGE_SPECIFICITY");
            })
            .verifyComplete();

        verify(projects).requireProjectAccess(PROJECT);
        verify(permissions).require(PUSH_QUALITY_EVALUATION_READ);
        verify(port).progress(PROJECT, PROGRAM);
        verify(port).list(PROJECT, PROGRAM);
    }

    @Test
    void missingDatasetIsReportedOnlyAfterAuthorization() {
        when(port.find(PROJECT, DATASET)).thenReturn(Mono.empty());

        StepVerifier.create(service.find(PROJECT, DATASET))
            .expectErrorSatisfies(error -> {
                assertThat(error).isInstanceOf(PushQualityFailure.class);
                assertThat(((PushQualityFailure) error).code())
                    .isEqualTo("GOLDEN_DATASET_NOT_FOUND");
            })
            .verify();

        verify(projects).requireProjectAccess(PROJECT);
        verify(permissions).require(PUSH_QUALITY_EVALUATION_READ);
        verify(port).find(PROJECT, DATASET);
    }

    @Test
    void resolvesLatestProjectProgramWhenCatalogDoesNotSpecifyOne() {
        var summary = summary(DATASET, "TOV_MESSAGE_SPECIFICITY", "PUBLISHED", 9);
        var progress = new PushGoldenDatasetPort.Progress(
            PROJECT,
            PROGRAM,
            1,
            0,
            0,
            59,
            60,
            false,
            "READINESS",
            "RUNNING",
            1,
            60,
            0,
            0,
            0,
            0,
            0,
            0,
            0,
            0,
            0,
            0,
            null,
            Instant.parse("2026-09-13T08:00:00Z"),
            Instant.parse("2026-09-13T08:01:00Z"),
            false,
            900,
            null
        );
        when(port.findLatestProgramId(PROJECT)).thenReturn(Mono.just(PROGRAM));
        when(port.progress(PROJECT, PROGRAM)).thenReturn(Mono.just(progress));
        when(port.list(PROJECT, PROGRAM)).thenReturn(Flux.just(summary));

        StepVerifier.create(service.registry(PROJECT, null))
            .assertNext(registry -> {
                assertThat(registry.progress()).isEqualTo(progress);
                assertThat(registry.datasets()).containsExactly(summary);
            })
            .verifyComplete();

        verify(projects).requireProjectAccess(PROJECT);
        verify(permissions).require(PUSH_QUALITY_EVALUATION_READ);
        verify(port).findLatestProgramId(PROJECT);
        verify(port).progress(PROJECT, PROGRAM);
        verify(port).list(PROJECT, PROGRAM);
    }

    @Test
    void exposesTheLatestGoldenProgramForTheCanonicalDatasetCatalog() {
        var summary = summary(DATASET, "TOV_MESSAGE_SPECIFICITY", "LABELING", 9);
        var progress = new PushGoldenDatasetPort.Progress(
            PROJECT, PROGRAM, 0, 0, 0, 1, 1, false,
            "ANNOTATION", "RUNNING", 0, 1,
            600, 600, 600, 0, 0, 0, 0, 0, 0, 0,
            "TOV_MESSAGE_SPECIFICITY",
            Instant.parse("2026-09-13T08:00:00Z"),
            Instant.parse("2026-09-13T08:01:00Z"), true, 900, null
        );
        when(port.findLatestProgramId(PROJECT)).thenReturn(Mono.just(PROGRAM));
        when(port.progress(PROJECT, PROGRAM)).thenReturn(Mono.just(progress));
        when(port.list(PROJECT, PROGRAM)).thenReturn(Flux.just(summary));

        StepVerifier.create(service.currentCatalog(PROJECT))
            .assertNext(catalog -> {
                assertThat(catalog.progress()).isEqualTo(progress);
                assertThat(catalog.datasets()).containsExactly(summary);
            })
            .verifyComplete();

        verify(projects).requireProjectAccess(PROJECT);
        verify(permissions).require(PUSH_QUALITY_EVALUATION_READ);
        verify(port).findLatestProgramId(PROJECT);
        verify(port).progress(PROJECT, PROGRAM);
        verify(port).list(PROJECT, PROGRAM);
    }

    @Test
    void reportsMissingGoldenProgramAfterAuthorizedCurrentLookup() {
        when(port.findLatestProgramId(PROJECT)).thenReturn(Mono.empty());

        StepVerifier.create(service.registry(PROJECT, null))
            .expectErrorSatisfies(error -> {
                assertThat(error).isInstanceOf(PushQualityFailure.class);
                assertThat(((PushQualityFailure) error).code())
                    .isEqualTo("GOLDEN_PROGRAM_NOT_FOUND");
            })
            .verify();

        verify(projects).requireProjectAccess(PROJECT);
        verify(permissions).require(PUSH_QUALITY_EVALUATION_READ);
        verify(port).findLatestProgramId(PROJECT);
        verify(port, never()).progress(PROJECT, PROGRAM);
    }

    @Test
    void freezesExactlyOneDatasetWithFiveDistinctRoles() {
        var dataset = summary(DATASET, "TOV_MESSAGE_SPECIFICITY", "DRAFT", 1);
        when(port.find(PROJECT, DATASET)).thenReturn(Mono.just(dataset));
        when(port.freezeRegistry(any())).thenAnswer(invocation -> {
            PushGoldenDatasetPort.FreezeRegistry command = invocation
                .getArgument(0);
            return Mono.just(new PushGoldenDatasetPort.FrozenRegistry(
                command.goldenDatasetId(),
                command.projectId(),
                dataset.evaluatorCode(),
                "REGISTRY_FROZEN",
                5,
                "e".repeat(64),
                "HUMAN_INDEPENDENT",
                null,
                command.occurredAt(),
                2,
                command.occurredAt(),
                false
            ));
        });
        List<ParticipantAssignment> roster = List.of(
            participant(11, "REVIEWER_A"),
            participant(12, "REVIEWER_B"),
            participant(13, "ADJUDICATOR"),
            participant(14, "QA_LEAD")
        );

        StepVerifier.create(service.freezeRegistry(
            PROJECT, DATASET, 1, roster,
            "golden-dataset-registry-key-0001", null
        )).assertNext(result -> {
            assertThat(result.status()).isEqualTo("REGISTRY_FROZEN");
            assertThat(result.participantCount()).isEqualTo(5);
            assertThat(result.aggregateRevision()).isEqualTo(2);
        }).verifyComplete();

        var captor = org.mockito.ArgumentCaptor.forClass(
            PushGoldenDatasetPort.FreezeRegistry.class
        );
        verify(port).freezeRegistry(captor.capture());
        assertThat(captor.getValue().participants())
            .extracting(PushGoldenDatasetPort.ParticipantAssignment::role)
            .containsExactly(
                "ADJUDICATOR", "CURATOR", "QA_LEAD",
                "REVIEWER_A", "REVIEWER_B"
            );
        assertThat(captor.getValue().participants())
            .extracting(PushGoldenDatasetPort.ParticipantAssignment::userId)
            .doesNotHaveDuplicates()
            .contains(ACTOR);
        assertThat(captor.getValue().registrySnapshot().toString())
            .contains("TOV_MESSAGE_SPECIFICITY")
            .doesNotContain("oracle");
    }

    @Test
    void rejectsRosterThatReusesOneHumanAcrossRoles() {
        ParticipantAssignment reviewer = participant(21, "REVIEWER_A");
        List<ParticipantAssignment> roster = List.of(
            reviewer,
            new ParticipantAssignment(
                UUID.randomUUID(), reviewer.userId(), "REVIEWER_B", "reason"
            ),
            participant(22, "ADJUDICATOR"),
            participant(23, "QA_LEAD")
        );

        assertThatThrownBy(() -> service.freezeRegistry(
            PROJECT, DATASET, 1, roster,
            "golden-dataset-registry-key-0002", null
        )).isInstanceOf(PushQualityFailure.class)
            .satisfies(error -> assertThat(((PushQualityFailure) error).code())
                .isEqualTo("GOLDEN_DATASET_PARTICIPANT_ROSTER_INVALID"));

        verify(port, never()).freezeRegistry(any());
    }

    @Test
    void rejectsCuratorWhoIsAlsoAssignedAWorkflowRole() {
        var dataset = summary(DATASET, "TOV_MESSAGE_SPECIFICITY", "DRAFT", 1);
        when(port.find(PROJECT, DATASET)).thenReturn(Mono.just(dataset));
        List<ParticipantAssignment> roster = List.of(
            new ParticipantAssignment(
                UUID.randomUUID(), ACTOR, "REVIEWER_A", "reason"
            ),
            participant(31, "REVIEWER_B"),
            participant(32, "ADJUDICATOR"),
            participant(33, "QA_LEAD")
        );

        StepVerifier.create(service.freezeRegistry(
            PROJECT, DATASET, 1, roster,
            "golden-dataset-registry-key-0003", null
        )).expectErrorSatisfies(error -> {
            assertThat(error).isInstanceOf(PushQualityFailure.class);
            assertThat(((PushQualityFailure) error).code()).isEqualTo(
                "GOLDEN_DATASET_FIVE_DISTINCT_HUMANS_REQUIRED"
            );
        }).verify();

        verify(port, never()).freezeRegistry(any());
    }

    private static ParticipantAssignment participant(int suffix, String role) {
        return new ParticipantAssignment(
            UUID.fromString("76910000-0000-4000-8000-0000000001"
                + String.format("%02d", suffix)),
            UUID.fromString("76910000-0000-4000-8000-0000000002"
                + String.format("%02d", suffix)),
            role, "Независимая роль для Golden-набора."
        );
    }

    static PushGoldenDatasetPort.DatasetSummary summary(
        UUID id,
        String evaluatorCode,
        String status,
        long revision
    ) {
        return new PushGoldenDatasetPort.DatasetSummary(
            id,
            PROGRAM,
            UUID.randomUUID(),
            PROJECT,
            evaluatorCode,
            UUID.randomUUID(),
            3,
            "a".repeat(64),
            "b".repeat(64),
            "HUMAN_INDEPENDENT",
            null,
            status,
            Instant.parse("2026-09-05T23:00:00Z"),
            5,
            120,
            1,
            120,
            600,
            120,
            "PASS",
            0,
            "c".repeat(64),
            "CLEAN",
            null,
            null,
            UUID.randomUUID(),
            UUID.randomUUID(),
            "d".repeat(64),
            revision,
            Instant.parse("2026-09-06T00:00:00Z")
        );
    }
}
