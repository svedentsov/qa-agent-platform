package com.svedentsov.qa.pushquality.infrastructure;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.iam.security.PermissionDecisionService;
import com.svedentsov.qa.pushquality.api.PushQualityFailureApiMapper;
import com.svedentsov.qa.pushquality.application.PushProjectScopeAuthorizer;
import com.svedentsov.qa.pushquality.domain.PushContentFingerprints;
import com.svedentsov.qa.pushquality.domain.PushIngestionContracts.NormalizedContent;
import com.svedentsov.qa.pushquality.evaluatorquality.api.PushEvaluatorQualityCapabilitiesService;
import com.svedentsov.qa.pushquality.evaluatorquality.api.PushGoldenAiExecutionV1;
import com.svedentsov.qa.pushquality.evaluatorquality.api.PushGoldenDatasetController;
import com.svedentsov.qa.pushquality.evaluatorquality.application.*;
import com.svedentsov.qa.pushquality.evaluatorquality.infrastructure.PostgresPushGoldenAiAuthorityRepository;
import com.svedentsov.qa.pushquality.evaluatorquality.infrastructure.PostgresPushGoldenDatasetRepository;
import com.svedentsov.qa.shared.exception.GlobalExceptionHandler;
import com.svedentsov.qa.shared.metrics.MetricService;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.converter.json.ProblemDetailJacksonMixin;
import org.springframework.r2dbc.connection.R2dbcTransactionManager;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.test.web.reactive.server.MockServerConfigurer;
import org.springframework.test.web.reactive.server.WebTestClient;
import org.springframework.web.server.adapter.WebHttpHandlerBuilder;
import org.testcontainers.containers.PostgreSQLContainer;
import reactor.core.publisher.Mono;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * JSON/in-memory WebFlux contract integration with fully migrated disposable PostgreSQL and real operational files.
 * Authentication, permission and feature-gate boundaries are explicit doubles; no live inference or network E2E.
 */
final class GoldenDatasetImportHttpFixture {
    private static final Duration WAIT = Duration.ofSeconds(60);

    static void run(PostgreSQLContainer<?> postgres, DatabaseClient database,
                    R2dbcTransactionManager transactions, ObjectMapper mapper, UUID project,
                    PushGoldenDatasetPort.DatasetSummary target, UUID operator, Path root) throws Exception {
        run(postgres, database, transactions, mapper, project, target, operator, root, false);
    }

