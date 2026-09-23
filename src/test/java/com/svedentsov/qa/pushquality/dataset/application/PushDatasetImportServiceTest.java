package com.svedentsov.qa.pushquality.dataset.application;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.svedentsov.qa.iam.security.PermissionDecisionService;
import com.svedentsov.qa.pushquality.application.PushEvaluationPorts.StoredArtifact;
import com.svedentsov.qa.pushquality.application.PushProjectScopeAuthorizer;
import com.svedentsov.qa.pushquality.application.PushQualityFailure;
import com.svedentsov.qa.pushquality.application.port.artifact.PushArtifactStorePort;
import com.svedentsov.qa.pushquality.application.port.evaluation.PushCsvParserPort;
import com.svedentsov.qa.pushquality.application.port.identity.PushActor;
import com.svedentsov.qa.pushquality.dataset.application.PushDatasetCsvV1Mapper.HeaderMapping;
import com.svedentsov.qa.pushquality.dataset.application.PushDatasetCsvV1Mapper.MappedRow;
import com.svedentsov.qa.pushquality.dataset.application.PushDatasetImportStagingPort.DatasetContext;
import com.svedentsov.qa.pushquality.dataset.application.PushDatasetImportStagingPort.ImportJob;
import com.svedentsov.qa.pushquality.dataset.application.PushDatasetItemCanonicalizationService.CanonicalItem;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetContracts.DatasetPurpose;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetContracts.DatasetStatus;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetSubjectContracts.VersionedSubjectSchema;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.CsvTokenRow;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.core.io.buffer.DefaultDataBufferFactory;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static com.svedentsov.qa.iam.domain.IamPermissionCatalog.PUSH_QUALITY_DATASET_CREATE;
import static com.svedentsov.qa.iam.domain.IamPermissionCatalog.PUSH_QUALITY_DATASET_READ;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class PushDatasetImportServiceTest {

    private static final String HASH = "0".repeat(64);
    private static final Instant NOW = Instant.parse("2026-09-23T06:00:00Z");

    private final ObjectMapper mapper = new ObjectMapper();

    @Test
    void stagesValidatedRowsSequentiallyWithoutWritingDatasetItemsOrRevisions() {
        UUID projectId = UUID.randomUUID();
        UUID datasetId = UUID.randomUUID();
        PushProjectScopeAuthorizer projects = mock(PushProjectScopeAuthorizer.class);
        PermissionDecisionService permissions = mock(PermissionDecisionService.class);
        PushDatasetImportStagingPort staging = mock(
            PushDatasetImportStagingPort.class
        );
        PushArtifactStorePort artifacts = mock(PushArtifactStorePort.class);
        PushCsvParserPort parser = mock(PushCsvParserPort.class);
        PushDatasetCsvV1Mapper csvMapper = mock(PushDatasetCsvV1Mapper.class);
        DatasetContext context = context(projectId, datasetId);
        HeaderMapping headers = new HeaderMapping(
            0,
            1,
            2,
            null,
            null,
            3,
            List.of("itemKey", "title", "body", "oracle")
        );
        CsvTokenRow token = new CsvTokenRow(
            1,
            headers.headers(),
            List.of("key-1", "Heading", "Body", "{}")
        );
        ArrayNode raw = mapper.createArrayNode()
            .add("key-1")
            .add("Heading")
            .add("Body")
            .add("{}");
        ObjectNode input = mapper.createObjectNode()
            .put("title", "Heading")
            .put("body", "Body");
        ObjectNode oracle = mapper.createObjectNode()
            .put("overallVerdict", "PASS");
        oracle.putArray("evaluatorExpectations");
        CanonicalItem canonical = new CanonicalItem(
            input,
            oracle,
            HASH,
            HASH
        );

        when(projects.requireProjectAccess(projectId)).thenReturn(Mono.just(
            new PushActor("tester", Optional.of("tester"), PushActor.TrustLevel.SERVER_INTERNAL)
        ));
        when(permissions.require(PUSH_QUALITY_DATASET_CREATE))
            .thenReturn(Mono.empty());
        when(staging.findDatasetContext(projectId, datasetId))
            .thenReturn(Mono.just(context));
        when(staging.createOrReplay(any())).thenReturn(Mono.just(
            new PushDatasetImportStagingPort.CreateOrReplay(
                importJob(
                    projectId,
                    datasetId,
                    UUID.randomUUID(),
                    "STAGING",
                    0,
                    0,
                    0,
                    null,
                    null
                ),
                true,
                true
            )
        ));
        when(artifacts.storeDatasetImportStagingSource(
            any(),
            any(),
            any(),
            any(byte[].class),
            any()
        )).thenReturn(Mono.just(new StoredArtifact("postgres", HASH, 1)));
        when(parser.tokenRows(any())).thenReturn(Flux.just(token));
        when(csvMapper.resolveHeaders(anyList())).thenReturn(headers);
        when(csvMapper.map(any(), any(), any())).thenReturn(Mono.just(
            new MappedRow(raw, "key-1", canonical, null, null)
        ));
        when(staging.stage(any())).thenReturn(Mono.empty());
        when(staging.invalidateDuplicateItemKeys(any(), any(), any()))
            .thenReturn(Mono.empty());
        when(staging.finishValidation(any(), any(), any(), any()))
            .thenAnswer(invocation -> Mono.just(new ImportJob(
                invocation.getArgument(2),
                projectId,
                datasetId,
                1,
                null,
                "READY_TO_COMMIT",
                1,
                HASH,
                1,
                1,
                0,
                null,
                null,
                NOW,
                NOW
            )));

        ImportJob result = service(
            projects,
            permissions,
            staging,
            artifacts,
            parser,
            csvMapper
        ).stage(
            projectId,
            datasetId,
            "\"push-dataset-1\"",
            "stage-key",
            Flux.just(DefaultDataBufferFactory.sharedInstance.wrap(
                "x".getBytes(StandardCharsets.UTF_8)
            ))
        ).block();

        assertThat(result).isNotNull();
        assertThat(result.status()).isEqualTo("READY_TO_COMMIT");
        ArgumentCaptor<PushDatasetImportStagingPort.StagedRow> staged =
            ArgumentCaptor.forClass(
                PushDatasetImportStagingPort.StagedRow.class
            );
        verify(staging).stage(staged.capture());
        assertThat(staged.getValue().validationStatus())
            .isEqualTo(PushDatasetImportStagingPort.ValidationStatus.VALID);
        verify(artifacts).storeDatasetImportStagingSource(
            any(),
            any(),
            any(),
            any(byte[].class),
            any()
        );
        verify(staging).finishValidation(any(), any(), any(), any());
    }

    @Test
    void writesAndReadsOnlySafeProtectedMetadataForInvalidRows() throws Exception {
        UUID projectId = UUID.randomUUID();
        UUID datasetId = UUID.randomUUID();
        PushProjectScopeAuthorizer projects = mock(PushProjectScopeAuthorizer.class);
        PermissionDecisionService permissions = mock(PermissionDecisionService.class);
        PushDatasetImportStagingPort staging = mock(
            PushDatasetImportStagingPort.class
        );
        PushArtifactStorePort artifacts = mock(PushArtifactStorePort.class);
        PushCsvParserPort parser = mock(PushCsvParserPort.class);
        PushDatasetCsvV1Mapper csvMapper = mock(PushDatasetCsvV1Mapper.class);
        DatasetContext context = context(projectId, datasetId);
        HeaderMapping headers = new HeaderMapping(
            0,
            1,
            2,
            null,
            null,
            3,
            List.of("itemKey", "title", "body", "oracle")
        );
        CsvTokenRow token = new CsvTokenRow(
            1,
            headers.headers(),
            List.of("key-1", "Heading", "Body", "{}")
        );
        ArrayNode raw = mapper.createArrayNode()
            .add("key-1")
            .add("Heading")
            .add("Body")
            .add("{}");
        MappedRow invalid = new MappedRow(
            raw,
            "key-1",
            null,
            "PUSH_DATASET_IMPORT_ORACLE_JSON_INVALID",
            "oracle"
        );
        ImportJob terminal = importJob(
            projectId,
            datasetId,
            UUID.randomUUID(),
            "FAILED",
            1,
            0,
            1,
            "PUSH_DATASET_IMPORT_ROW_VALIDATION_FAILED",
            null
        );
        ImportJob reported = importJob(
            projectId,
            datasetId,
            terminal.importJobId(),
            "FAILED",
            1,
            0,
            1,
            "PUSH_DATASET_IMPORT_ROW_VALIDATION_FAILED",
            "d".repeat(64)
        );
        PushDatasetImportStagingPort.FailureRow failure =
            new PushDatasetImportStagingPort.FailureRow(
                1,
                "PUSH_DATASET_IMPORT_ORACLE_JSON_INVALID",
                "oracle"
            );
        ArgumentCaptor<byte[]> report = ArgumentCaptor.forClass(byte[].class);

        when(projects.requireProjectAccess(projectId)).thenReturn(Mono.just(
            new PushActor("tester", Optional.of("tester"), PushActor.TrustLevel.SERVER_INTERNAL)
        ));
        when(permissions.require(PUSH_QUALITY_DATASET_CREATE))
            .thenReturn(Mono.empty());
        when(permissions.require(PUSH_QUALITY_DATASET_READ))
            .thenReturn(Mono.empty());
        when(staging.findDatasetContext(projectId, datasetId))
            .thenReturn(Mono.just(context));
        when(staging.createOrReplay(any())).thenReturn(Mono.just(
            new PushDatasetImportStagingPort.CreateOrReplay(
                importJob(
                    projectId,
                    datasetId,
                    UUID.randomUUID(),
                    "STAGING",
                    0,
                    0,
                    0,
                    null,
                    null
                ),
                true,
                true
            )
        ));
        when(artifacts.storeDatasetImportStagingSource(
            any(),
            any(),
            any(),
            any(byte[].class),
            any()
        )).thenReturn(Mono.just(new StoredArtifact("postgres", HASH, 1)));
        when(parser.tokenRows(any())).thenReturn(Flux.just(token));
        when(csvMapper.resolveHeaders(anyList())).thenReturn(headers);
        when(csvMapper.map(any(), any(), any())).thenReturn(Mono.just(invalid));
        when(staging.stage(any())).thenReturn(Mono.empty());
        when(staging.invalidateDuplicateItemKeys(any(), any(), any()))
            .thenReturn(Mono.empty());
        when(staging.finishValidation(any(), any(), any(), any()))
            .thenReturn(Mono.just(terminal));
        when(staging.listFailures(any(), any(), any(), anyInt(), anyInt()))
            .thenReturn(Flux.just(failure));
        when(artifacts.storeDatasetImportFailureReport(
            any(),
            any(),
            any(),
            report.capture(),
            any()
        )).thenReturn(Mono.just(new StoredArtifact("postgres", HASH, 1)));
        when(staging.findJob(any(), any(), any())).thenReturn(Mono.just(reported));
        when(artifacts.readDatasetImportFailureReport(any(), any(), any()))
            .thenAnswer(ignored -> Mono.just(report.getValue()));

        ImportJob staged = service(
            projects,
            permissions,
            staging,
            artifacts,
            parser,
            csvMapper
        ).stage(
            projectId,
            datasetId,
            "\"push-dataset-1\"",
            "stage-key",
            Flux.just(DefaultDataBufferFactory.sharedInstance.wrap(
                "x".getBytes(StandardCharsets.UTF_8)
            ))
        ).block();

        assertThat(staged).isEqualTo(reported);
        assertThat(report.getValue()).isNotEmpty();
        var safeReport = mapper.readTree(report.getValue());
        assertThat(safeReport.has("input")).isFalse();
        assertThat(safeReport.has("oracle")).isFalse();
        assertThat(safeReport.has("rawRecord")).isFalse();
        assertThat(safeReport.path("sampleFailures").get(0).has("failureCode"))
            .isTrue();
        ArgumentCaptor<PushDatasetImportStagingPort.StagedRow> stagedRow =
            ArgumentCaptor.forClass(
                PushDatasetImportStagingPort.StagedRow.class
            );
        verify(staging).stage(stagedRow.capture());
        assertThat(stagedRow.getValue().inputPayload()).isNull();
        assertThat(stagedRow.getValue().oraclePayload()).isNull();

        var protectedReport = service(
            projects,
            permissions,
            staging,
            artifacts,
            parser,
            csvMapper
        ).protectedReport(
            projectId,
            datasetId,
            terminal.importJobId(),
            0,
            100
        ).block();
        assertThat(protectedReport).isNotNull();
        assertThat(protectedReport.failures()).containsExactly(failure);
    }

    @Test
    void replaysAnExistingImportForTheSameIdempotencyFingerprint() {
        UUID projectId = UUID.randomUUID();
        UUID datasetId = UUID.randomUUID();
        PushProjectScopeAuthorizer projects = mock(PushProjectScopeAuthorizer.class);
        PermissionDecisionService permissions = mock(PermissionDecisionService.class);
        PushDatasetImportStagingPort staging = mock(
            PushDatasetImportStagingPort.class
        );
        PushArtifactStorePort artifacts = mock(PushArtifactStorePort.class);
        PushCsvParserPort parser = mock(PushCsvParserPort.class);
        PushDatasetCsvV1Mapper csvMapper = mock(PushDatasetCsvV1Mapper.class);
        ImportJob existing = importJob(
            projectId,
            datasetId,
            UUID.randomUUID(),
            "READY_TO_COMMIT",
            1,
            1,
            0,
            null,
            null
        );

        when(projects.requireProjectAccess(projectId)).thenReturn(Mono.just(
            new PushActor("tester", Optional.of("tester"), PushActor.TrustLevel.SERVER_INTERNAL)
        ));
        when(permissions.require(PUSH_QUALITY_DATASET_CREATE))
            .thenReturn(Mono.empty());
        when(staging.findDatasetContext(projectId, datasetId))
            .thenReturn(Mono.just(context(projectId, datasetId)));
        when(staging.createOrReplay(any())).thenReturn(Mono.just(
            new PushDatasetImportStagingPort.CreateOrReplay(
                existing,
                false,
                true
            )
        ));

        ImportJob result = service(
            projects,
            permissions,
            staging,
            artifacts,
            parser,
            csvMapper
        ).stage(
            projectId,
            datasetId,
            "\"push-dataset-1\"",
            "replay-key",
            Flux.just(DefaultDataBufferFactory.sharedInstance.wrap(
                "x".getBytes(StandardCharsets.UTF_8)
            ))
        ).block();

        assertThat(result).isEqualTo(existing);
        verify(artifacts, never()).storeDatasetImportStagingSource(
            any(),
            any(),
            any(),
            any(byte[].class),
            any()
        );
        verify(parser, never()).tokenRows(any());
        verify(csvMapper, never()).map(any(), any(), any());
    }

    @Test
    void rejectsAChangedPayloadForAnExistingIdempotencyKey() {
        UUID projectId = UUID.randomUUID();
        UUID datasetId = UUID.randomUUID();
        PushProjectScopeAuthorizer projects = mock(PushProjectScopeAuthorizer.class);
        PermissionDecisionService permissions = mock(PermissionDecisionService.class);
        PushDatasetImportStagingPort staging = mock(
            PushDatasetImportStagingPort.class
        );
        PushArtifactStorePort artifacts = mock(PushArtifactStorePort.class);
        PushCsvParserPort parser = mock(PushCsvParserPort.class);
        PushDatasetCsvV1Mapper csvMapper = mock(PushDatasetCsvV1Mapper.class);
        ImportJob existing = importJob(
            projectId,
            datasetId,
            UUID.randomUUID(),
            "READY_TO_COMMIT",
            1,
            1,
            0,
            null,
            null
        );

        when(projects.requireProjectAccess(projectId)).thenReturn(Mono.just(
            new PushActor("tester", Optional.of("tester"), PushActor.TrustLevel.SERVER_INTERNAL)
        ));
        when(permissions.require(PUSH_QUALITY_DATASET_CREATE))
            .thenReturn(Mono.empty());
        when(staging.findDatasetContext(projectId, datasetId))
            .thenReturn(Mono.just(context(projectId, datasetId)));
        when(staging.createOrReplay(any())).thenReturn(Mono.just(
            new PushDatasetImportStagingPort.CreateOrReplay(
                existing,
                false,
                false
            )
        ));

        StepVerifier.create(service(
            projects,
            permissions,
            staging,
            artifacts,
            parser,
            csvMapper
        ).stage(
            projectId,
            datasetId,
            "\"push-dataset-1\"",
            "replay-key",
            Flux.just(DefaultDataBufferFactory.sharedInstance.wrap(
                "changed".getBytes(StandardCharsets.UTF_8)
            ))
        )).expectErrorSatisfies(error -> {
            assertThat(error).isInstanceOf(PushQualityFailure.class);
            assertThat(((PushQualityFailure) error).code())
                .isEqualTo("PUSH_DATASET_IMPORT_IDEMPOTENCY_CONFLICT");
        }).verify();

        verify(artifacts, never()).storeDatasetImportStagingSource(
            any(),
            any(),
            any(),
            any(byte[].class),
            any()
        );
        verify(parser, never()).tokenRows(any());
    }

    private PushDatasetImportService service(
        PushProjectScopeAuthorizer projects,
        PermissionDecisionService permissions,
        PushDatasetImportStagingPort staging,
        PushArtifactStorePort artifacts,
        PushCsvParserPort parser,
        PushDatasetCsvV1Mapper csvMapper
    ) {
        return new PushDatasetImportService(
            projects,
            permissions,
            staging,
            artifacts,
            parser,
            csvMapper,
            mapper,
            Clock.fixed(NOW, ZoneOffset.UTC)
        );
    }

    private static DatasetContext context(UUID projectId, UUID datasetId) {
        VersionedSubjectSchema subject =
            new PushMessageEvaluatorDatasetSubjectAdapter().subjectSchema();
        return new DatasetContext(
            projectId,
            datasetId,
            1,
            DatasetPurpose.REGRESSION,
            DatasetStatus.ACTIVE,
            subject.subjectType(),
            subject.adapterVersion(),
            subject.inputSchema(),
            subject.expectedOutputSchema(),
            subject.oracleSchema(),
            subject.metricSet(),
            null
        );
    }

    private static ImportJob importJob(
        UUID projectId,
        UUID datasetId,
        UUID importJobId,
        String status,
        long stagedRowCount,
        long validRowCount,
        long invalidRowCount,
        String failureCode,
        String reportSha256
    ) {
        return new ImportJob(
            importJobId,
            projectId,
            datasetId,
            1,
            null,
            status,
            1,
            HASH,
            stagedRowCount,
            validRowCount,
            invalidRowCount,
            failureCode,
            reportSha256,
            NOW,
            NOW
        );
    }
}
