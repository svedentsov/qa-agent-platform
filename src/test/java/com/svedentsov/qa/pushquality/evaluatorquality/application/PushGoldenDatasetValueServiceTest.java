package com.svedentsov.qa.pushquality.evaluatorquality.application;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.iam.security.PermissionDecisionService;
import com.svedentsov.qa.pushquality.application.PushProjectScopeAuthorizer;
import com.svedentsov.qa.pushquality.application.PushQualityFailure;
import com.svedentsov.qa.pushquality.application.port.artifact
    .PushArtifactStorePort;
import com.svedentsov.qa.pushquality.application.port.identity.PushActor;
import com.svedentsov.qa.pushquality.domain.PushIngestionContracts
    .NormalizedContent;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import static com.svedentsov.qa.iam.domain.IamPermissionCatalog
    .PUSH_QUALITY_EVALUATION_READ;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

class PushGoldenDatasetValueServiceTest {

    private static final UUID PROJECT = UUID.fromString(
        "76980000-0000-4000-8000-000000000001"
    );
    private static final UUID PROGRAM = UUID.fromString(
        "76980000-0000-4000-8000-000000000002"
    );
    private static final UUID DATASET = UUID.fromString(
        "76980000-0000-4000-8000-000000000003"
    );
    private static final UUID ACTOR = UUID.fromString(
        "76980000-0000-4000-8000-000000000004"
    );
    private static final Instant NOW = Instant.parse(
        "2026-09-11T15:30:00Z"
    );

    private PushProjectScopeAuthorizer projects;
    private PermissionDecisionService permissions;
    private PushGoldenDatasetPort datasets;
    private PushArtifactStorePort artifacts;
    private PushGoldenDatasetValueService service;

    @BeforeEach
    void setUp() {
        projects = mock(PushProjectScopeAuthorizer.class);
        permissions = mock(PermissionDecisionService.class);
        datasets = mock(PushGoldenDatasetPort.class);
        artifacts = mock(PushArtifactStorePort.class);
        when(projects.requireProjectAccess(PROJECT)).thenReturn(Mono.just(
            new PushActor(ACTOR.toString(), Optional.of("reader"), PushActor.TrustLevel.AUTHENTICATED)
        ));
        when(permissions.require(PUSH_QUALITY_EVALUATION_READ))
            .thenReturn(Mono.empty());
        service = new PushGoldenDatasetValueService(
            projects, permissions, datasets, artifacts
        );
    }

    @Test
    void returnsActualValuesInStablePageOrderWithoutPrivateLocators() {
        var first = source(11, 2, "source-2", "ELIGIBLE");
        var second = source(12, 3, "source-3", "EXCLUDED");
        when(datasets.find(PROJECT, DATASET))
            .thenReturn(Mono.just(summary()));
        when(datasets.countSourceValues(PROJECT, DATASET))
            .thenReturn(Mono.just(3L));
        when(datasets.listSourceValues(PROJECT, DATASET, 1, 2))
            .thenReturn(Flux.just(first, second));
        when(artifacts.readGoldenDatasetSource(
            eq(PROJECT), eq(DATASET), eq(first.id()), anyString()
        )).thenReturn(Mono.just(new NormalizedContent(
            "Пуш 2", "Описание 2", "Инсайт 2", "Причина 2"
        )));
        when(artifacts.readGoldenDatasetSource(
            eq(PROJECT), eq(DATASET), eq(second.id()), anyString()
        )).thenReturn(Mono.just(new NormalizedContent(
            "Пуш 3", "Описание 3"
        )));

        StepVerifier.create(service.list(PROJECT, DATASET, 1, 2))
            .assertNext(page -> {
                assertThat(page.goldenDatasetId()).isEqualTo(DATASET);
                assertThat(page.evaluatorCode()).isEqualTo("TOV_LETTER_YO");
                assertThat(page.offset()).isEqualTo(1);
                assertThat(page.limit()).isEqualTo(2);
                assertThat(page.total()).isEqualTo(3);
                assertThat(page.nextOffset()).isNull();
                assertThat(page.items())
                    .extracting(PushGoldenDatasetValueService.Value::sourceKey)
                    .containsExactly("source-2", "source-3");
                assertThat(page.items().getFirst().title())
                    .isEqualTo("Пуш 2");
                assertThat(page.items().getFirst().sliceCodes())
                    .containsExactly("positive", "letter-yo");
                assertThat(page.items().getLast().exclusionReason())
                    .isEqualTo("duplicate");
                String json = new ObjectMapper()
                    .findAndRegisterModules()
                    .valueToTree(page)
                    .toString();
                assertThat(json)
                    .contains("Пуш 2", "Описание 3")
                    .doesNotContain("artifactLocator", "private://");
            })
            .verifyComplete();

        verify(projects).requireProjectAccess(PROJECT);
        verify(permissions).require(PUSH_QUALITY_EVALUATION_READ);
        verify(datasets).listSourceValues(PROJECT, DATASET, 1, 2);
    }

