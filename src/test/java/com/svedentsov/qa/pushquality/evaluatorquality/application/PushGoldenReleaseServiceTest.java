package com.svedentsov.qa.pushquality.evaluatorquality.application;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.iam.security.PermissionDecisionService;
import com.svedentsov.qa.pushquality.application.PushProjectScopeAuthorizer;
import com.svedentsov.qa.pushquality.application.PushQualityFailure;
import com.svedentsov.qa.pushquality.application.port.artifact
    .PushArtifactStorePort;
import com.svedentsov.qa.pushquality.domain.PushContentFingerprints;
import com.svedentsov.qa.pushquality.domain.PushIngestionContracts
    .NormalizedContent;
import com.svedentsov.qa.shared.security.RequestIdentity;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

import static com.svedentsov.qa.iam.domain.IamPermissionCatalog
    .PUSH_QUALITY_GOLDEN_CURATE;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class PushGoldenReleaseServiceTest {

    private static final UUID PROJECT = UUID.fromString(
        "76150000-0000-4000-8000-000000000001"
    );
    private static final UUID PROGRAM = UUID.fromString(
        "76150000-0000-4000-8000-000000000002"
    );
    private static final UUID SOURCE = UUID.fromString(
        "76150000-0000-4000-8000-000000000003"
    );
    private static final UUID CURATOR = UUID.fromString(
        "76150000-0000-4000-8000-000000000004"
    );
    private static final Instant NOW = Instant.parse(
        "2026-09-01T02:30:00Z"
    );

    private final ObjectMapper mapper = new ObjectMapper();
    private PushGoldenReleasePort releases;
    private PushArtifactStorePort artifacts;
    private PushGoldenReleaseService service;

    @BeforeEach
    void setUp() {
        PushProjectScopeAuthorizer projects = mock(
            PushProjectScopeAuthorizer.class
        );
        PermissionDecisionService permissions = mock(
            PermissionDecisionService.class
        );
        releases = mock(PushGoldenReleasePort.class);
        artifacts = mock(PushArtifactStorePort.class);
        RequestIdentity identity = RequestIdentity.authenticated(
            "golden-curator", CURATOR.toString(),
            List.of("ROLE_QA_LEAD"), List.of(),
            List.of(PROJECT.toString()), List.of()
        );
        when(projects.requireProjectAccess(PROJECT))
            .thenReturn(Mono.just(identity));
        when(permissions.require(PUSH_QUALITY_GOLDEN_CURATE))
            .thenReturn(Mono.empty());
        service = new PushGoldenReleaseService(
            projects, permissions, artifacts, releases, mapper,
            Clock.fixed(NOW, ZoneOffset.UTC)
        );
    }

    @Test
    void readsAndVerifiesEveryEncryptedSourceBeforeMaterialization() {
        NormalizedContent content = new NormalizedContent(
            "Новый заголовок", "Новый независимый текст"
        );
        when(releases.findContext(PROJECT, PROGRAM))
            .thenReturn(Mono.just(context()));
        when(releases.listReleaseSources(PROJECT, PROGRAM))
            .thenReturn(Flux.just(source(
                PushContentFingerprints.normalizedContentHash(content),
                PushGoldenOverlapFingerprint.normalizedHash(content)
            )));
        when(artifacts.readGoldenSource(
            PROJECT, PROGRAM, SOURCE, "pushquality://golden/source"
        )).thenReturn(Mono.just(content));
        when(releases.materialize(any())).thenAnswer(invocation -> {
            PushGoldenReleasePort.MaterializeRelease command =
                invocation.getArgument(0);
            return Mono.just(new PushGoldenReleasePort.ReleaseCandidate(
                command.candidateId(), PROGRAM, PROJECT,
                command.datasetId(), command.revisionId(),
                "PENDING_QA_DECISION", command.sources().size(),
                command.evaluatorCount(), "revision-hash", "release-hash",
                9, NOW, false
            ));
        });

        StepVerifier.create(service.materialize(
                PROJECT, PROGRAM, 8,
                "golden-release-materialize-key-0001", null
            ))
            .assertNext(candidate -> {
                assertThat(candidate.itemCount()).isOne();
                assertThat(candidate.evaluatorCount()).isEqualTo(56);
                assertThat(candidate.status())
                    .isEqualTo("PENDING_QA_DECISION");
            })
            .verifyComplete();

        ArgumentCaptor<PushGoldenReleasePort.MaterializeRelease> captured =
            ArgumentCaptor.forClass(
                PushGoldenReleasePort.MaterializeRelease.class
            );
        verify(releases).materialize(captured.capture());
        assertThat(captured.getValue().sources()).singleElement()
            .satisfies(value -> assertThat(value.content())
                .isEqualTo(content));
    }

    @Test
    void rejectsChangedEncryptedContentBeforeWritingTheRelease() {
        NormalizedContent content = new NormalizedContent(
            "Подменённый заголовок", "Подменённый текст"
        );
        when(releases.findContext(PROJECT, PROGRAM))
            .thenReturn(Mono.just(context()));
        when(releases.listReleaseSources(PROJECT, PROGRAM))
            .thenReturn(Flux.just(source(
                "a".repeat(64), "b".repeat(64)
            )));
        when(artifacts.readGoldenSource(
            PROJECT, PROGRAM, SOURCE, "pushquality://golden/source"
        )).thenReturn(Mono.just(content));

        StepVerifier.create(service.materialize(
                PROJECT, PROGRAM, 8,
                "golden-release-materialize-key-0002", null
            ))
            .expectErrorSatisfies(error -> {
                assertThat(error).isInstanceOf(PushQualityFailure.class);
                assertThat(((PushQualityFailure) error).code())
                    .isEqualTo("GOLDEN_RELEASE_SOURCE_HASH_MISMATCH");
            })
            .verify();

        verify(releases, never()).materialize(any());
    }

    private PushGoldenReleasePort.ReleaseContext context() {
        return new PushGoldenReleasePort.ReleaseContext(
            PROGRAM, PROJECT, "LABELING", 8, 56,
            4, 56, 120, 0, "PASS", "CLEAN", UUID.randomUUID(),
            "CLEAN", 1,
            "registry-hash", "manifest-hash", UUID.randomUUID(),
            UUID.randomUUID(), 38, "execution-plan-digest",
            "READY_TO_PUBLISH", null, null, null, null, null, null
        );
    }

    private PushGoldenReleasePort.ReleaseSource source(
        String contentHash,
        String normalizedHash
    ) {
        return new PushGoldenReleasePort.ReleaseSource(
            SOURCE, 1, "new-source-1", "pushquality://golden/source",
            contentHash, normalizedHash,
            mapper.valueToTree(List.of("BASE"))
        );
    }
}
