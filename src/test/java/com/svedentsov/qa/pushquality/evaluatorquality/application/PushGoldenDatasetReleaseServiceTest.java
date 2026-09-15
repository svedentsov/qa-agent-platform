package com.svedentsov.qa.pushquality.evaluatorquality.application;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.iam.security.PermissionDecisionService;
import com.svedentsov.qa.pushquality.application.PushProjectScopeAuthorizer;
import com.svedentsov.qa.pushquality.application.PushQualityFailure;
import com.svedentsov.qa.pushquality.application.port.artifact
    .PushArtifactStorePort;
import com.svedentsov.qa.pushquality.application.port.identity.PushActor;
import com.svedentsov.qa.pushquality.domain.PushContentFingerprints;
import com.svedentsov.qa.pushquality.domain.PushIngestionContracts
    .NormalizedContent;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.*;

import static com.svedentsov.qa.iam.domain.IamPermissionCatalog
    .PUSH_QUALITY_EVALUATOR_APPROVE;
import static com.svedentsov.qa.iam.domain.IamPermissionCatalog
    .PUSH_QUALITY_GOLDEN_CURATE;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class PushGoldenDatasetReleaseServiceTest {

    private static final UUID PROJECT = UUID.fromString(
        "76980000-0000-4000-8000-000000000001"
    );
    private static final UUID PROGRAM = UUID.fromString(
        "76980000-0000-4000-8000-000000000002"
    );
    private static final UUID GOLDEN_DATASET = UUID.fromString(
        "76980000-0000-4000-8000-000000000003"
    );
    private static final UUID ANCHOR = UUID.fromString(
        "76980000-0000-4000-8000-000000000004"
    );
    private static final UUID ACTOR = UUID.fromString(
        "76980000-0000-4000-8000-000000000005"
    );
    private static final UUID CANDIDATE = UUID.fromString(
        "76980000-0000-4000-8000-000000000006"
    );
    private static final UUID RELEASE_DATASET = UUID.fromString(
        "76980000-0000-4000-8000-000000000007"
    );
    private static final UUID RELEASE_REVISION = UUID.fromString(
        "76980000-0000-4000-8000-000000000008"
    );
    private static final UUID COMPARISON = UUID.fromString(
        "76980000-0000-4000-8000-000000000009"
    );
    private static final UUID PRODUCTION_DATASET = UUID.fromString(
        "76980000-0000-4000-8000-000000000010"
    );
    private static final UUID PRODUCTION_REVISION = UUID.fromString(
        "76980000-0000-4000-8000-000000000011"
    );
    private static final UUID POLICY = UUID.fromString(
        "76980000-0000-4000-8000-000000000012"
    );
    private static final UUID CONTROL_EVIDENCE = UUID.fromString(
        "76980000-0000-4000-8000-000000000013"
    );
    private static final UUID CONTROL_DATASET = UUID.fromString(
        "76980000-0000-4000-8000-000000000014"
    );
    private static final UUID CONTROL_REVISION = UUID.fromString(
        "76980000-0000-4000-8000-000000000015"
    );
    private static final UUID CONTROL_RUN = UUID.fromString(
        "76980000-0000-4000-8000-000000000016"
    );
    private static final UUID AI_QA_LEAD = UUID.fromString(
        "76980000-0000-4000-8000-000000000017"
    );
    private static final UUID AI_GRANT = UUID.fromString(
        "76980000-0000-4000-8000-000000000018"
    );
    private static final Instant NOW = Instant.parse(
        "2026-09-06T05:00:00Z"
    );

    private final ObjectMapper mapper = new ObjectMapper()
        .findAndRegisterModules();
    private PushGoldenDatasetReleasePort releases;
    private PushGoldenDatasetPort datasets;
    private PushArtifactStorePort artifacts;
    private PushGoldenDatasetReleaseService service;

    @BeforeEach
    void setUp() {
        PushProjectScopeAuthorizer projects = mock(
            PushProjectScopeAuthorizer.class
        );
        PermissionDecisionService permissions = mock(
            PermissionDecisionService.class
        );
        releases = mock(PushGoldenDatasetReleasePort.class);
        datasets = mock(PushGoldenDatasetPort.class);
        artifacts = mock(PushArtifactStorePort.class);
        when(projects.requireProjectAccess(PROJECT)).thenReturn(Mono.just(
            new PushActor(ACTOR.toString(), Optional.of("qa-lead"), PushActor.TrustLevel.AUTHENTICATED)
        ));
        when(permissions.require(PUSH_QUALITY_GOLDEN_CURATE))
            .thenReturn(Mono.empty());
        when(permissions.require(PUSH_QUALITY_EVALUATOR_APPROVE))
            .thenReturn(Mono.empty());
        when(datasets.progress(PROJECT, PROGRAM)).thenReturn(Mono.just(
            new PushGoldenDatasetPort.Progress(
                PROJECT,
                PROGRAM,
                60,
                0,
                0,
                0,
                60,
                true,
                "COMPLETE",
                "COMPLETED",
                60,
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
            )
        ));
        service = new PushGoldenDatasetReleaseService(
            projects, permissions, artifacts, datasets, releases, mapper,
            Clock.fixed(NOW, ZoneOffset.UTC)
        );
    }

    @Test
    void materializesExactlyOneEvaluatorsVerifiedHeldOutRevision() {
        List<PushGoldenDatasetReleasePort.ReleaseSource> sources =
            new ArrayList<>();
        Map<UUID, NormalizedContent> contentById = new HashMap<>();
        for (int ordinal = 1; ordinal <= 120; ordinal++) {
            UUID sourceId = UUID.nameUUIDFromBytes(
                (GOLDEN_DATASET + ":release:" + ordinal).getBytes()
            );
            NormalizedContent content = new NormalizedContent(
                "Заголовок " + ordinal, "Независимый текст " + ordinal
            );
            contentById.put(sourceId, content);
            sources.add(source(
                sourceId, ordinal, content,
                ordinal <= 60 ? "PASS" : "FAIL"
            ));
        }
        when(releases.findContext(PROJECT, GOLDEN_DATASET))
            .thenReturn(Mono.just(context(
                "READY_TO_PUBLISH", 12, null, null, null, null
            )));
        when(releases.listReleaseSources(PROJECT, GOLDEN_DATASET))
            .thenReturn(Flux.fromIterable(sources));
        when(artifacts.readGoldenDatasetSource(
            eq(PROJECT), eq(GOLDEN_DATASET), any(), anyString()
        )).thenAnswer(call -> Mono.just(
            contentById.get(call.<UUID>getArgument(2))
        ));
        when(releases.materialize(any())).thenAnswer(call -> {
            PushGoldenDatasetReleasePort.MaterializeRelease command =
                call.getArgument(0);
            return Mono.just(new PushGoldenDatasetReleasePort
                .ReleaseCandidate(
                command.candidateId(), GOLDEN_DATASET, PROJECT,
                "TOV_MESSAGE_SPECIFICITY", ANCHOR,
                command.datasetId(), command.revisionId(),
                "MATERIALIZED", command.sources().size(),
                "a".repeat(64), "b".repeat(64), "c".repeat(64),
                13, NOW, false, command.authorityModel(),
                command.authorityManifestHash(), command.assuranceModel(),
                command.releaseExecutionReceiptId()
            ));
        });

        StepVerifier.create(service.materialize(
                PROJECT, GOLDEN_DATASET, 12,
                null, "per-dataset-materialize-key-0001", null
            ))
            .assertNext(candidate -> {
                assertThat(candidate.goldenDatasetId())
                    .isEqualTo(GOLDEN_DATASET);
                assertThat(candidate.evaluatorCode())
                    .isEqualTo("TOV_MESSAGE_SPECIFICITY");
                assertThat(candidate.itemCount()).isEqualTo(120);
                assertThat(candidate.status())
                    .isEqualTo("MATERIALIZED");
            })
            .verifyComplete();

        ArgumentCaptor<PushGoldenDatasetReleasePort.MaterializeRelease>
            command = ArgumentCaptor.forClass(
            PushGoldenDatasetReleasePort.MaterializeRelease.class
        );
        verify(releases).materialize(command.capture());
        assertThat(command.getValue().goldenDatasetId())
            .isEqualTo(GOLDEN_DATASET);
        assertThat(command.getValue().sources()).hasSize(120)
            .allSatisfy(value -> {
                assertThat(value.oracleSnapshot().toString())
                    .contains("TOV_MESSAGE_SPECIFICITY");
                assertThat(value.content())
                    .isEqualTo(contentById.get(value.id()));
            });
    }

    @Test
    void rejectsChangedDatasetArtifactBeforeWritingRelease() {
        List<PushGoldenDatasetReleasePort.ReleaseSource> sources =
            new ArrayList<>();
        Map<UUID, NormalizedContent> contentById = new HashMap<>();
        UUID changedSourceId = null;
        for (int ordinal = 1; ordinal <= 120; ordinal++) {
            UUID sourceId = UUID.nameUUIDFromBytes(
                (GOLDEN_DATASET + ":changed:" + ordinal).getBytes()
            );
            NormalizedContent original = new NormalizedContent(
                "Исходный заголовок " + ordinal,
                "Исходный текст " + ordinal
            );
            sources.add(source(sourceId, ordinal, original,
                ordinal <= 60 ? "PASS" : "FAIL"));
            contentById.put(sourceId, original);
            if (ordinal == 73) changedSourceId = sourceId;
        }
        contentById.put(changedSourceId, new NormalizedContent(
            "Подменённый заголовок", "Подменённый текст"
        ));
        when(releases.findContext(PROJECT, GOLDEN_DATASET))
            .thenReturn(Mono.just(context(
                "READY_TO_PUBLISH", 12, null, null, null, null
            )));
        when(releases.listReleaseSources(PROJECT, GOLDEN_DATASET))
            .thenReturn(Flux.fromIterable(sources));
        when(artifacts.readGoldenDatasetSource(
            eq(PROJECT), eq(GOLDEN_DATASET), any(), anyString()
        )).thenAnswer(call -> Mono.just(
            contentById.get(call.<UUID>getArgument(2))
        ));

        StepVerifier.create(service.materialize(
                PROJECT, GOLDEN_DATASET, 12,
                null, "per-dataset-materialize-key-0002", null
            ))
            .expectErrorSatisfies(error -> {
                assertThat(error).isInstanceOf(PushQualityFailure.class);
                assertThat(((PushQualityFailure) error).code()).isEqualTo(
                    "GOLDEN_DATASET_RELEASE_SOURCE_HASH_MISMATCH"
                );
            })
            .verify();

        verify(releases, never()).materialize(any());
    }

    @Test
    void materializesAiReleaseWithCuratorExecutionReceipt() {
        List<PushGoldenDatasetReleasePort.ReleaseSource> sources =
            new ArrayList<>();
        Map<UUID, NormalizedContent> contentById = new HashMap<>();
        for (int ordinal = 1; ordinal <= 120; ordinal++) {
            UUID sourceId = UUID.nameUUIDFromBytes(
                (GOLDEN_DATASET + ":ai-release:" + ordinal).getBytes()
            );
            NormalizedContent content = new NormalizedContent(
                "AI title " + ordinal, "AI held-out text " + ordinal
            );
            contentById.put(sourceId, content);
            sources.add(source(sourceId, ordinal, content,
                ordinal <= 60 ? "PASS" : "FAIL"));
        }
        when(releases.findContext(PROJECT, GOLDEN_DATASET))
            .thenReturn(Mono.just(aiContext(
                "READY_TO_PUBLISH", 12, null, null, null, null
            )));
        when(releases.listReleaseSources(PROJECT, GOLDEN_DATASET))
            .thenReturn(Flux.fromIterable(sources));
        when(artifacts.readGoldenDatasetSource(
            eq(PROJECT), eq(GOLDEN_DATASET), any(), anyString()
        )).thenAnswer(call -> Mono.just(
            contentById.get(call.<UUID>getArgument(2))
        ));
        when(releases.materialize(any())).thenAnswer(call -> {
            PushGoldenDatasetReleasePort.MaterializeRelease command =
                call.getArgument(0);
            return Mono.just(new PushGoldenDatasetReleasePort
                .ReleaseCandidate(
                command.candidateId(), GOLDEN_DATASET, PROJECT,
                "TOV_MESSAGE_SPECIFICITY", ANCHOR,
                command.datasetId(), command.revisionId(),
                "MATERIALIZED", command.sources().size(),
                "a".repeat(64), "b".repeat(64), "c".repeat(64),
                13, NOW, false, "AI_OPERATED", "9".repeat(64),
                "INDEPENDENT_CONTROL",
                command.releaseExecutionReceiptId()
            ));
        });
        var execution = aiExecution(
            "a".repeat(64), "MATERIALIZE_RELEASE"
        );

        StepVerifier.create(service.materialize(
                PROJECT, GOLDEN_DATASET, 12, execution,
                "ai-materialize-key-0001", null
            ))
            .assertNext(candidate -> {
                assertThat(candidate.authorityModel())
                    .isEqualTo("AI_OPERATED");
                assertThat(candidate.releaseExecutionReceiptId())
                    .isEqualTo(execution.receiptId());
            })
            .verifyComplete();

        ArgumentCaptor<PushGoldenDatasetReleasePort.MaterializeRelease>
            command = ArgumentCaptor.forClass(
            PushGoldenDatasetReleasePort.MaterializeRelease.class
        );
        verify(releases).materialize(command.capture());
        assertThat(command.getValue().authorityModel())
            .isEqualTo("AI_OPERATED");
        assertThat(command.getValue().assuranceModel())
            .isEqualTo("INDEPENDENT_CONTROL");
        assertThat(command.getValue().releaseExecutionReceiptId())
            .isEqualTo(execution.receiptId());
        assertThat(command.getValue().aiExecution()).isEqualTo(execution);
        assertThat(command.getValue().evaluatorCode())
            .isEqualTo("TOV_MESSAGE_SPECIFICITY");
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.NullAndEmptySource
    @org.junit.jupiter.params.provider.ValueSource(strings = {" ", "UNKNOWN"})
    void missingOrUnknownAuthorityNeverDefaultsToHuman(String value) {
        assertInvalidAuthorityField("authorityModel", value, "GOLDEN_DATASET_AUTHORITY_MODEL_INVALID");
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.NullAndEmptySource
    @org.junit.jupiter.params.provider.ValueSource(strings = {" ", "UNKNOWN"})
    void missingOrUnknownAssuranceNeverDefaultsToReview(String value) {
        assertInvalidAuthorityField("assuranceModel", value, "GOLDEN_DATASET_ASSURANCE_MODEL_INVALID");
    }

    private void assertInvalidAuthorityField(String field, String value, String code) {
        var json = mapper.valueToTree(context("READY_TO_PUBLISH", 12, null, null, null, null));
        ((com.fasterxml.jackson.databind.node.ObjectNode) json).put(field, value);
        var invalid = mapper.convertValue(json, PushGoldenDatasetReleasePort.ReleaseContext.class);
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> service.materialize(null, invalid,
                java.util.Collections.nCopies(120, (PushGoldenDatasetReleasePort.ReleaseSource) null),
                12, null, "test-key-hash", UUID.randomUUID()))
            .isInstanceOf(PushQualityFailure.class).hasMessage(code);
        verify(releases, never()).materialize(any());
        org.mockito.Mockito.verifyNoInteractions(artifacts);
    }

    private PushGoldenDatasetReleasePort.ReleaseContext context(
        String status,
        long revision,
        UUID candidateId,
        UUID datasetId,
        UUID revisionId,
        String releaseHash
    ) {
        return new PushGoldenDatasetReleasePort.ReleaseContext(
            GOLDEN_DATASET,
            PROGRAM,
            PROJECT,
            "TOV_MESSAGE_SPECIFICITY",
            ANCHOR,
            3,
            status,
            revision,
            120,
            "1".repeat(64),
            "2".repeat(64),
            "3".repeat(64),
            "CLEAN",
            UUID.randomUUID(),
            "4".repeat(64),
            "5".repeat(64),
            "6".repeat(64),
            candidateId,
            datasetId,
            revisionId,
            candidateId == null ? null : "7".repeat(64),
            candidateId == null ? null : "8".repeat(64),
            releaseHash,
            null,
            "HUMAN_INDEPENDENT",
            null,
            "HUMAN_REVIEW",
            null
        );
    }

    private PushGoldenDatasetReleasePort.ReleaseContext aiContext(
        String status,
        long revision,
        UUID candidateId,
        UUID datasetId,
        UUID revisionId,
        String releaseHash
    ) {
        return new PushGoldenDatasetReleasePort.ReleaseContext(
            GOLDEN_DATASET, PROGRAM, PROJECT,
            "TOV_MESSAGE_SPECIFICITY", ANCHOR, 3, status, revision, 120,
            "1".repeat(64), "2".repeat(64), "3".repeat(64), "CLEAN",
            UUID.randomUUID(), "4".repeat(64), "5".repeat(64),
            "6".repeat(64), candidateId, datasetId, revisionId,
            candidateId == null ? null : "7".repeat(64),
            candidateId == null ? null : "8".repeat(64), releaseHash,
            null, "AI_OPERATED", "9".repeat(64),
            "INDEPENDENT_CONTROL",
            candidateId == null ? null : UUID.randomUUID()
        );
    }

    private PushGoldenAiExecution aiExecution(
        String inputHash
    ) {
        return aiExecution(inputHash, "DECIDE_RELEASE");
    }

    private PushGoldenAiExecution aiExecution(
        String inputHash,
        String operation
    ) {
        return new PushGoldenAiExecution(
            UUID.randomUUID(), AI_GRANT,
            "trace-release-001:" + operation, inputHash,
            "RUNTIME_VERIFIED"
        );
    }

    private PushGoldenDatasetReleasePort.ReleaseSource source(
        UUID id,
        int ordinal,
        NormalizedContent content,
        String label
    ) {
        return new PushGoldenDatasetReleasePort.ReleaseSource(
            id, ordinal, "source-" + ordinal,
            "pushquality://projects/" + PROJECT + "/golden-datasets/"
                + GOLDEN_DATASET + "/source/" + id,
            PushContentFingerprints.normalizedContentHash(content),
            PushGoldenOverlapFingerprint.normalizedHash(content),
            mapper.valueToTree(List.of("BASE")),
            mapper.valueToTree(Map.of(
                "evaluatorCode", "TOV_MESSAGE_SPECIFICITY",
                "label", label
            )),
            Integer.toHexString(ordinal).repeat(64).substring(0, 64),
            label
        );
    }

}