    @Test
    void reportsNextOffsetForAnIncompletePage() {
        var source = source(21, 101, "source-101", "PENDING");
        when(datasets.find(PROJECT, DATASET))
            .thenReturn(Mono.just(summary()));
        when(datasets.countSourceValues(PROJECT, DATASET))
            .thenReturn(Mono.just(600L));
        when(datasets.listSourceValues(PROJECT, DATASET, 100, 100))
            .thenReturn(Flux.just(source));
        when(artifacts.readGoldenDatasetSource(
            PROJECT, DATASET, source.id(), source.artifactLocator()
        )).thenReturn(Mono.just(new NormalizedContent("Пуш", "Текст")));

        StepVerifier.create(service.list(PROJECT, DATASET, 100, 100))
            .assertNext(page -> {
                assertThat(page.total()).isEqualTo(600);
                assertThat(page.nextOffset()).isEqualTo(101);
                assertThat(page.items()).hasSize(1);
            })
            .verifyComplete();
    }

    @Test
    void rejectsInvalidPageBeforeAuthorizationOrStorageAccess() {
        StepVerifier.create(service.list(PROJECT, DATASET, -1, 101))
            .expectErrorSatisfies(error -> {
                assertThat(error).isInstanceOf(PushQualityFailure.class);
                assertThat(((PushQualityFailure) error).code())
                    .isEqualTo("GOLDEN_DATASET_VALUE_PAGE_INVALID");
            })
            .verify();

        verifyNoInteractions(projects, permissions, datasets, artifacts);
    }

    @Test
    void missingDatasetIsReportedAfterAuthorizationWithoutReadingValues() {
        when(datasets.find(PROJECT, DATASET)).thenReturn(Mono.empty());

        StepVerifier.create(service.list(PROJECT, DATASET, 0, 100))
            .expectErrorSatisfies(error -> {
                assertThat(error).isInstanceOf(PushQualityFailure.class);
                assertThat(((PushQualityFailure) error).code())
                    .isEqualTo("GOLDEN_DATASET_NOT_FOUND");
            })
            .verify();

        verify(projects).requireProjectAccess(PROJECT);
        verify(permissions).require(PUSH_QUALITY_EVALUATION_READ);
        verify(datasets, never()).countSourceValues(PROJECT, DATASET);
        verifyNoInteractions(artifacts);
    }

    @Test
    void missingSourceArtifactIsAnExplicitConflict() {
        var source = source(31, 1, "source-1", "ELIGIBLE");
        when(datasets.find(PROJECT, DATASET))
            .thenReturn(Mono.just(summary()));
        when(datasets.countSourceValues(PROJECT, DATASET))
            .thenReturn(Mono.just(1L));
        when(datasets.listSourceValues(PROJECT, DATASET, 0, 100))
            .thenReturn(Flux.just(source));
        when(artifacts.readGoldenDatasetSource(
            PROJECT, DATASET, source.id(), source.artifactLocator()
        )).thenReturn(Mono.empty());

        StepVerifier.create(service.list(PROJECT, DATASET, 0, 100))
            .expectErrorSatisfies(error -> {
                assertThat(error).isInstanceOf(PushQualityFailure.class);
                assertThat(((PushQualityFailure) error).code())
                    .isEqualTo(
                        "GOLDEN_DATASET_VALUE_ARTIFACT_UNAVAILABLE"
                    );
            })
            .verify();
    }

    private static PushGoldenDatasetPort.SourceValueReference source(
        int suffix,
        int ordinal,
        String sourceKey,
        String eligibility
    ) {
        return new PushGoldenDatasetPort.SourceValueReference(
            UUID.fromString(String.format(
                "76980000-0000-4000-8000-%012d", suffix
            )),
            DATASET, PROJECT, "TOV_LETTER_YO", ordinal, sourceKey,
            NOW.minusSeconds(60), "private://source/" + suffix,
            new ObjectMapper().createArrayNode()
                .add("positive").add("letter-yo"),
            eligibility,
            "EXCLUDED".equals(eligibility) ? "duplicate" : null,
            4, NOW
        );
    }

    private static PushGoldenDatasetPort.DatasetSummary summary() {
        return new PushGoldenDatasetPort.DatasetSummary(
            DATASET,
            PROGRAM,
            UUID.fromString(
                "76980000-0000-4000-8000-000000000005"
            ),
            PROJECT,
            "TOV_LETTER_YO",
            UUID.fromString(
                "76980000-0000-4000-8000-000000000006"
            ),
            4,
            "a".repeat(64),
            "b".repeat(64),
            "AI_OPERATED",
            "c".repeat(64),
            "CORPUS_IMPORTED",
            NOW.minusSeconds(3600),
            5,
            600,
            0,
            600,
            600,
            0,
            "PASS",
            0,
            null,
            "CLEAN",
            null,
            null,
            null,
            null,
            null,
            4,
            NOW
        );
    }
}
