package com.svedentsov.qa.pushquality.infrastructure;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.iam.security.PermissionDecisionService;
import com.svedentsov.qa.pushquality.api.PushQualityFailureApiMapper;
import com.svedentsov.qa.pushquality.application.PushProjectScopeAuthorizer;
import com.svedentsov.qa.pushquality.domain.PushIngestionContracts.NormalizedContent;
import com.svedentsov.qa.pushquality.evaluatorquality.api.PushEvaluatorQualityCapabilitiesService;
import com.svedentsov.qa.pushquality.evaluatorquality.api.PushGoldenIsolationEvidenceController;
import com.svedentsov.qa.pushquality.evaluatorquality.application.*;
import com.svedentsov.qa.pushquality.evaluatorquality.infrastructure.PostgresPushGoldenDatasetRepository;
import com.svedentsov.qa.pushquality.evaluatorquality.infrastructure.PostgresPushGoldenIsolationEvidenceRepository;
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

import java.time.Duration;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** WebFlux mock transport with real codecs/service/PG metadata transaction and explicit auth/feature doubles.
 * The flat ProblemDetail variant is explicit; separate network E2E covers the application's nested envelope.
 * No artifact writes or inference.
 */
final class GoldenIsolationEvidenceBackfillHttpFixture {
    private static final Duration WAIT = Duration.ofSeconds(60);

