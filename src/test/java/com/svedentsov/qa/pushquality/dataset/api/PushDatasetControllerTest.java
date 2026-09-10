package com.svedentsov.qa.pushquality.dataset.api;

import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.svedentsov.qa.pushquality.api.PushQualityFailureApiMapper;
import com.svedentsov.qa.pushquality.dataset.application.PushDatasetImportCommitService;
import com.svedentsov.qa.pushquality.dataset.application.PushDatasetExportPort;
import com.svedentsov.qa.pushquality.dataset.application.PushDatasetExportPort.ExportFormat;
import com.svedentsov.qa.pushquality.dataset.application.PushDatasetExportPort.ExportStatus;
import com.svedentsov.qa.pushquality.dataset.application.PushDatasetExportPort.OracleProfile;
import com.svedentsov.qa.pushquality.dataset.application.PushDatasetExportService;
import com.svedentsov.qa.pushquality.dataset.application.PushDatasetImportService;
import com.svedentsov.qa.pushquality.dataset.application.PushDatasetImportStagingPort;
import com.svedentsov.qa.pushquality.dataset.application.PushDatasetCatalogService;
import com.svedentsov.qa.pushquality.dataset.application.PushDatasetReadService;
import com.svedentsov.qa.pushquality.dataset.application.PushDatasetReadyPublicationService;
import com.svedentsov.qa.pushquality.dataset.application.PushDatasetReviewCommandService;
import com.svedentsov.qa.pushquality.dataset.application.PushDatasetTemporalMutationService;
import com.svedentsov.qa.pushquality.dataset.application.PushDatasetTemporalReadPort;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetContracts.DatasetStatus;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetContracts.DatasetPurpose;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetCatalogContracts;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetItemsQuery;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetTemporalMutationContracts.CreateDataset;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetTemporalMutationContracts.DatasetCommandResult;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.reactive.server.WebTestClient;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class PushDatasetControllerTest {

    @Test
    void catalogHasNoStoreStrongEtagAndCanonicalLinks() {
        UUID projectId = UUID.randomUUID();
        UUID datasetId = UUID.randomUUID();
        PushDatasetReadService reads = mock(PushDatasetReadService.class);
        PushDatasetCatalogService catalogReads = mock(
            PushDatasetCatalogService.class
        );
        PushDatasetCapabilitiesService capabilities = mock(
            PushDatasetCapabilitiesService.class
        );
        when(catalogReads.list(projectId)).thenReturn(Mono.just(
            new PushDatasetCatalogContracts.Catalog(projectId, List.of(
                new PushDatasetCatalogContracts.Entry(
                    datasetId,
                    projectId,
                    "Dataset",
                    "",
                    DatasetPurpose.REGRESSION,
                    null,
                    null,
                    DatasetStatus.ACTIVE,
                    7,
                    0,
                    0,
                    Instant.parse("2026-09-23T00:00:00Z"),
                    Instant.parse("2026-09-23T00:00:00Z"),
                    null,
                    null
                )
            ), null)
        ));
        when(capabilities.capabilities(projectId)).thenReturn(Mono.just(
            new PushDatasetApiDtos.Capabilities(
                projectId,
                PushDatasetApiDtos.CONTRACT_VERSION,
                false,
                List.of()
            )
        ));

        StepVerifier.create(controller(
            reads, catalogReads, mockCommands(), capabilities
        ).catalog(projectId))
            .assertNext(response -> {
                assertThat(response.getHeaders().getETag()).isNotBlank();
                assertThat(response.getHeaders().getCacheControl()).contains("no-store");
                assertThat(response.getBody().datasets()).singleElement().satisfies(entry -> {
                    assertThat(entry.id()).isEqualTo(datasetId);
                    assertThat(entry.projectId()).isEqualTo(projectId);
                    assertThat(entry.targetEvaluatorCode()).isNull();
                    assertThat(entry.anchorEvaluatorVersionId()).isNull();
                });
            })
            .verifyComplete();
    }

    @Test
    void detailReturnsThePersistedHeldOutTargetIdentity() {
        UUID projectId = UUID.randomUUID();
        UUID datasetId = UUID.randomUUID();
        UUID anchorVersionId = UUID.randomUUID();
        PushDatasetTemporalReadPort.SchemaReference schema =
            new PushDatasetTemporalReadPort.SchemaReference(
                "schema", 1, "a".repeat(64)
            );
        PushDatasetTemporalReadPort.DatasetRevision descriptor =
            new PushDatasetTemporalReadPort.DatasetRevision(
                projectId,
                datasetId,
                UUID.randomUUID(),
                3,
                "held-out-dataset",
                "Held out",
                "",
                "HELD_OUT",
                "DRAFT",
                "ACTIVE",
                "PUSH_MESSAGE_EVALUATOR",
                1,
                schema,
                schema,
                schema,
                schema,
                JsonNodeFactory.instance.objectNode(),
                JsonNodeFactory.instance.objectNode(),
                JsonNodeFactory.instance.objectNode()
            );
        PushDatasetReadService reads = mock(PushDatasetReadService.class);
        when(reads.detail(projectId, datasetId, null)).thenReturn(Mono.just(
            new PushDatasetReadService.Detail(
                descriptor,
                false,
                new PushDatasetTemporalReadPort.DatasetIdentity(
                    "TOV_LETTER_YO", anchorVersionId
                )
            )
        ));
        PushDatasetCapabilitiesService capabilities = mock(
            PushDatasetCapabilitiesService.class
        );
        when(capabilities.capabilities(projectId)).thenReturn(Mono.just(
            new PushDatasetApiDtos.Capabilities(
                projectId,
                PushDatasetApiDtos.CONTRACT_VERSION,
                false,
                List.of()
            )
        ));

        client(controller(reads, mockCommands(), capabilities)).get()
            .uri(
                "/api/v1/projects/{projectId}/push-quality/datasets/{datasetId}",
                projectId,
                datasetId
            )
            .exchange()
            .expectStatus().isOk()
            .expectBody()
            .jsonPath("$.purpose").isEqualTo("HELD_OUT")
            .jsonPath("$.targetEvaluatorCode").isEqualTo("TOV_LETTER_YO")
            .jsonPath("$.anchorEvaluatorVersionId")
                .isEqualTo(anchorVersionId.toString());
    }

    @Test
    void canonicalCreateRouteReturns201LocationAndRevisionEtag() {
        UUID projectId = UUID.randomUUID();
        UUID datasetId = UUID.randomUUID();
        PushDatasetTemporalMutationService commands = mockCommands();
        when(commands.createDataset(eq(projectId), any(CreateDataset.class))).thenReturn(
            Mono.just(new DatasetCommandResult(
                datasetId,
                1,
                "\"push-dataset-1\"",
                DatasetStatus.ACTIVE
            ))
        );

        WebTestClient client = client(controller(
            mock(PushDatasetReadService.class),
            commands,
            mock(PushDatasetCapabilitiesService.class)
        ));
        client.post()
            .uri("/api/v1/projects/{projectId}/push-quality/datasets", projectId)
            .contentType(MediaType.APPLICATION_JSON)
            .bodyValue(Map.of("name", "Dataset", "purpose", "REGRESSION"))
            .exchange()
            .expectStatus().isCreated()
            .expectHeader().valueEquals("ETag", "\"push-dataset-1\"")
            .expectHeader().valueEquals(
                "Location",
                "/api/v1/projects/" + projectId + "/push-quality/datasets/" + datasetId
            )
            .expectBody()
            .jsonPath("$.datasetId").isEqualTo(datasetId.toString())
            .jsonPath("$.revision").isEqualTo(1);
    }

    @Test
    void retiredColonSuffixedMutationRouteIsNotMapped() {
        UUID projectId = UUID.randomUUID();

        client(controller(
            mock(PushDatasetReadService.class),
            mockCommands(),
            mock(PushDatasetCapabilitiesService.class)
        )).post()
            .uri("/api/v1/projects/{projectId}/push-quality/datasets:idempotent", projectId)
            .exchange()
            .expectStatus().isNotFound();
    }

    @Test
    void malformedItemQueryUsesTypedBadRequestBoundary() {
        UUID projectId = UUID.randomUUID();
        UUID datasetId = UUID.randomUUID();

        client(controller(
            mock(PushDatasetReadService.class),
            mockCommands(),
            mock(PushDatasetCapabilitiesService.class)
        )).get()
            .uri(
                "/api/v1/projects/{projectId}/push-quality/datasets/{datasetId}/items"
                    + "?unsupported=value",
                projectId,
                datasetId
            )
            .exchange()
            .expectStatus().isBadRequest();
    }

    @Test
    void canonicalStagingRouteReturnsCreatedJobWithoutACompatibilityPath() {
        UUID projectId = UUID.randomUUID();
        UUID datasetId = UUID.randomUUID();
        UUID importJobId = UUID.randomUUID();
        PushDatasetImportService imports = mock(PushDatasetImportService.class);
        PushDatasetImportStagingPort.ImportJob job = importJob(
            projectId,
            datasetId,
            importJobId,
            "READY_TO_COMMIT",
            1,
            0,
            null,
            null
        );
        when(imports.stage(
            eq(projectId),
            eq(datasetId),
            eq("\"push-dataset-4\""),
            eq("stage-key"),
            any()
        )).thenReturn(Mono.just(job));

        client(controller(
            mock(PushDatasetReadService.class),
            mock(PushDatasetCatalogService.class),
            mockCommands(),
            mock(PushDatasetCapabilitiesService.class),
            imports
        )).post()
            .uri(
                "/api/v1/projects/{projectId}/push-quality/datasets/{datasetId}/imports",
                projectId,
                datasetId
            )
            .contentType(MediaType.valueOf("text/csv"))
            .header("If-Match", "\"push-dataset-4\"")
            .header("Idempotency-Key", "stage-key")
            .bodyValue("header\nvalue\n")
            .exchange()
            .expectStatus().isCreated()
            .expectHeader().valueEquals("ETag", "\"push-dataset-4\"")
            .expectHeader().valueEquals(
                "Location",
                "/api/v1/projects/" + projectId + "/push-quality/datasets/"
                    + datasetId + "/imports/" + importJobId
            )
            .expectBody()
            .jsonPath("$.importJobId").isEqualTo(importJobId.toString())
            .jsonPath("$.status").isEqualTo("READY_TO_COMMIT")
            .jsonPath("$.links.report").isEqualTo(
                "/api/v1/projects/" + projectId + "/push-quality/datasets/"
                    + datasetId + "/imports/" + importJobId + "/report"
            );
    }

    @Test
    void canonicalExportRouteReturnsPayloadFreeAcceptedJob() {
        UUID projectId = UUID.randomUUID();
        UUID datasetId = UUID.randomUUID();
        UUID exportJobId = UUID.randomUUID();
        PushDatasetExportService exports = mock(PushDatasetExportService.class);
        PushDatasetExportPort.ExportJob job = exportJob(
            projectId,
            datasetId,
            exportJobId
        );
        when(exports.request(
            eq(projectId),
            eq(datasetId),
            any(PushDatasetItemsQuery.class),
            eq(ExportFormat.JSON),
            eq(OracleProfile.REDACTED),
            eq("export-key")
        )).thenReturn(Mono.just(
            new PushDatasetExportService.RequestedExport(job, true)
        ));

        client(controller(
            mock(PushDatasetReadService.class),
            mockCommands(),
            mock(PushDatasetCapabilitiesService.class),
            mock(PushDatasetImportService.class),
            mock(PushDatasetImportCommitService.class),
            exports
        )).post()
            .uri(
                "/api/v1/projects/{projectId}/push-quality/datasets/{datasetId}"
                    + "/exports?format=JSON&revision=4",
                projectId,
                datasetId
            )
            .header("Idempotency-Key", "export-key")
            .exchange()
            .expectStatus().isAccepted()
            .expectHeader().valueEquals("Cache-Control", "no-store")
            .expectHeader().valueEquals(
                "Location",
                "/api/v1/projects/" + projectId + "/push-quality/datasets/"
                    + datasetId + "/exports/" + exportJobId
            )
            .expectBody()
            .jsonPath("$.exportJobId").isEqualTo(exportJobId.toString())
            .jsonPath("$.format").isEqualTo("JSON")
            .jsonPath("$.oracleProfile").isEqualTo("REDACTED")
            .jsonPath("$.querySpec").doesNotExist()
            .jsonPath("$.payload").doesNotExist()
            .jsonPath("$.oracle").doesNotExist();

        verify(exports).request(
            eq(projectId),
            eq(datasetId),
            any(PushDatasetItemsQuery.class),
            eq(ExportFormat.JSON),
            eq(OracleProfile.REDACTED),
            eq("export-key")
        );
    }

    @Test
    void protectedReportRouteProjectsOnlySafeFailureMetadata() {
        UUID projectId = UUID.randomUUID();
        UUID datasetId = UUID.randomUUID();
        UUID importJobId = UUID.randomUUID();
        PushDatasetImportService imports = mock(PushDatasetImportService.class);
        PushDatasetImportStagingPort.ImportJob job = importJob(
            projectId,
            datasetId,
            importJobId,
            "FAILED",
            0,
            1,
            "PUSH_DATASET_IMPORT_ROW_VALIDATION_FAILED",
            "b".repeat(64)
        );
        when(imports.protectedReport(
            projectId,
            datasetId,
            importJobId,
            0,
            100
        )).thenReturn(Mono.just(new PushDatasetImportService.ProtectedReport(
            job,
            List.of(new PushDatasetImportStagingPort.FailureRow(
                1,
                "PUSH_DATASET_IMPORT_ORACLE_JSON_INVALID",
                "oracle[0]"
            )),
            1
        )));

        client(controller(
            mock(PushDatasetReadService.class),
            mock(PushDatasetCatalogService.class),
            mockCommands(),
            mock(PushDatasetCapabilitiesService.class),
            imports
        )).get()
            .uri(
                "/api/v1/projects/{projectId}/push-quality/datasets/{datasetId}"
                    + "/imports/{importJobId}/report",
                projectId,
                datasetId,
                importJobId
            )
            .exchange()
            .expectStatus().isOk()
            .expectHeader().valueEquals("ETag", "\"push-dataset-4\"")
            .expectBody()
            .jsonPath("$.importJobId").isEqualTo(importJobId.toString())
            .jsonPath("$.reportSha256").isEqualTo("b".repeat(64))
            .jsonPath("$.failures[0].sourceRowNumber").isEqualTo(1)
            .jsonPath("$.failures[0].failureCode")
                .isEqualTo("PUSH_DATASET_IMPORT_ORACLE_JSON_INVALID")
            .jsonPath("$.failures[0].failurePath").isEqualTo("oracle[0]")
            .jsonPath("$.failures[0].input").doesNotExist()
            .jsonPath("$.failures[0].oracle").doesNotExist();
    }

    @Test
    void canonicalCommitRouteReturnsTerminalReceiptWithSuccessorEtag() {
        UUID projectId = UUID.randomUUID();
        UUID datasetId = UUID.randomUUID();
        UUID importJobId = UUID.randomUUID();
        PushDatasetImportCommitService commits = mock(
            PushDatasetImportCommitService.class
        );
        PushDatasetImportStagingPort.ImportJob completed = importJob(
            projectId,
            datasetId,
            importJobId,
            "COMPLETED",
            2,
            0,
            null,
            null,
            5L
        );
        when(commits.commit(
            projectId,
            datasetId,
            importJobId,
            "\"push-dataset-4\""
        )).thenReturn(Mono.just(completed));

        client(controller(
            mock(PushDatasetReadService.class),
            mockCommands(),
            mock(PushDatasetCapabilitiesService.class),
            mock(PushDatasetImportService.class),
            commits
        )).post()
            .uri(
                "/api/v1/projects/{projectId}/push-quality/datasets/{datasetId}"
                    + "/imports/{importJobId}/commit",
                projectId,
                datasetId,
                importJobId
            )
            .header("If-Match", "\"push-dataset-4\"")
            .exchange()
            .expectStatus().isOk()
            .expectHeader().valueEquals("ETag", "\"push-dataset-5\"")
            .expectHeader().valueEquals("Cache-Control", "no-store")
            .expectBody()
            .jsonPath("$.importJobId").isEqualTo(importJobId.toString())
            .jsonPath("$.status").isEqualTo("COMPLETED")
            .jsonPath("$.committedRevision").isEqualTo(5)
            .jsonPath("$.links.commit").isEqualTo(
                "/api/v1/projects/" + projectId + "/push-quality/datasets/"
                    + datasetId + "/imports/" + importJobId + "/commit"
            );
    }

    private static PushDatasetController controller(
        PushDatasetReadService reads,
        PushDatasetTemporalMutationService commands,
        PushDatasetCapabilitiesService capabilities
    ) {
        return controller(
            reads,
            mock(PushDatasetCatalogService.class),
            commands,
            capabilities,
            mock(PushDatasetImportService.class)
        );
    }

    private static PushDatasetController controller(
        PushDatasetReadService reads,
        PushDatasetCatalogService catalogReads,
        PushDatasetTemporalMutationService commands,
        PushDatasetCapabilitiesService capabilities
    ) {
        return controller(
            reads,
            catalogReads,
            commands,
            capabilities,
            mock(PushDatasetImportService.class)
        );
    }

    private static PushDatasetController controller(
        PushDatasetReadService reads,
        PushDatasetCatalogService catalogReads,
        PushDatasetTemporalMutationService commands,
        PushDatasetCapabilitiesService capabilities,
        PushDatasetImportService imports
    ) {
        return controller(
            reads,
            catalogReads,
            commands,
            capabilities,
            imports,
            mock(PushDatasetImportCommitService.class),
            mock(PushDatasetExportService.class)
        );
    }

    private static PushDatasetController controller(
        PushDatasetReadService reads,
        PushDatasetTemporalMutationService commands,
        PushDatasetCapabilitiesService capabilities,
        PushDatasetImportService imports,
        PushDatasetImportCommitService commits
    ) {
        return controller(
            reads,
            mock(PushDatasetCatalogService.class),
            commands,
            capabilities,
            imports,
            commits,
            mock(PushDatasetExportService.class)
        );
    }

    private static PushDatasetController controller(
        PushDatasetReadService reads,
        PushDatasetTemporalMutationService commands,
        PushDatasetCapabilitiesService capabilities,
        PushDatasetImportService imports,
        PushDatasetImportCommitService commits,
        PushDatasetExportService exports
    ) {
        return controller(
            reads,
            mock(PushDatasetCatalogService.class),
            commands,
            capabilities,
            imports,
            commits,
            exports
        );
    }

    private static PushDatasetController controller(
        PushDatasetReadService reads,
        PushDatasetCatalogService catalogReads,
        PushDatasetTemporalMutationService commands,
        PushDatasetCapabilitiesService capabilities,
        PushDatasetImportService imports,
        PushDatasetImportCommitService commits,
        PushDatasetExportService exports
    ) {
        return new PushDatasetController(
            reads,
            catalogReads,
            commands,
            mock(PushDatasetReviewCommandService.class),
            mock(PushDatasetReadyPublicationService.class),
            capabilities,
            imports,
            commits,
            exports
        );
    }

    private static PushDatasetImportStagingPort.ImportJob importJob(
        UUID projectId,
        UUID datasetId,
        UUID importJobId,
        String status,
        long validRows,
        long invalidRows,
        String failureCode,
        String reportSha256
    ) {
        return importJob(
            projectId,
            datasetId,
            importJobId,
            status,
            validRows,
            invalidRows,
            failureCode,
            reportSha256,
            null
        );
    }

    private static PushDatasetExportPort.ExportJob exportJob(
        UUID projectId,
        UUID datasetId,
        UUID exportJobId
    ) {
        Instant createdAt = Instant.parse("2026-09-23T00:00:00Z");
        return new PushDatasetExportPort.ExportJob(
            exportJobId,
            projectId,
            datasetId,
            4,
            ExportFormat.JSON,
            OracleProfile.REDACTED,
            "c".repeat(64),
            JsonNodeFactory.instance.objectNode(),
            PushDatasetExportService.EXPORT_CONTRACT_VERSION,
            ExportStatus.PENDING,
            null,
            null,
            null,
            null,
            null,
            createdAt,
            null,
            createdAt.plusSeconds(86_400),
            new PushDatasetExportPort.WorkerAuthorization(
                new com.svedentsov.qa.iam.security.BackgroundAuthorizationSnapshot(
                    UUID.randomUUID(), "test-stamp", "PUSH_QUALITY_DATASET_READ",
                    com.svedentsov.qa.iam.security.AuthorizationResourceScope.project(projectId.toString()),
                    createdAt
                ), null
            )
        );
    }

    private static PushDatasetImportStagingPort.ImportJob importJob(
        UUID projectId,
        UUID datasetId,
        UUID importJobId,
        String status,
        long validRows,
        long invalidRows,
        String failureCode,
        String reportSha256,
        Long committedRevision
    ) {
        return new PushDatasetImportStagingPort.ImportJob(
            importJobId,
            projectId,
            datasetId,
            4,
            committedRevision,
            status,
            12,
            "a".repeat(64),
            validRows + invalidRows,
            validRows,
            invalidRows,
            failureCode,
            reportSha256,
            Instant.parse("2026-09-23T00:00:00Z"),
            Instant.parse("2026-09-23T00:00:01Z")
        );
    }

    private static PushDatasetTemporalMutationService mockCommands() {
        return mock(PushDatasetTemporalMutationService.class);
    }

    private static WebTestClient client(PushDatasetController controller) {
        return WebTestClient.bindToController(controller)
            .webFilter(new PushQualityFailureApiMapper())
            .build();
    }
}