    static void run(PostgreSQLContainer<?> postgres, DatabaseClient database,
                    R2dbcTransactionManager transactions, ObjectMapper mapper, UUID project,
                    PushGoldenDatasetPort.DatasetSummary target, UUID operator, Path root,
                    boolean recoverWithIsolationEvidence) throws Exception {
        var datasets = new PostgresPushGoldenDatasetRepository(database, mapper, transactions);
        var projects = mock(PushProjectScopeAuthorizer.class);
        var permissions = mock(PermissionDecisionService.class);
        var capabilities = mock(PushEvaluatorQualityCapabilitiesService.class);
        when(projects.requireProjectAccess(project)).thenReturn(Mono.just(new com.svedentsov.qa.pushquality.application.port.identity.PushActor(operator.toString(), java.util.Optional.ofNullable(operator.toString()), com.svedentsov.qa.pushquality.application.port.identity.PushActor.TrustLevel.AUTHENTICATED)));
        when(permissions.require(anyString())).thenReturn(Mono.empty());
        when(capabilities.requireCommandsEnabled(project)).thenReturn(Mono.empty());
        var storage = new PostgresPushQualityDatasetArtifactStore(database
        );

        UUID run = UUID.randomUUID(), row = UUID.randomUUID(), origin = UUID.randomUUID(), revision = UUID.randomUUID();
        var reference = new NormalizedContent("Historical orchid catalog", "Telescope maintenance archive", null, null);
        String referenceHash = PushContentFingerprints.normalizedContentHash(reference);
        String locator = "pushquality://projects/" + project + "/runs/" + run + "/normalized/" + revision;
        // The authoritative reference exists before registry freeze; its file is deliberately absent.
        try (var connection = postgres.createConnection(""); var sql = connection.createStatement()) {
            sql.executeUpdate("""
                INSERT INTO push_evaluation_runs(id,project_id,owner_id,status,total_rows,preflight_status,
                    uploaded_at,run_type,retention_deadline,draft_expires_at,root_run_id)
                VALUES('%s','%s','%s','UPLOADED',1,'READY',now(),'INITIAL',now()+interval '7 days',
                    now()+interval '7 days','%s')
                """.formatted(run, project, operator, run));
            sql.executeUpdate("""
                INSERT INTO push_content_revisions(id,project_id,origin_row_id,content_hash,
                    artifact_locator,content_visibility,created_by,created_at,retention_deadline)
                VALUES('%s','%s','%s','%s','%s','AVAILABLE','%s',now()-interval '1 minute',now()+interval '7 days')
                """.formatted(revision, project, origin, referenceHash, locator, operator));
            sql.executeUpdate("""
                INSERT INTO push_evaluation_rows(id,project_id,run_id,row_number,origin_row_id,content_hash)
                VALUES('%s','%s','%s',1,'%s','%s')
                """.formatted(row, project, run, origin, referenceHash));
        }
        var authorityService = new PushGoldenAiAuthorityService(projects, permissions, datasets,
            new PostgresPushGoldenAiAuthorityRepository(database, mapper, transactions), mapper);
        var authority = authorityService.configureAndFreeze(project, target.id(), 1, true,
            "Synthetic HTTP import contract fixture with five independent machine principals.",
            List.of("CURATOR", "REVIEWER_A", "REVIEWER_B", "ADJUDICATOR", "QA_LEAD").stream()
                .map(role -> new PushGoldenAiAuthorityService.PrincipalProfile(role, "test-ai", "deterministic-fixture",
                    hash("profile-" + role), "Independent technical instruction for " + role)).toList(),
            "http-import-authority-configuration", UUID.randomUUID()).block(WAIT);
        assertThat(authority).isNotNull();
        var frozen = datasets.findImportDataset(project, target.id()).block(WAIT);
        assertThat(frozen).isNotNull();
        assertThat(datasets.listIsolationReferences(project, target.id(), frozen.sourceCutoffAt())
            .collectList().block(WAIT)).singleElement().satisfies(value -> {
            assertThat(value.storageKind()).isEqualTo("RUN");
            assertThat(value.contentSha256()).isEqualTo(referenceHash);
            assertThat(value.artifactLocator()).isEqualTo(locator);
        });

        var corpus = new PushGoldenDatasetCorpusService(projects, permissions, datasets, storage,
            new ApacheCommonsPushCsvParser(), mapper,
            new com.svedentsov.qa.pushquality.evaluatorquality.infrastructure.PostgresPushGoldenIsolationEvidenceRepository(
                database, mapper, transactions));
        // Exercise the flat ProblemDetail extension variant explicitly. The real-network
        // test also accepts the application's properties.code envelope; operator readers support both.
        var httpMapper = mapper.copy().addMixIn(ProblemDetail.class, ProblemDetailJacksonMixin.class);
        var errors = new GlobalExceptionHandler(mock(MetricService.class), httpMapper);
        var client = WebTestClient.bindToController(new PushGoldenDatasetController(
                new PushGoldenDatasetService(projects, permissions, datasets, mapper), corpus, capabilities))
            .webFilter(new PushQualityFailureApiMapper()).apply(new MockServerConfigurer() {
                @Override
                public void beforeServerCreated(WebHttpHandlerBuilder builder) {
                    builder.exceptionHandlers(handlers -> handlers.addFirst(errors));
                }
            }).configureClient().responseTimeout(WAIT).build();
        String url = "/api/v1/projects/" + project + "/push-quality/golden-datasets/" + target.id() + "/corpus-imports";
        byte[] csv = csv();
        String csvHash = java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(csv));
        var execution = new PushGoldenAiExecutionV1(UUID.randomUUID(),
            AiGoldenManifestLifecycleFixture.principal(authority.authority(), "CURATOR").principalGrantId(),
            "synthetic-http-import-trace", csvHash, "DECLARED");
        String key = "http-import-fixed-command-identity";
        String sourceAt = Instant.now().toString();
        String correlation = UUID.randomUUID().toString();
        var before = snapshot(database, target.id());
        assertProblem(send(client, url, frozen.aggregateRevision(), key, sourceAt, correlation, csv, execution),
            409, "GOLDEN_DATASET_OVERLAP_REFERENCE_UNAVAILABLE", correlation, root);
        assertThat(snapshot(database, target.id())).isEqualTo(before);
        try (var paths = Files.walk(root)) {
            assertThat(paths.filter(Files::isRegularFile).count()).isZero();
        }
        assertProblem(send(client, url, frozen.aggregateRevision(), key, sourceAt, correlation, new byte[0], execution),
            400, "GOLDEN_DATASET_CORPUS_FILE_EMPTY", correlation, root);
        assertThat(snapshot(database, target.id())).isEqualTo(before);
        try (var paths = Files.walk(root)) {
            assertThat(paths.filter(Files::isRegularFile).count()).isZero();
        }