    static void run(PostgreSQLContainer<?> postgres, DatabaseClient database, R2dbcTransactionManager transactions,
        ObjectMapper mapper, PushProjectScopeAuthorizer projects, PermissionDecisionService permissions,
        PushEvaluatorQualityCapabilitiesService capabilities, UUID project, UUID dataset,
        NormalizedContent original) throws Exception {
        var repository = new PostgresPushGoldenIsolationEvidenceRepository(database, mapper, transactions);
        var datasets = new PostgresPushGoldenDatasetRepository(database, mapper, transactions);
        var service = new PushGoldenIsolationEvidenceBackfillService(projects, permissions, datasets, repository, mapper);
        var errors = new GlobalExceptionHandler(mock(MetricService.class), mapper.copy()
            .addMixIn(ProblemDetail.class, ProblemDetailJacksonMixin.class));
        var client = WebTestClient.bindToController(new PushGoldenIsolationEvidenceController(service, capabilities))
            .webFilter(new PushQualityFailureApiMapper()).apply(new MockServerConfigurer() {
                @Override public void beforeServerCreated(WebHttpHandlerBuilder builder) {
                    builder.exceptionHandlers(handlers -> handlers.addFirst(errors));
                }
            }).configureClient().responseTimeout(WAIT).build();
        String url = "/api/v1/projects/" + project + "/push-quality/golden-datasets/" + dataset + "/isolation-evidence";
        var expected = PushGoldenIsolationEvidenceBuilder.build(project, original);
        var item = item(original, expected.fullContentHash());
        var request = new PushGoldenIsolationEvidenceBackfillService.Request(List.of(item));
        var baseline = datasets.findImportDataset(project, dataset).block(WAIT);
        assertThat(baseline).isNotNull();

        client.get().uri(url).exchange().expectStatus().isOk().expectHeader().valueEquals("Cache-Control", "no-store")
            .expectBody().jsonPath("$.references.length()").isEqualTo(1)
            .jsonPath("$.references[0].historicalFullContentHash").isEqualTo(expected.fullContentHash())
            .jsonPath("$.references[0].covered").isEqualTo(false);
        String key = "isolated-historical-metadata-backfill";
        assertProblem(send(client, url, key, new PushGoldenIsolationEvidenceBackfillService.Request(List.of(
            item(new NormalizedContent("changed input", original.description(), null, null), expected.fullContentHash())))),
            409, "GOLDEN_ISOLATION_HISTORICAL_HASH_MISMATCH");
        var absent = new NormalizedContent("Unrelated synthetic reference", "Not a historical project member", null, null);
        var absentEvidence = PushGoldenIsolationEvidenceBuilder.build(project, absent);
        assertProblem(send(client, url, key, new PushGoldenIsolationEvidenceBackfillService.Request(List.of(item,
            item(absent, absentEvidence.fullContentHash())))), 409, "GOLDEN_ISOLATION_HISTORICAL_RUN_SCOPE_MISMATCH");
        assertThat(count(database, project, "push_quality_golden_isolation_evidence")).isZero();
        assertThat(count(database, project, "push_quality_golden_isolation_backfills")).isZero();
        assertThat(datasets.findImportDataset(project, dataset).block(WAIT)).isEqualTo(baseline);
        var forbidden = mapper.valueToTree(request);
        ((com.fasterxml.jackson.databind.node.ObjectNode) forbidden).put("evidenceHash", "f".repeat(64));
        send(client, url, key, forbidden).expectStatus().isBadRequest();
        var nestedForbidden = mapper.valueToTree(request);
        ((com.fasterxml.jackson.databind.node.ObjectNode) nestedForbidden.path("items").get(0)).put("contaminationStatus", "CLEAN");
        send(client, url, key, nestedForbidden).expectStatus().isBadRequest();
        assertProblem(send(client, url, key, new PushGoldenIsolationEvidenceBackfillService.Request(List.of())),
            400, "GOLDEN_ISOLATION_BACKFILL_BATCH_INVALID");
        assertThatThrownBy(() -> repository.storeBackfill(new PushGoldenIsolationEvidencePort.BackfillCommand(project, dataset,
            baseline.sourceCutoffAt().plusSeconds(1), hash("stale-scope-command"), hash("stale-scope-payload"), List.of(expected),
            UUID.fromString(projects.requireProjectAccess(project).block(WAIT).userId()), UUID.randomUUID())).block(WAIT))
            .hasMessage("GOLDEN_ISOLATION_DATASET_SCOPE_CHANGED");
        assertThat(count(database, project, "push_quality_golden_isolation_evidence")).isZero();

        var created = send(client, url, key, request).expectStatus().isCreated()
            .expectHeader().valueEquals("Cache-Control", "no-store").expectBody(JsonNode.class).returnResult().getResponseBody();
        assertThat(created).isNotNull();
        assertThat(created.path("confirmation").asText()).isEqualTo("MATCHED_HISTORICAL_CONTENT_HASH");
        assertThat(created.path("retentionKind").asText()).isEqualTo("PROJECT_AUDIT_METADATA");
        assertThat(created.path("provenanceKind").asText()).isEqualTo("BACKFILL_FROM_ORIGINAL_FIELDS");
        assertThat(created.path("actorUserId").asText()).isEqualTo(projects.requireProjectAccess(project).block(WAIT).userId());
        assertThat(created.path("correlationId").asText()).isNotBlank();
        assertThat(created.path("idempotentReplay").asBoolean()).isFalse();
        assertThat(created.path("matchedHistoricalContentHashes").get(0).asText()).isEqualTo(expected.fullContentHash());
        var replay = send(client, url, key, request).expectStatus().isOk().expectBody(JsonNode.class).returnResult().getResponseBody();
        assertThat(replay).isNotNull();
        assertThat(replay.path("idempotentReplay").asBoolean()).isTrue();
        assertThat(replay.path("recordedAt")).isEqualTo(created.path("recordedAt"));
        assertThat(replay.path("correlationId")).isEqualTo(created.path("correlationId"));
        assertThat(replay.path("actorUserId")).isEqualTo(created.path("actorUserId"));
        // Blank insight normalizes to absent content, but it is a different command payload.
        var changedPayload = new PushGoldenIsolationEvidenceBackfillService.Request(List.of(
            new PushGoldenIsolationEvidenceBackfillService.Item(expected.fullContentHash(), original.title(), original.description(), "", "")));
        assertProblem(send(client, url, key, changedPayload), 409, "GOLDEN_ISOLATION_BACKFILL_IDEMPOTENCY_CONFLICT");
        assertThat(repository.find(project, expected.fullContentHash(), expected.algorithmBundleVersion()).block(WAIT)).isEqualTo(expected);
        assertThat(repository.store(expected).block(WAIT)).isEqualTo(expected);
        assertThat(repository.find(UUID.randomUUID(), expected.fullContentHash(), expected.algorithmBundleVersion()).block(WAIT)).isNull();
        assertThat(count(database, project, "push_quality_golden_isolation_evidence")).isOne();
        assertThat(count(database, project, "push_quality_golden_isolation_backfills")).isOne();
        assertThatThrownBy(() -> database.sql("DELETE FROM push_content_revisions WHERE project_id=:project AND content_hash=:hash")
            .bind("project", project).bind("hash", expected.fullContentHash()).fetch().rowsUpdated().block(WAIT))
            .hasStackTraceContaining("push content revisions cannot be deleted directly");
        assertThat(database.sql("UPDATE push_content_revisions SET content_visibility='DELETED' WHERE project_id=:project AND content_hash=:hash")
            .bind("project", project).bind("hash", expected.fullContentHash()).fetch().rowsUpdated().block(WAIT)).isOne();
        assertThat(repository.find(project, expected.fullContentHash(), expected.algorithmBundleVersion()).block(WAIT))
            .as("derived audit evidence survives raw visibility deletion while immutable original hash lineage remains")
            .isEqualTo(expected);
        assertThat(datasets.findImportDataset(project, dataset).block(WAIT)).isEqualTo(baseline);
        client.get().uri(url).exchange().expectStatus().isOk().expectBody()
            .jsonPath("$.references[0].covered").isEqualTo(true);

        var storedJson = database.sql("SELECT evidence_json::text AS payload FROM push_quality_golden_isolation_evidence WHERE project_id=:project")
            .bind("project", project).map((row, ignored) -> row.get("payload", String.class)).one().block(WAIT);
        assertThat(storedJson).doesNotContain(original.title(), original.description(), "Historical", "orchid", "Telescope", "maintenance");
        assertThatThrownBy(() -> database.sql("UPDATE push_quality_golden_isolation_evidence SET evidence_hash=repeat('f',64) WHERE project_id=:project")
            .bind("project", project).fetch().rowsUpdated().block(WAIT)).hasStackTraceContaining("Golden isolation audit metadata is immutable");
        try (var connection = postgres.createConnection(""); var sql = connection.createStatement();
             var grants = sql.executeQuery("SELECT has_table_privilege('qa_runtime','push_quality_golden_isolation_evidence','INSERT'),"
                 + "has_table_privilege('qa_runtime','push_quality_golden_isolation_evidence','UPDATE'),"
                 + "has_table_privilege('qa_runtime','push_quality_golden_isolation_evidence','DELETE')")) {
            assertThat(grants.next()).isTrue();
            assertThat(grants.getBoolean(1)).isTrue();
            assertThat(grants.getBoolean(2)).isFalse();
            assertThat(grants.getBoolean(3)).isFalse();
        }
        when(permissions.require(com.svedentsov.qa.iam.domain.IamPermissionCatalog.PUSH_QUALITY_GOLDEN_CURATE))
            .thenReturn(Mono.error(new com.svedentsov.qa.shared.exception.AccessDeniedException("fixture denial")));
        try { send(client, url, key, request).expectStatus().isForbidden(); }
        finally {
            when(permissions.require(com.svedentsov.qa.iam.domain.IamPermissionCatalog.PUSH_QUALITY_GOLDEN_CURATE)).thenReturn(Mono.empty());
        }
        assertThat(count(database, project, "push_quality_golden_isolation_backfills")).isOne();
    }

    private static PushGoldenIsolationEvidenceBackfillService.Item item(NormalizedContent content, String hash) {
        return new PushGoldenIsolationEvidenceBackfillService.Item(hash, content.title(), content.description(),
            content.insightTitle(), content.insightDescription());
    }

    private static WebTestClient.ResponseSpec send(WebTestClient client, String url, String key, Object body) {
        return client.post().uri(url).header("Idempotency-Key", key).contentType(MediaType.APPLICATION_JSON).bodyValue(body).exchange();
    }

    private static void assertProblem(WebTestClient.ResponseSpec response, int status, String code) {
        response.expectStatus().isEqualTo(status).expectHeader().contentType(MediaType.APPLICATION_PROBLEM_JSON)
            .expectBody().jsonPath("$.code").isEqualTo(code);
    }

    private static Long count(DatabaseClient database, UUID project, String table) {
        return database.sql("SELECT count(*) AS n FROM " + table + " WHERE project_id=:project")
            .bind("project", project).map((row, ignored) -> row.get("n", Long.class)).one().block(WAIT);
    }

    private static String hash(String value) { return PushEvaluatorQualityPolicyService.sha256Text(value); }
}
