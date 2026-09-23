package com.svedentsov.qa.pushquality.dataset.application;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.svedentsov.qa.iam.security.BackgroundAuthorizationService;
import com.svedentsov.qa.iam.security.BackgroundAuthorizationSnapshot;
import com.svedentsov.qa.iam.security.PermissionDecisionService;
import com.svedentsov.qa.pushquality.application.PushCsvSpreadsheetSanitizer;
import com.svedentsov.qa.pushquality.application.PushEvaluationPorts.StoredArtifact;
import com.svedentsov.qa.pushquality.application.PushProjectScopeAuthorizer;
import com.svedentsov.qa.pushquality.application.PushWorkerLeaseMetricsPort.QueueSnapshot;
import com.svedentsov.qa.pushquality.application.port.artifact.PushArtifactStorePort;
import com.svedentsov.qa.pushquality.application.port.identity.PushActor;
import com.svedentsov.qa.pushquality.dataset.application.PushDatasetExportPort.ExportFormat;
import com.svedentsov.qa.pushquality.dataset.application.PushDatasetExportPort.ExportJob;
import com.svedentsov.qa.pushquality.dataset.application.PushDatasetExportPort.ExportStatus;
import com.svedentsov.qa.pushquality.dataset.application.PushDatasetExportPort.OracleProfile;
import com.svedentsov.qa.pushquality.dataset.application.PushDatasetTemporalReadPort.DatasetRevision;
import com.svedentsov.qa.pushquality.dataset.application.PushDatasetTemporalReadPort.ItemRevision;
import com.svedentsov.qa.pushquality.dataset.application.PushDatasetTemporalReadPort.SchemaReference;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetContracts.LabelStatus;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetItemsQuery;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetItemsQuery.OffsetPage;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class PushDatasetExportServiceTest {

    private static final UUID PROJECT_ID = UUID.fromString(
        "24000000-0000-4000-8000-000000000001"
    );
    private static final UUID DATASET_ID = UUID.fromString(
        "24000000-0000-4000-8000-000000000002"
    );
    private static final long REVISION = 7L;
    private static final Instant NOW = Instant.parse("2026-09-23T08:00:00Z");

    private final ObjectMapper mapper = new ObjectMapper().findAndRegisterModules();
    private final PushProjectScopeAuthorizer projects = mock(
        PushProjectScopeAuthorizer.class
    );
    private final PermissionDecisionService permissions = mock(
        PermissionDecisionService.class
    );
    private final PushDatasetTemporalReadPort reads = mock(
        PushDatasetTemporalReadPort.class
    );
    private final PushArtifactStorePort artifacts = mock(
        PushArtifactStorePort.class
    );
    private final RecordingExports exports = new RecordingExports();
    private final BackgroundAuthorizationService backgroundAuthorizations = mock(
        BackgroundAuthorizationService.class
    );
    private final Map<UUID, byte[]> payloads = new HashMap<>();
    private PushDatasetExportService service;

    @BeforeEach
    void setUp() {
        when(projects.requireProjectAccess(PROJECT_ID)).thenReturn(Mono.just(
            new PushActor("exporter", Optional.of("exporter"), PushActor.TrustLevel.SERVER_INTERNAL)
        ));
        when(permissions.require(any())).thenReturn(Mono.empty());
        when(backgroundAuthorizations.capture(any(), any())).thenAnswer(invocation ->
            Mono.just(new BackgroundAuthorizationSnapshot(
                PROJECT_ID, "test-stamp", invocation.getArgument(0),
                invocation.getArgument(1), NOW
            ))
        );
        when(reads.findLatest(PROJECT_ID, DATASET_ID)).thenReturn(
            Mono.just(descriptor())
        );
        when(artifacts.storeDatasetExportArtifact(
            eq(PROJECT_ID),
            eq(DATASET_ID),
            any(),
            any(),
            any()
        )).thenAnswer(invocation -> {
            UUID exportJobId = invocation.getArgument(2);
            byte[] payload = invocation.getArgument(3);
            byte[] stored = payload.clone();
            payloads.put(exportJobId, stored);
            return Mono.just(new StoredArtifact(
                "pushquality://test/" + exportJobId,
                sha256(stored),
                stored.length
            ));
        });
        when(artifacts.readDatasetExportArtifact(
            eq(PROJECT_ID),
            eq(DATASET_ID),
            any()
        )).thenAnswer(invocation -> {
            byte[] payload = payloads.get(invocation.getArgument(2));
            return payload == null
                ? Mono.error(new IllegalStateException("missing artifact"))
                : Mono.just(payload.clone());
        });
        service = new PushDatasetExportService(
            projects,
            permissions,
            backgroundAuthorizations,
            reads,
            exports,
            artifacts,
            new PushCsvSpreadsheetSanitizer(),
            mapper,
            Clock.fixed(NOW, ZoneOffset.UTC)
        );
    }

    @Test
    void exportsTheCompleteCanonicalSelectionInStableTraversalOrder() {
        List<ItemRevision> rows = List.of(
            row("item-a"),
            row("item-b"),
            row("item-c")
        );
        stubSelection(rows);

        StepVerifier.create(service.request(
            PROJECT_ID,
            DATASET_ID,
            PushDatasetItemsQuery.defaults(PROJECT_ID, DATASET_ID),
            ExportFormat.JSON,
            OracleProfile.REDACTED,
            "exact-query"
        )).assertNext(result -> {
            assertThat(result.newlyCreated()).isTrue();
            assertThat(result.job().status()).isEqualTo(ExportStatus.COMPLETED);
            assertThat(result.job().exportedRowCount()).isEqualTo(rows.size());
            var envelope = read(payloads.get(result.job().exportJobId()));
            assertThat(envelope.path("manifest").path("resolvedRevision").asLong())
                .isEqualTo(REVISION);
            assertThat(envelope.path("manifest").path("queryFingerprint").asText())
                .isEqualTo(result.job().queryFingerprint());
            List<String> exportedItemIds = new ArrayList<>();
            envelope.path("items").forEach(item -> exportedItemIds.add(
                item.path("itemId").asText()
            ));
            assertThat(exportedItemIds).containsExactlyElementsOf(rows.stream()
                .map(row -> row.itemId().toString())
                .toList());
        }).verifyComplete();
    }

    @Test
    void redactedExportHasNoOracleOrDerivedLabelSideChannels() {
        List<ItemRevision> rows = List.of(row("safe-key"));
        stubSelection(rows);

        StepVerifier.create(service.request(
            PROJECT_ID,
            DATASET_ID,
            PushDatasetItemsQuery.defaults(PROJECT_ID, DATASET_ID),
            ExportFormat.JSON,
            OracleProfile.REDACTED,
            "redacted"
        )).assertNext(result -> {
            var item = read(payloads.get(result.job().exportJobId()))
                .path("items")
                .get(0);
            assertThat(item.has("oracle")).isFalse();
            assertThat(item.has("labelStatus")).isFalse();
            assertThat(item.has("reviewState")).isFalse();
            assertThat(item.has("adjudicationState")).isFalse();
        }).verifyComplete();
    }

    @Test
    void privilegedJsonCarriesVersionedEnvelopeAndSafeManifest() {
        List<ItemRevision> rows = List.of(row("safe-key"));
        stubSelection(rows);

        StepVerifier.create(service.request(
            PROJECT_ID,
            DATASET_ID,
            PushDatasetItemsQuery.defaults(PROJECT_ID, DATASET_ID),
            ExportFormat.JSON,
            OracleProfile.PRIVILEGED,
            "privileged"
        )).assertNext(result -> {
            var envelope = read(payloads.get(result.job().exportJobId()));
            assertThat(envelope.path("contractVersion").asText())
                .isEqualTo(PushDatasetExportService.EXPORT_CONTRACT_VERSION);
            assertThat(envelope.path("manifest").path("oracleProfile").asText())
                .isEqualTo("PRIVILEGED");
            assertThat(envelope.path("items").get(0).has("oracle")).isTrue();
            assertThat(result.job().manifestSha256()).matches("[0-9a-f]{64}");
        }).verifyComplete();
    }

    @Test
    void csvNeutralizesFormulaLikeCells() {
        List<ItemRevision> rows = List.of(row("=formula"));
        stubSelection(rows);

        StepVerifier.create(service.request(
            PROJECT_ID,
            DATASET_ID,
            PushDatasetItemsQuery.defaults(PROJECT_ID, DATASET_ID),
            ExportFormat.CSV,
            OracleProfile.REDACTED,
            "spreadsheet"
        )).assertNext(result -> {
            String csv = new String(
                payloads.get(result.job().exportJobId()),
                StandardCharsets.UTF_8
            );
            assertThat(csv).contains("'=formula");
        }).verifyComplete();
    }

    @Test
    void rejectsRedactedQueriesThatWouldExposeDerivedOracleLabels() {
        PushDatasetItemsQuery query = new PushDatasetItemsQuery(
            PROJECT_ID,
            DATASET_ID,
            null,
            null,
            Set.of(),
            Set.of(LabelStatus.LABELED),
            Set.of(),
            Set.of(),
            Set.of(),
            Set.of(),
            null,
            null,
            PushDatasetItemsQuery.SortField.UPDATED_AT,
            PushDatasetItemsQuery.SortDirection.DESC,
            new OffsetPage(0, 25),
            PushDatasetItemsQuery.Selection.matching()
        );

        StepVerifier.create(service.request(
            PROJECT_ID,
            DATASET_ID,
            query,
            ExportFormat.JSON,
            OracleProfile.REDACTED,
            "redacted-side-channel"
        )).expectErrorMatches(error -> error.getMessage().contains(
            "PUSH_DATASET_EXPORT_REDACTED_QUERY_FORBIDDEN"
        )).verify();

        verify(reads, never()).findLatest(PROJECT_ID, DATASET_ID);
        verify(reads, never()).countItems(any(), anyLong(), anyBoolean());
    }

    @Test
    void queuesLargeSelectionWithoutMaterializingOrStoringAnArtifact() {
        when(reads.countItems(any(), eq(REVISION), anyBoolean()))
            .thenReturn(Mono.just(
                (long) PushDatasetExportService.SYNCHRONOUS_ROW_THRESHOLD + 1
            ));

        StepVerifier.create(service.request(
            PROJECT_ID,
            DATASET_ID,
            PushDatasetItemsQuery.defaults(PROJECT_ID, DATASET_ID),
            ExportFormat.JSON,
            OracleProfile.REDACTED,
            "async-threshold"
        )).assertNext(result -> {
            assertThat(result.job().status()).isEqualTo(ExportStatus.PENDING);
            assertThat(result.job().exportedRowCount()).isNull();
        }).verifyComplete();

        verify(reads, never()).listItems(any(), anyLong(), anyBoolean());
        verify(artifacts, never()).storeDatasetExportArtifact(
            any(), any(), any(), any(), any()
        );
    }

    @Test
    void protectedDownloadReauthorizesAndRejectsExpiredArtifacts() {
        ExportJob completed = exports.completed(
            ExportFormat.JSON,
            OracleProfile.PRIVILEGED,
            NOW.minusSeconds(1)
        );
        byte[] payload = "{}".getBytes(StandardCharsets.UTF_8);
        payloads.put(completed.exportJobId(), payload);
        exports.put(exports.withArtifact(
            completed,
            sha256(payload),
            payload.length
        ));

        StepVerifier.create(service.download(
            PROJECT_ID,
            DATASET_ID,
            completed.exportJobId()
        )).expectErrorMatches(error -> error.getMessage().contains(
            "PUSH_DATASET_EXPORT_EXPIRED"
        )).verify();

        verify(projects).requireProjectAccess(PROJECT_ID);
        verify(permissions).require(
            com.svedentsov.qa.iam.domain.IamPermissionCatalog.PUSH_QUALITY_DATASET_READ
        );
        verify(permissions).require(
            com.svedentsov.qa.iam.domain.IamPermissionCatalog.PUSH_QUALITY_ORACLE_READ
        );
        verify(artifacts, never()).readDatasetExportArtifact(
            any(), any(), any()
        );
    }

    private void stubSelection(List<ItemRevision> rows) {
        when(reads.countItems(any(), eq(REVISION), anyBoolean()))
            .thenReturn(Mono.just((long) rows.size()));
        when(reads.listItems(any(), eq(REVISION), anyBoolean()))
            .thenAnswer(invocation -> {
                PushDatasetItemsQuery query = invocation.getArgument(0);
                OffsetPage page = (OffsetPage) query.pagination();
                int from = page.page() * page.pageSize();
                int to = Math.min(
                    rows.size(),
                    from + page.pageSize() + 1
                );
                return from >= rows.size()
                    ? Flux.empty()
                    : Flux.fromIterable(rows.subList(from, to));
            });
    }

    private DatasetRevision descriptor() {
        SchemaReference schema = new SchemaReference(
            "push-schema",
            1,
            "a".repeat(64)
        );
        return new DatasetRevision(
            PROJECT_ID,
            DATASET_ID,
            UUID.randomUUID(),
            REVISION,
            "dataset-key",
            "Dataset",
            "",
            "HELD_OUT",
            "DRAFT",
            "ACTIVE",
            "PUSH_MESSAGE",
            1,
            schema,
            schema,
            schema,
            schema,
            mapper.createObjectNode(),
            mapper.createObjectNode(),
            mapper.createObjectNode()
        );
    }

    private ItemRevision row(String itemKey) {
        ObjectNode input = mapper.createObjectNode()
            .put("title", "title")
            .put("body", "body");
        ObjectNode oracle = mapper.createObjectNode()
            .put("overallVerdict", "PASS");
        oracle.putArray("evaluatorExpectations");
        ObjectNode metadata = mapper.createObjectNode();
        metadata.putArray("slices").add("slice-a");
        return new ItemRevision(
            UUID.randomUUID(),
            UUID.randomUUID(),
            REVISION,
            itemKey,
            input,
            oracle,
            metadata,
            "LABELED",
            "APPROVED",
            "NOT_REQUIRED",
            "ACTIVE",
            "MANUAL",
            NOW,
            "b".repeat(64),
            "c".repeat(64)
        );
    }

    private com.fasterxml.jackson.databind.JsonNode read(byte[] payload) {
        try {
            return mapper.readTree(payload);
        } catch (Exception error) {
            throw new AssertionError(error);
        }
    }

    private static String sha256(byte[] value) {
        try {
            return java.util.HexFormat.of().formatHex(
                MessageDigest.getInstance("SHA-256").digest(value)
            );
        } catch (Exception error) {
            throw new AssertionError(error);
        }
    }

    private static final class RecordingExports implements PushDatasetExportPort {
        private final Map<UUID, ExportJob> jobs = new HashMap<>();

        @Override
        public Mono<CreateOrReplay> createOrReplay(NewExportJob request) {
            ExportJob job = new ExportJob(
                request.exportJobId(),
                request.projectId(),
                request.datasetId(),
                request.resolvedRevision(),
                request.format(),
                request.oracleProfile(),
                request.queryFingerprint(),
                request.querySpec(),
                PushDatasetExportService.EXPORT_CONTRACT_VERSION,
                request.initialStatus(),
                null,
                null,
                null,
                null,
                null,
                request.createdAt(),
                null,
                request.retentionExpiresAt(),
                request.workerAuthorization()
            );
            jobs.put(job.exportJobId(), job);
            return Mono.just(new CreateOrReplay(job, true, true));
        }

        @Override
        public Mono<ExportJob> findJob(
            UUID projectId,
            UUID datasetId,
            UUID exportJobId
        ) {
            return Mono.justOrEmpty(jobs.get(exportJobId));
        }

        @Override
        public Mono<ExportJob> complete(
            UUID projectId,
            UUID datasetId,
            UUID exportJobId,
            ExportCompletion completion
        ) {
            ExportJob previous = jobs.get(exportJobId);
            ExportJob completed = new ExportJob(
                previous.exportJobId(),
                previous.projectId(),
                previous.datasetId(),
                previous.resolvedRevision(),
                previous.format(),
                previous.oracleProfile(),
                previous.queryFingerprint(),
                previous.querySpec(),
                previous.exportContractVersion(),
                ExportStatus.COMPLETED,
                completion.exportedRowCount(),
                completion.artifactSha256(),
                completion.artifactSizeBytes(),
                completion.manifestSha256(),
                null,
                previous.createdAt(),
                completion.completedAt(),
                previous.retentionExpiresAt(),
                previous.workerAuthorization()
            );
            jobs.put(exportJobId, completed);
            return Mono.just(completed);
        }

        @Override
        public Mono<ExportJob> fail(
            UUID projectId,
            UUID datasetId,
            UUID exportJobId,
            String failureCode,
            Instant completedAt
        ) {
            return Mono.just(jobs.get(exportJobId));
        }

        private ExportJob completed(
            ExportFormat format,
            OracleProfile profile,
            Instant expiresAt
        ) {
            UUID exportJobId = UUID.randomUUID();
            Instant createdAt = expiresAt.minusSeconds(1);
            return new ExportJob(
                exportJobId,
                PROJECT_ID,
                DATASET_ID,
                REVISION,
                format,
                profile,
                "d".repeat(64),
                new ObjectMapper().createObjectNode(),
                PushDatasetExportService.EXPORT_CONTRACT_VERSION,
                ExportStatus.COMPLETED,
                0,
                "e".repeat(64),
                2L,
                "f".repeat(64),
                null,
                createdAt,
                createdAt,
                expiresAt,
                null
            );
        }

        private ExportJob withArtifact(
            ExportJob job,
            String artifactSha256,
            long artifactSizeBytes
        ) {
            return new ExportJob(
                job.exportJobId(),
                job.projectId(),
                job.datasetId(),
                job.resolvedRevision(),
                job.format(),
                job.oracleProfile(),
                job.queryFingerprint(),
                job.querySpec(),
                job.exportContractVersion(),
                job.status(),
                job.exportedRowCount(),
                artifactSha256,
                artifactSizeBytes,
                job.manifestSha256(),
                job.failureCode(),
                job.createdAt(),
                job.completedAt(),
                job.retentionExpiresAt(),
                job.workerAuthorization()
            );
        }

        private void put(ExportJob job) {
            jobs.put(job.exportJobId(), job);
        }

        @Override
        public Mono<ClaimedExport> claimNext(String owner, Instant at, Duration duration) {
            throw new AssertionError("Request service must not claim worker jobs");
        }

        @Override
        public Mono<Boolean> renewLease(ClaimedExport claimed, Instant at, Duration duration) {
            throw new AssertionError("Request service must not renew worker leases");
        }

        @Override
        public Mono<Boolean> complete(ClaimedExport claimed, ExportCompletion completion) {
            throw new AssertionError("Request service must not complete worker jobs");
        }

        @Override
        public Mono<Boolean> retry(ClaimedExport claimed, String code, Duration delay, Instant at) {
            throw new AssertionError("Request service must not retry worker jobs");
        }

        @Override
        public Mono<Boolean> fail(ClaimedExport claimed, String code, Instant at) {
            throw new AssertionError("Request service must not fail worker jobs");
        }

        @Override
        public Mono<QueueSnapshot> queueSnapshot() {
            throw new AssertionError("Request service must not poll the worker queue");
        }
    }
}