        if (recoverWithIsolationEvidence) {
            GoldenIsolationEvidenceBackfillHttpFixture.run(postgres, database, transactions, mapper,
                projects, permissions, capabilities, project, target.id(), reference);
            assertThat(snapshot(database, target.id())).isEqualTo(before);
            try (var paths = Files.walk(root)) {
                assertThat(paths.filter(Files::isRegularFile).count()).isZero();
            }
        } else {
            // Restore only this synthetic fixture's exact original bytes. Database lineage and command are unchanged.
            var stored = storage.storeNormalizedRow(project, run, revision, reference).block(WAIT);
            assertThat(stored.locator()).isEqualTo(locator);
            assertThat(storage.readContentRevision(project, run, locator).block(WAIT)).isEqualTo(reference);
        }
        var created = send(client, url, frozen.aggregateRevision(), key, sourceAt, correlation, csv, execution)
            .expectStatus().isCreated().expectHeader().valueEquals("Cache-Control", "no-store")
            .expectBody(JsonNode.class).returnResult().getResponseBody();
        assertThat(created).isNotNull();
        assertThat(created.path("artifactSha256").asText()).isEqualTo(csvHash);
        assertThat(created.path("rowCount").asInt()).isEqualTo(120);
        assertThat(created.path("eligibleCount").asInt()).isEqualTo(120);
        assertThat(created.path("pendingNearSourceCount").asInt()).isZero();
        assertThat(created.path("idempotentReplay").asBoolean()).isFalse();
        var sourceRows = database.sql("SELECT id,content_sha256,artifact_locator FROM push_quality_golden_dataset_source_items WHERE golden_dataset_id=:id")
            .bind("id", target.id()).fetch().all().collectList().block(WAIT);
        assertThat(sourceRows).hasSize(120);
        for (var source : sourceRows) {
            var content = storage.readGoldenDatasetSource(project, target.id(), (UUID) source.get("id"),
                (String) source.get("artifact_locator")).block(WAIT);
            assertThat(PushContentFingerprints.normalizedContentHash(content)).isEqualTo(source.get("content_sha256"));
        }
        var after = snapshot(database, target.id());
        var replay = send(client, url, frozen.aggregateRevision(), key, sourceAt, correlation, csv, execution)
            .expectStatus().isOk().expectBody(JsonNode.class).returnResult().getResponseBody();
        assertThat(replay).isNotNull();
        assertThat(replay.path("idempotentReplay").asBoolean()).isTrue();
        for (String field : List.of("id", "artifactSha256", "importManifestHash", "aggregateRevision", "importedAt", "location"))
            assertThat(replay.path(field)).isEqualTo(created.path(field));
        assertThat(snapshot(database, target.id())).isEqualTo(after);
        var persisted = datasets.findStoredCorpusImport(project, target.id(), hash(key)).block(WAIT);
        assertThat(persisted).isNotNull();
        assertThat(persisted.aiExecution().receiptId()).isEqualTo(execution.receiptId());
        assertThat(persisted.aiExecution().principalGrantId()).isEqualTo(execution.principalGrantId());
        assertThat(storage.readGoldenDatasetImport(project, target.id(), persisted.id(),
            persisted.artifactLocator()).block(WAIT)).containsExactly(csv);
    }

    private static WebTestClient.ResponseSpec send(WebTestClient client, String url, long revision, String key,
                                                   String sourceAt, String correlation, byte[] bytes, PushGoldenAiExecutionV1 execution) {
        return client.post().uri(url).header("If-Match", "\"" + revision + "\"")
            .header("Idempotency-Key", key).header("X-Golden-Source-Created-At", sourceAt)
            .header("X-Correlation-Id", correlation).contentType(MediaType.APPLICATION_JSON)
            .bodyValue(new PushGoldenDatasetController.CorpusImportRequestV1(
                "synthetic-http-corpus.csv", bytes, execution
            )).exchange();
    }

    private static void assertProblem(WebTestClient.ResponseSpec response, int status, String code, String correlation, Path root) {
        var body = response.expectStatus().isEqualTo(status).expectHeader().contentType(MediaType.APPLICATION_PROBLEM_JSON)
            .expectBody(JsonNode.class).returnResult().getResponseBody();
        assertThat(body).isNotNull();
        assertThat(body.path("status").asInt()).isEqualTo(status);
        assertThat(body.path("code").asText()).isEqualTo(code);
        assertThat(body.path("correlationId").asText()).isEqualTo(correlation);
        assertThat(body.toString()).doesNotContain(root.toString(), "NoSuchFileException", "Historical orchid", "Telescope maintenance");
    }

    private static List<java.util.Map<String, Object>> snapshot(DatabaseClient database, UUID dataset) {
        return database.sql("""
            SELECT d.aggregate_revision,d.status,d.source_manifest_hash,
                (SELECT count(*) FROM push_quality_golden_dataset_imports WHERE golden_dataset_id=d.id) imports,
                (SELECT count(*) FROM push_quality_golden_dataset_source_items WHERE golden_dataset_id=d.id) sources,
                (SELECT count(*) FROM push_quality_golden_dataset_overlap_candidates WHERE golden_dataset_id=d.id) overlap_count,
                (SELECT count(*) FROM push_quality_golden_ai_execution_receipts WHERE golden_dataset_id=d.id) receipts
            FROM push_quality_golden_datasets d WHERE d.id=:id
            """).bind("id", dataset).fetch().all().collectList().block(WAIT);
    }

    private static byte[] csv() {
        var csv = new StringBuilder("id,insight_title,insight_description,push_title,push_text\n");
        for (int i = 0; i < 120; i++) {
            String token = "" + (char) ('a' + i / 26) + (char) ('a' + i % 26);
            csv.append("http-").append(i).append(',').append("Insightalpha").append(token).append(',')
                .append("Insightomega").append(token).append(',').append("Sourcealpha").append(token).append(" Sourcebeta").append(token)
                .append(',').append("Sourcesigma").append(token).append(" Sourceomega").append(token).append('\n');
        }
        return csv.toString().getBytes(StandardCharsets.UTF_8);
    }

    private static String hash(String value) {
        return PushEvaluatorQualityPolicyService.sha256Text(value);
    }
}
