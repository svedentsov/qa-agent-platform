package com.svedentsov.qa.pushquality.evaluatorquality.application;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.iam.security.PermissionDecisionService;
import com.svedentsov.qa.pushquality.application.PushProjectScopeAuthorizer;
import com.svedentsov.qa.pushquality.application.PushQualityFailure;
import com.svedentsov.qa.pushquality.application.port.artifact.PushArtifactStorePort;
import com.svedentsov.qa.pushquality.application.port.identity.PushActor;
import com.svedentsov.qa.pushquality.domain.PushContentFingerprints;
import com.svedentsov.qa.pushquality.domain.PushIngestionContracts.NormalizedContent;
import com.svedentsov.qa.pushquality.infrastructure.ApacheCommonsPushCsvParser;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;

import static com.svedentsov.qa.iam.domain.IamPermissionCatalog
    .PUSH_QUALITY_EVALUATION_READ;
import static com.svedentsov.qa.iam.domain.IamPermissionCatalog
    .PUSH_QUALITY_GOLDEN_CURATE;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class PushGoldenHistoricalFactIsolationTest {

    private static final UUID PROJECT = UUID.fromString(
        "89300000-0000-4000-8000-000000000001"
    );
    private static final UUID DATASET = UUID.fromString(
        "89300000-0000-4000-8000-000000000002"
    );
    private static final UUID ACTOR = UUID.fromString(
        "89300000-0000-4000-8000-000000000003"
    );
    private static final UUID PROGRAM = UUID.fromString(
        "89300000-0000-4000-8000-000000000004"
    );
    private static final UUID HISTORICAL_SOURCE = UUID.fromString(
        "89300000-0000-4000-8000-000000000005"
    );
    private static final Instant CUTOFF = Instant.parse("2026-09-21T00:00:00Z");
    private static final Instant SOURCE_CREATED = Instant.parse(
        "2026-09-21T00:01:00Z"
    );

    private PushGoldenDatasetPort datasets;
    private PushArtifactStorePort artifacts;
    private PushGoldenDatasetCorpusService service;

    @BeforeEach
    void setUp() {
        PushProjectScopeAuthorizer projects = mock(
            PushProjectScopeAuthorizer.class
        );
        PermissionDecisionService permissions = mock(
            PermissionDecisionService.class
        );
        datasets = mock(PushGoldenDatasetPort.class);
        artifacts = mock(PushArtifactStorePort.class);
        PushGoldenIsolationEvidencePort evidence = mock(
            PushGoldenIsolationEvidencePort.class
        );

        when(projects.requireProjectAccess(PROJECT)).thenReturn(Mono.just(
            new PushActor(ACTOR.toString(), Optional.of("curator"), PushActor.TrustLevel.AUTHENTICATED)
        ));
        when(permissions.require(PUSH_QUALITY_GOLDEN_CURATE))
            .thenReturn(Mono.empty());
        when(permissions.require(PUSH_QUALITY_EVALUATION_READ))
            .thenReturn(Mono.empty());
        when(datasets.findStoredCorpusImport(any(), any(), any()))
            .thenReturn(Mono.empty());
        when(datasets.findFrozenInputBinding(PROJECT, DATASET))
            .thenReturn(Mono.just(inputBinding()));
        when(evidence.find(any(), any(), any())).thenReturn(Mono.empty());

        service = new PushGoldenDatasetCorpusService(
            projects, permissions, datasets, artifacts,
            new ApacheCommonsPushCsvParser(),
            new ObjectMapper().findAndRegisterModules(), evidence,
            Clock.fixed(SOURCE_CREATED, ZoneOffset.UTC)
        );
    }

    @Test
    void historicalHashFactRejectsExactOverlapWithoutReadingRetiredPayload() {
        NormalizedContent source = new NormalizedContent(
            "Independent title", "Independent body", null, null
        );
        when(datasets.findImportDataset(PROJECT, DATASET))
            .thenReturn(Mono.just(dataset()));
        when(datasets.listIsolationReferences(PROJECT, DATASET, CUTOFF))
            .thenReturn(Flux.just(historicalFact(source)));

        StepVerifier.create(service.importCorpus(
                PROJECT, DATASET, 1, SOURCE_CREATED, artifact(source),
                "historical-fact-isolation-key", null
            ))
            .expectErrorSatisfies(error -> {
                assertThat(error).isInstanceOf(PushQualityFailure.class);
                assertThat(((PushQualityFailure) error).code())
                    .isEqualTo("GOLDEN_DATASET_IMPORT_EXACT_OVERLAP");
            })
            .verify();

        verifyNoInteractions(artifacts);
        verify(datasets, never()).importCorpus(any());
    }

    private static PushGoldenDatasetPort.ImportDataset dataset() {
        return new PushGoldenDatasetPort.ImportDataset(
            DATASET, PROJECT, "TOV_HISTORICAL_FACT", "REGISTRY_FROZEN",
            CUTOFF, "a".repeat(64), 0, 1, 1, "UNKNOWN", 0,
            "UNKNOWN", null, 1
        );
    }

    private static PushGoldenDatasetPort.IsolationReference historicalFact(
        NormalizedContent source
    ) {
        return new PushGoldenDatasetPort.IsolationReference(
            "HISTORICAL_GOLDEN", "HISTORICAL_GOLDEN",
            "historical-golden:" + PROGRAM + ":source:" + HISTORICAL_SOURCE,
            PushContentFingerprints.normalizedContentHash(source),
            PushGoldenOverlapFingerprint.normalizedHash(source),
            null, null, PROGRAM, HISTORICAL_SOURCE, null, null
        );
    }

    private static PushGoldenDatasetCorpusService.ImportArtifact artifact(
        NormalizedContent source
    ) {
        String csv = "id,insight_title,insight_description,push_title,push_text\n"
            + "source,,," + source.title() + "," + source.description() + "\n";
        return new PushGoldenDatasetCorpusService.ImportArtifact(
            "source.csv", csv.getBytes(StandardCharsets.UTF_8)
        );
    }

    private static com.fasterxml.jackson.databind.JsonNode inputBinding() {
        var mapper = new ObjectMapper();
        var binding = mapper.createObjectNode();
        var inputs = binding.putObject("executionConfiguration")
            .putArray("inputs");
        inputs.addObject().put("source", "TITLE").put("required", true);
        inputs.addObject().put("source", "DESCRIPTION").put("required", true);
        inputs.addObject().put("source", "PROJECT_REFERENCE");
        return binding;
    }
}
