package com.svedentsov.qa.pushquality.infrastructure;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.iam.security.PermissionDecisionService;
import com.svedentsov.qa.pushquality.application.PushEvaluationPorts.StoredArtifact;
import com.svedentsov.qa.pushquality.application.PushProjectScopeAuthorizer;
import com.svedentsov.qa.pushquality.application.PushQualityFailure;
import com.svedentsov.qa.pushquality.application.port.artifact.PushArtifactStorePort;
import com.svedentsov.qa.pushquality.domain.PushContentFingerprints;
import com.svedentsov.qa.pushquality.domain.PushIngestionContracts.NormalizedContent;
import com.svedentsov.qa.pushquality.evaluatorquality.application.*;
import com.svedentsov.qa.pushquality.evaluatorquality.infrastructure.*;
import org.springframework.r2dbc.connection.R2dbcTransactionManager;
import org.springframework.r2dbc.core.DatabaseClient;
import org.testcontainers.containers.PostgreSQLContainer;
import reactor.core.publisher.Mono;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * One genuine AI-authority lifecycle on the fully migrated disposable database.
 * Authorization boundary, artifact storage and inference are test doubles;
 * lifecycle, hash production, annotation, isolation and publication services
 * and repositories are real. This is not an HTTP or live-model E2E test.
 */
final class AiGoldenManifestLifecycleFixture {
    private static final Duration WAIT = Duration.ofSeconds(60);

    enum Scenario {
        NATIVE_ADMISSION_CONTROL_IMPORTED,
        NATIVE_PACKET_CLAIMS,
        NATIVE_PACKET_EXECUTION,
        NATIVE_WAVE_ANNOTATED,
        NATIVE_WAVE_UNKNOWN,
        NATIVE_WAVE_REJECTED,
        NATIVE_WAVE_SCHEDULED,
        NATIVE_WAVE_FORKED,
        NATIVE_ADMISSION,
        NATIVE_ADMISSION_EXPANSION,
        NATIVE_ADMISSION_MATERIALIZE,
        NATIVE_ADMISSION_CONTROL_GENERATION,
        NATIVE_ADMISSION_CONTROL_PUBLICATION_FORK,
        NATIVE_ADMISSION_CONTROL_MISMATCH,
        NATIVE_ADMISSION_CONTROL_RECOVERY,
        NATIVE_ADMISSION_CONTROL_UNPROVEN,
        NATIVE_ADMISSION_CONTROL_ROW_CONSUMER,
        NATIVE_ADMISSION_CONTROL_EXECUTION_RECOVERY,
        NATIVE_ADMISSION_CONTROL_EXECUTION_RECOVERY_DRAFT,
        NATIVE_READY_RECOVERY,
        NATIVE_READY_MULTI_WAVE_RECOVERY,
        NATIVE_SCHEDULING,
        NATIVE_SCHEDULING_PEER
    }

    static boolean nativePipeline(Scenario scenario) {
        return scenario == Scenario.NATIVE_ADMISSION_CONTROL_IMPORTED || scenario == Scenario.NATIVE_PACKET_EXECUTION || scenario.name().startsWith("NATIVE_READY_") || scenario.name().startsWith("NATIVE_ADMISSION")
            || scenario.name().startsWith("NATIVE_WAVE_") || scenario.name().startsWith("NATIVE_SCHEDULING");
    }

    static void run(PostgreSQLContainer<?> postgres, DatabaseClient database,
                    R2dbcTransactionManager transactions, ObjectMapper mapper, UUID projectId,
                    UUID programId, PushGoldenDatasetPort.DatasetSummary target, UUID operator, Scenario scenario) throws Exception {
        run(postgres, database, transactions, mapper, projectId, programId, target,
            operator, scenario, database, transactions);
    }

    static void run(PostgreSQLContainer<?> postgres, DatabaseClient database,
                    R2dbcTransactionManager transactions, ObjectMapper mapper, UUID projectId,
                    UUID programId, PushGoldenDatasetPort.DatasetSummary target, UUID operator, Scenario scenario,
                    DatabaseClient releaseDatabase, R2dbcTransactionManager releaseTransactions) throws Exception {
        var datasets = new PostgresPushGoldenDatasetRepository(database, mapper, transactions);
        var annotationRepository = new PostgresPushGoldenDatasetAnnotationRepository(database, mapper, transactions);
        // Seed/annotation helpers may use the fixture owner, but release,
        // control evidence, decisions and manifest can run as qa_runtime.
        var releaseRepository = new PostgresPushGoldenDatasetReleaseRepository(releaseDatabase, mapper, releaseTransactions);
        var authorityRepository = new PostgresPushGoldenAiAuthorityRepository(database, mapper, transactions);
        var programs = new PostgresPushGoldenProgramRepository(database, mapper, transactions);
        UUID publicationId = database.sql("SELECT profile_publication_id FROM push_quality_golden_programs WHERE id=:id")
            .bind("id", programId).map((row, ignored) -> row.get("profile_publication_id", UUID.class)).one().block(WAIT);
        assertThat(programs.existingEvidence(projectId, publicationId).block(WAIT).cleanHeldOutRevisions()).isZero();
        var projects = mock(PushProjectScopeAuthorizer.class);
        var permissions = mock(PermissionDecisionService.class);
        when(projects.requireProjectAccess(projectId)).thenReturn(Mono.just(new com.svedentsov.qa.pushquality.application.port.identity.PushActor(operator.toString(), java.util.Optional.ofNullable(operator.toString()), com.svedentsov.qa.pushquality.application.port.identity.PushActor.TrustLevel.AUTHENTICATED)));
        when(permissions.require(anyString())).thenReturn(Mono.empty());
        var selectionService = new PushGoldenDatasetService(projects, permissions, datasets, mapper);
        var datasetSelection = selectionService.forEvaluator(projectId, target.evaluatorCode(), null, 1).block(WAIT);
        assertThat(datasetSelection.datasets()).hasSize(1);
        assertThat(datasetSelection.datasets().getFirst().projectId()).isEqualTo(projectId);
        assertThat(datasetSelection.datasets().getFirst().evaluatorCode()).isEqualTo(target.evaluatorCode());
        UUID firstSelectionId = datasetSelection.datasets().getFirst().id();
        var remainingSelection = selectionService.forEvaluator(projectId, target.evaluatorCode(), firstSelectionId, 100).block(WAIT);
        assertThat(remainingSelection.datasets()).noneMatch(row -> row.id().equals(firstSelectionId));
        assertThat(datasetSelection.nextAfterId()).isEqualTo(remainingSelection.datasets().isEmpty() ? null : firstSelectionId);
        assertThat(datasets.listForEvaluator(UUID.randomUUID(), target.evaluatorCode(), null, 10).collectList().block(WAIT)).isEmpty();
        assertThat(selectionService.forEvaluator(projectId, "NONEXISTENT_SYNTHETIC_EVALUATOR", null, 10).block(WAIT).datasets()).isEmpty();
        assertThatThrownBy(() -> selectionService.forEvaluator(projectId, target.evaluatorCode(), null, 101).block(WAIT))
            .isInstanceOf(PushQualityFailure.class).hasMessage("GOLDEN_DATASET_PAGE_INVALID");
        PushArtifactStorePort artifacts = nativePipeline(scenario)
            ? new PostgresPushQualityDatasetArtifactStore(database) : inMemoryArtifacts(projectId, mapper);
        var authorityService = new PushGoldenAiAuthorityService(projects, permissions, datasets, authorityRepository, mapper);
        var authority = authorityService.configureAndFreeze(projectId, target.id(), 1, true,
            "A genuine isolated AI lifecycle with five independent machine principals.",
            List.of("CURATOR", "REVIEWER_A", "REVIEWER_B", "ADJUDICATOR", "QA_LEAD").stream()
                .map(role -> new PushGoldenAiAuthorityService.PrincipalProfile(role,
                    nativePipeline(scenario) ? "LOCAL_AI" : "test-ai",
                    nativePipeline(scenario) ? "native-review-fixture" : "deterministic-fixture",
                    hash("profile-" + role), "Independent technical instruction for " + role + "\r\n  Preserve CASE  ")).toList(),
            "ai-manifest-authority-configuration-" + target.id(), UUID.randomUUID()).block(WAIT);
        assertThat(authority).isNotNull();
        assertThat(authority.registry().authorityModel()).isEqualTo("AI_OPERATED");
        var configured = authority.authority();
        var corpus = new PushGoldenDatasetCorpusService(projects, permissions, datasets, artifacts,
            new ApacheCommonsPushCsvParser(), mapper,
            new PostgresPushGoldenIsolationEvidenceRepository(database, mapper, transactions));
        boolean multiWave = scenario == Scenario.NATIVE_READY_MULTI_WAVE_RECOVERY;
        int sourceCount = scenario == Scenario.NATIVE_ADMISSION_EXPANSION ? 600 : multiWave ? 180 : 120;
        byte[] csv = independentSourceCsv(sourceCount);
        if (scenario == Scenario.NATIVE_SCHEDULING_PEER) csv = new String(csv, StandardCharsets.UTF_8)
            .replace("Source", "Peerexample").replace("Insight", "Contextword").getBytes(StandardCharsets.UTF_8);
        String inputHash = java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(csv));
        Instant sourceAt = Instant.now();
        assertThat(sourceAt).isAfter(authority.registry().sourceCutoffAt());
        var imported = corpus.importCorpus(projectId, target.id(), authority.registry().aggregateRevision(), sourceAt,
            new PushGoldenDatasetCorpusService.ImportArtifact("positive-ai-lifecycle.csv",
                csv),
            "ai-manifest-source-corpus-import-" + target.id(), UUID.randomUUID(),
            execution(configured, "CURATOR", "import", inputHash)).block(WAIT);
        assertThat(imported).isNotNull();
        assertThat(imported.rowCount()).isEqualTo(sourceCount);
        assertThat(datasets.findImportDataset(projectId, target.id()).block(WAIT).pendingOverlapCount()).isZero();
        var source = datasets.findImportDataset(projectId, target.id()).block(WAIT);
        var supporting = mapper.createObjectNode().put("sourceManifestHash", source.sourceManifestHash())
            .put("fixture", "genuine-ai-lifecycle");
        var clean = corpus.attestCorpus(projectId, target.id(), source.aggregateRevision(), "CLEAN",
            "AI_SOURCE_ISOLATION_VERIFIED", "Real corpus analysis found no collisions in independently generated test content.",
            supporting, "ai-manifest-source-clean-attestation-" + target.id(), UUID.randomUUID(),
            execution(configured, "CURATOR", "attest", new PushEvaluatorQualityCanonicalizer(mapper).sha256(supporting))).block(WAIT);
        assertThat(clean).isNotNull();
        var frozen = corpus.freezeCorpus(projectId, target.id(), clean.aggregateRevision(),
            "ai-manifest-source-corpus-freeze-" + target.id(), UUID.randomUUID(),
            execution(configured, "CURATOR", "freeze", source.sourceManifestHash())).block(WAIT);
        assertThat(frozen).isNotNull();
        if (scenario.name().startsWith("NATIVE_SCHEDULING")) return;

        if (requiresHumanSourceIntentFidelity(scenario)) {
            assertAiOnlyNativeReadinessIsFailClosed(database, transactions, mapper, projects, permissions,
                annotationRepository, projectId, programId, target.id(), target.evaluatorCode(),
                frozen.aggregateRevision(), configured);
            return;
        }

        if (scenario == Scenario.NATIVE_ADMISSION_CONTROL_IMPORTED) {
            // A cancelled regression review must not consume independent wave #1
            // or change corpus readiness/aggregate progress.
            UUID candidateId = UUID.randomUUID();
            var envelope = mapper.createObjectNode().put("version", "golden-execution-candidate-v1")
                .put("sourceClassification", "EXECUTION_DERIVED").put("controlEligible", false);
            envelope.putObject("content").put("title", "Synthetic regression title").put("body", "Synthetic regression body")
                .put("campaignContext", "  Synthetic campaign context\nwith original whitespace  ").putNull("insightTitle").putNull("insightDescription");
            envelope.putObject("authorOnly").put("suggestedOracle", "PRIVATE_AUTHOR_SUGGESTION");
            byte[] regressionArtifact = mapper.writeValueAsBytes(envelope);
            String regressionArtifactHash = java.util.HexFormat.of().formatHex(
                java.security.MessageDigest.getInstance("SHA-256").digest(regressionArtifact));
            var storedCandidate = artifacts.storeGoldenExecutionCandidate(projectId, target.id(), candidateId,
                regressionArtifact).block(WAIT);
            assertThat(storedCandidate).isNotNull();
            var candidateRepository = new PostgresPushGoldenExecutionCandidateRepository(database, transactions);
            var selection = new com.svedentsov.qa.pushquality.application.PushEvaluatorAttemptExchangeBindingPort.Selection(
                projectId, target.evaluatorCode(), UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(),
                "synthetic-regression-member", UUID.randomUUID(), UUID.randomUUID(), 1);
            candidateRepository.createOrFind(new PushGoldenExecutionCandidatePort.Command(candidateId, target.id(), selection,
                hash("source"), hash("regression-input"), hash("legacy-policy"), regressionArtifactHash,
                "pushquality://projects/" + projectId + "/golden-datasets/" + target.id() + "/execution-candidates/" + candidateId,
                operator.toString(), Instant.now(), Instant.now().plusSeconds(3600))).block(WAIT);
            var regressionService = new com.svedentsov.qa.pushquality.evaluatorquality.application.PushGoldenRegressionWaveService(
                projects, permissions, annotationRepository, candidateRepository, mapper);
            var regressionExecution = execution(configured, "CURATOR", "regression-wave", configured.authorityManifestHash());
            var regression = regressionService.start(projectId, target.id(), frozen.aggregateRevision(), List.of(candidateId),
                "synthetic-regression-wave-key", UUID.randomUUID(), regressionExecution).block(WAIT);
            assertThat(regression).isNotNull();
            UUID regressionWave = regression.id();
            assertThat(regression.sourcePurpose()).isEqualTo(PushGoldenDatasetAnnotationPort.SourcePurpose.EXECUTION_REGRESSION);
            assertThat(regressionService.find(projectId, target.id(), regressionWave).block(WAIT).id())
                .isEqualTo(regressionWave);
            assertThat(annotationRepository.findWave(UUID.randomUUID(), target.id(), regressionWave).block(WAIT)).isNull();
            assertThat(regression.status()).isEqualTo("LABELING");
            assertThat(regression.selectedSize()).isEqualTo(1);
            assertThat(regression.datasetRevision()).isEqualTo(frozen.aggregateRevision());
            assertThat(regressionService.start(projectId, target.id(), frozen.aggregateRevision(), List.of(candidateId),
                "synthetic-regression-wave-key", UUID.randomUUID(), regressionExecution).block(WAIT).idempotentReplay()).isTrue();
            assertThatThrownBy(() -> regressionService.start(projectId, target.id(), frozen.aggregateRevision(),
                List.of(UUID.randomUUID()), "synthetic-regression-wave-key", UUID.randomUUID(), regressionExecution).block(WAIT))
                .isInstanceOf(PushQualityFailure.class).hasMessageContaining("GOLDEN_DATASET_WAVE_IDEMPOTENCY_CONFLICT");
            assertThat(database.sql("SELECT count(*) AS n FROM push_quality_golden_dataset_assignments WHERE wave_id=:id")
                .bind("id", regressionWave).map((row, ignored) -> row.get("n", Long.class)).one().block(WAIT)).isEqualTo(3L);
            var regressionReviews = new PushGoldenDatasetAnnotationService(projects, permissions, annotationRepository, artifacts, mapper);
            assertThat(candidateRepository.adjudicatedSources(projectId, target.id(), regressionWave).collectList().block(WAIT)).isEmpty();
            for (String role : List.of("REVIEWER_A", "REVIEWER_B", "ADJUDICATOR")) {
                boolean adjudication = role.equals("ADJUDICATOR");
                var assignment = regressionReviews.claim(projectId, target.id(), adjudication,
                    principal(configured, role).principalGrantId()).block(WAIT);
                assertThat(assignment).isNotNull();
                assertThat(assignment.waveId()).isEqualTo(regressionWave);
                assertThat(assignment.totalInDataset()).isEqualTo(1);
                assertThat(assignment.inputPreview()).contains("Synthetic regression title")
                    .doesNotContain("PRIVATE_AUTHOR_SUGGESTION");
                assertThat(assignment.blind()).isEqualTo(!adjudication);
                assertThat(assignment.primaryVotes()).hasSize(adjudication ? 2 : 0);
                var vote = regressionReviews.submit(projectId, target.id(), assignment.unitId(), adjudication,
                    assignment.assignmentRevision(), assignment.leaseToken(), role.equals("REVIEWER_B") ? "FAIL" : "PASS",
                    "Synthetic regression review with explicit disagreement resolved by adjudicator.",
                    "regression-vote-" + role, UUID.randomUUID(),
                    execution(configured, role, "regression-vote", hash(assignment.inputPreview()))).block(WAIT);
                assertThat(vote).isNotNull();
                if (adjudication) assertThat(vote.unitState()).isEqualTo("ADJUDICATED");
            }
            var adjudicatedSources = candidateRepository.adjudicatedSources(projectId, target.id(), regressionWave).collectList().block(WAIT);
            assertThat(adjudicatedSources).hasSize(1);
            assertThat(adjudicatedSources.getFirst().candidateId()).isEqualTo(candidateId);
            assertThat(adjudicatedSources.getFirst().finalLabel()).isEqualTo("PASS");
            assertThat(adjudicatedSources.getFirst().artifactHash()).isEqualTo(regressionArtifactHash);
            for (String role : List.of("REVIEWER_A")) {
                UUID finalizationReceipt = UUID.randomUUID();
                var receiptCall = database.sql("""
                        SELECT push_quality_golden_record_ai_execution_v771(
                            :receipt, :dataset, :project, :code, :grant, 'FINALIZE_REGRESSION',
                            :wave, :input, :output, 'synthetic-finalization-authority', 'DECLARED',
                            :operator, :fingerprint, :key, clock_timestamp()) AS id
                        """).bind("receipt", finalizationReceipt).bind("dataset", target.id()).bind("project", projectId)
                    .bind("code", target.evaluatorCode()).bind("grant", principal(configured, role).principalGrantId())
                    .bind("wave", regressionWave).bind("input", regression.selectionHash()).bind("output", hash("future-regression-revision"))
                    .bind("operator", operator).bind("fingerprint", hash("finalization-authority-" + role))
                    .bind("key", hash("finalization-authority-key-" + role))
                    .map((row, ignored) -> row.get("id", UUID.class)).one();
                if (role.equals("CURATOR")) assertThat(receiptCall.block(WAIT)).isEqualTo(finalizationReceipt);
                else assertThatThrownBy(() -> receiptCall.block(WAIT))
                    .isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
            }
            assertThat(candidateRepository.adjudicatedSources(UUID.randomUUID(), target.id(), regressionWave).collectList().block(WAIT)).isEmpty();
            var reviewedWave = annotationRepository.findWave(projectId, target.id(), regressionWave).block(WAIT);
            var finalization = new PushGoldenDatasetAnnotationPort.FinalizeRegression(projectId, target.id(), regressionWave,
                reviewedWave.aggregateRevision(), UUID.randomUUID(), UUID.randomUUID(), List.of(new PushGoldenDatasetAnnotationPort.RegressionItem(
                adjudicatedSources.getFirst(), new com.svedentsov.qa.pushquality.dataset.domain.PushDatasetContracts.PushInput(
                "Synthetic regression title", "Synthetic regression body", "und", "PUSH", "GOLDEN_REGRESSION"))),
                hash("synthetic-regression-revision"), hash("synthetic-finalization-command"), hash("synthetic-finalization-key"), operator,
                Instant.now(), execution(configured, "CURATOR", "finalize-regression", reviewedWave.selectionHash()));
            database.sql("""
                CREATE FUNCTION fixture_reject_regression_link() RETURNS trigger LANGUAGE plpgsql AS $$
                BEGIN RAISE EXCEPTION 'Synthetic finalization fault' USING ERRCODE='23514'; END $$
                """).fetch().rowsUpdated().block(WAIT);
            database.sql("""
                CREATE TRIGGER z_fixture_reject_regression_link BEFORE INSERT ON push_quality_golden_regression_revisions
                FOR EACH ROW EXECUTE FUNCTION fixture_reject_regression_link()
                """).fetch().rowsUpdated().block(WAIT);
            try {
                assertThatThrownBy(() -> annotationRepository.finalizeRegression(finalization).block(WAIT))
                    .isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
                assertThat(database.sql("SELECT count(*) AS n FROM push_quality_datasets WHERE id=:id")
                    .bind("id", finalization.datasetId()).map((row, ignored) -> row.get("n", Long.class)).one().block(WAIT)).isZero();
                assertThat(database.sql("SELECT count(*) AS n FROM push_quality_golden_ai_execution_receipts WHERE id=:id")
                    .bind("id", finalization.aiExecution().receiptId()).map((row, ignored) -> row.get("n", Long.class)).one().block(WAIT)).isZero();
                assertThat(annotationRepository.findWave(projectId, target.id(), regressionWave).block(WAIT).aggregateRevision())
                    .isEqualTo(reviewedWave.aggregateRevision());
                assertThat(database.sql("SELECT status FROM push_quality_golden_execution_candidates WHERE id=:id")
                    .bind("id", candidateId).map((row, ignored) -> row.get("status", String.class)).one().block(WAIT)).isEqualTo("PENDING_REVIEW");
            } finally {
                database.sql("DROP TRIGGER z_fixture_reject_regression_link ON push_quality_golden_regression_revisions")
                    .fetch().rowsUpdated().block(WAIT);
                database.sql("DROP FUNCTION fixture_reject_regression_link()").fetch().rowsUpdated().block(WAIT);
            }
            var finalizationService = new com.svedentsov.qa.pushquality.evaluatorquality.application.PushGoldenRegressionFinalizationService(
                projects, permissions, annotationRepository, candidateRepository, artifacts, mapper);
            var concurrentFinalizations = reactor.core.publisher.Flux.range(0, 16).flatMap(index ->
                finalizationService.finalizeWave(projectId, target.id(), regressionWave, reviewedWave.aggregateRevision(),
                    "synthetic-service-finalization-key", finalization.aiExecution()), 8).collectList().block(WAIT);
            assertThat(concurrentFinalizations).hasSize(16);
            assertThat(concurrentFinalizations.stream().filter(value -> !value.replay()).count()).isEqualTo(1);
            assertThat(concurrentFinalizations.stream().map(PushGoldenDatasetAnnotationPort.RegressionRevision::revisionId).distinct().count()).isEqualTo(1);
            var finalized = concurrentFinalizations.getFirst();
            assertThat(finalized).isNotNull();
            assertThat(finalized.revisionId()).isNotNull();
            var replayedFinalization = finalizationService.finalizeWave(projectId, target.id(), regressionWave, reviewedWave.aggregateRevision(),
                "synthetic-service-finalization-key", finalization.aiExecution()).block(WAIT);
            assertThat(replayedFinalization.replay()).isTrue();
            assertThat(replayedFinalization.revisionId()).isEqualTo(finalized.revisionId());
            // Force the interleaving: revision lookup observed absence before
            // another transaction committed; every subsequent read is real PG.
            var racedAnnotations = mock(PushGoldenDatasetAnnotationPort.class,
                org.mockito.AdditionalAnswers.delegatesTo(annotationRepository));
            org.mockito.Mockito.doReturn(Mono.empty(),
                    annotationRepository.findRegressionRevision(projectId, target.id(), regressionWave))
                .when(racedAnnotations).findRegressionRevision(projectId, target.id(), regressionWave);
            var racedService = new PushGoldenRegressionFinalizationService(projects, permissions,
                racedAnnotations, candidateRepository, artifacts, mapper);
            var racedReplay = racedService.finalizeWave(projectId, target.id(), regressionWave,
                reviewedWave.aggregateRevision(), "synthetic-service-finalization-key", finalization.aiExecution()).block(WAIT);
            assertThat(racedReplay.replay()).isTrue();
            assertThat(racedReplay.revisionId()).isEqualTo(finalized.revisionId());
            org.mockito.Mockito.doReturn(Mono.empty(),
                    annotationRepository.findRegressionRevision(projectId, target.id(), regressionWave))
                .when(racedAnnotations).findRegressionRevision(projectId, target.id(), regressionWave);
            assertThatThrownBy(() -> racedService.finalizeWave(projectId, target.id(), regressionWave,
                reviewedWave.aggregateRevision(), "different-service-finalization-key", finalization.aiExecution()).block(WAIT))
                .isInstanceOf(PushQualityFailure.class)
                .hasMessage("GOLDEN_REGRESSION_FINALIZATION_IDEMPOTENCY_CONFLICT");
            org.mockito.Mockito.doReturn(Mono.empty()).when(racedAnnotations)
                .findRegressionRevision(projectId, target.id(), regressionWave);
            assertThatThrownBy(() -> racedService.finalizeWave(projectId, target.id(), regressionWave,
                reviewedWave.aggregateRevision(), "synthetic-service-finalization-key", finalization.aiExecution()).block(WAIT))
                .isInstanceOf(PushQualityFailure.class)
                .hasMessage("GOLDEN_REGRESSION_REVIEW_INCOMPLETE_OR_STALE");
            var restoredRevision = finalizationService.findRevision(projectId, target.id(), regressionWave).block(WAIT);
            assertThat(restoredRevision.revisionId()).isEqualTo(finalized.revisionId());
            assertThat(restoredRevision.datasetId()).isEqualTo(finalized.datasetId());
            assertThat(restoredRevision.contentHash()).isEqualTo(finalized.contentHash());
            var deniedPermissions = mock(PermissionDecisionService.class);
            var unreadAnnotations = mock(PushGoldenDatasetAnnotationPort.class);
            when(deniedPermissions.require(com.svedentsov.qa.iam.domain.IamPermissionCatalog.PUSH_QUALITY_EVALUATION_READ))
                .thenReturn(Mono.error(new org.springframework.security.access.AccessDeniedException("Synthetic read denial")));
            var deniedReadService = new PushGoldenRegressionFinalizationService(projects, deniedPermissions,
                unreadAnnotations, candidateRepository, artifacts, mapper);
            assertThatThrownBy(() -> deniedReadService.findRevision(projectId, target.id(), regressionWave).block(WAIT))
                .isInstanceOf(org.springframework.security.access.AccessDeniedException.class);
            org.mockito.Mockito.verifyNoInteractions(unreadAnnotations);
            assertThatThrownBy(() -> finalizationService.findRevision(projectId, UUID.randomUUID(), regressionWave).block(WAIT))
                .isInstanceOf(PushQualityFailure.class).hasMessage("GOLDEN_REGRESSION_REVISION_NOT_FOUND");
            var revisionClient = org.springframework.test.web.reactive.server.WebTestClient.bindToController(
                    new com.svedentsov.qa.pushquality.evaluatorquality.api.PushGoldenRegressionFinalizationController(
                        finalizationService, mock(com.svedentsov.qa.pushquality.evaluatorquality.api.PushEvaluatorQualityCapabilitiesService.class)))
                .build();
            revisionClient.get().uri("/api/v1/projects/" + projectId + "/push-quality/golden-datasets/" + target.id()
                    + "/regression-waves/" + regressionWave + "/revision").exchange().expectStatus().isOk()
                .expectHeader().valueEquals("Cache-Control", "no-store")
                .expectBody().jsonPath("$.revisionId").isEqualTo(finalized.revisionId().toString())
                .jsonPath("$.contentHash").isEqualTo(finalized.contentHash());
            assertThat(database.sql("""
                SELECT status,revision,control_eligible,source_classification FROM push_quality_golden_execution_candidates WHERE id=:id
                """).bind("id", candidateId).map((row, ignored) -> {
                assertThat(row.get("revision", Long.class)).isEqualTo(2L);
                assertThat(row.get("control_eligible", Boolean.class)).isFalse();
                assertThat(row.get("source_classification", String.class)).isEqualTo("EXECUTION_DERIVED");
                return row.get("status", String.class);
            }).one().block(WAIT)).isEqualTo("APPROVED");
            assertThat(annotationRepository.findWave(projectId, target.id(), regressionWave).block(WAIT).status()).isEqualTo("READY");
            assertThat(database.sql("SELECT purpose FROM push_quality_dataset_revisions WHERE id=:id")
                .bind("id", finalized.revisionId()).map((row, ignored) -> row.get("purpose", String.class)).one().block(WAIT)).isEqualTo("REGRESSION");
            assertThat(database.sql("SELECT input_snapshot->>'campaignContext' AS context FROM push_quality_dataset_revision_items WHERE revision_id=:id")
                .bind("id", finalized.revisionId()).map((row, ignored) -> row.get("context", String.class)).one().block(WAIT))
                .isEqualTo("  Synthetic campaign context\nwith original whitespace  ");
            assertThat(database.sql("SELECT campaign_context FROM push_quality_dataset_items WHERE dataset_id=:id")
                .bind("id", finalized.datasetId()).map((row, ignored) -> row.get("campaign_context", String.class)).one().block(WAIT))
                .isEqualTo("  Synthetic campaign context\nwith original whitespace  ");
            String revisionInput = database.sql("SELECT input_snapshot::text AS input FROM push_quality_dataset_revision_items WHERE revision_id=:id")
                .bind("id", finalized.revisionId()).map((row, ignored) -> row.get("input", String.class)).one().block(WAIT);
            var preparedRegression = new com.svedentsov.qa.pushquality.application.PushEvaluatorInputMaterializer(new ApacheCommonsPushCsvParser(), mapper)
                .prepare(new com.svedentsov.qa.pushquality.dataset.application.PushDatasetInputProjectionPort.InputSnapshot(
                    projectId, finalized.datasetId(), finalized.revisionId(), adjudicatedSources.getFirst().unitId(), 1, 1, revisionInput));
            // Persist exact source text; execution follows the existing SemanticContentItem edge-trimming contract.
            assertThat(preparedRegression.preview().content().campaignContext()).isEqualTo("Synthetic campaign context\nwith original whitespace");
            assertThat(annotationRepository.findCurrentWave(projectId, target.id()).block(WAIT)).isNull();
            assertThat(database.sql("SELECT current_wave_number FROM push_quality_golden_datasets WHERE id=:id")
                .bind("id", target.id()).map((row, ignored) -> row.get("current_wave_number", Integer.class))
                .one().block(WAIT)).isZero();
        }
        var annotations = new PushGoldenDatasetAnnotationService(projects, permissions, annotationRepository, artifacts, mapper);
        if (scenario == Scenario.NATIVE_ADMISSION_CONTROL_IMPORTED) {
            // Fault injection: emulate an incomplete INSERT ... SELECT, without
            // weakening production constraints or altering the frozen registry.
            database.sql("""
                CREATE FUNCTION fixture_skip_reviewer_b() RETURNS trigger LANGUAGE plpgsql AS $$
                BEGIN IF NEW.assignment_role='REVIEWER_B' THEN RETURN NULL; END IF; RETURN NEW; END $$
                """).fetch().rowsUpdated().block(WAIT);
            database.sql("""
                CREATE TRIGGER z_fixture_skip_reviewer_b BEFORE INSERT ON push_quality_golden_dataset_assignments
                FOR EACH ROW EXECUTE FUNCTION fixture_skip_reviewer_b()
                """).fetch().rowsUpdated().block(WAIT);
            try {
                assertThatThrownBy(() -> annotations.startWave(projectId, target.id(), frozen.aggregateRevision(), 120,
                    "incomplete-assignment-wave", UUID.randomUUID(),
                    execution(configured, "CURATOR", "incomplete-wave", configured.authorityManifestHash())).block(WAIT))
                    .isInstanceOf(PushQualityFailure.class)
                    .hasMessageContaining("GOLDEN_DATASET_REVIEWER_ASSIGNMENTS_INCOMPLETE");
                assertThat(annotationRepository.findCurrentWave(projectId, target.id()).block(WAIT)).isNull();
                assertThat(database.sql("SELECT count(*) AS n FROM push_quality_golden_dataset_annotation_units WHERE golden_dataset_id=:id AND execution_candidate_id IS NULL")
                    .bind("id", target.id()).map((row, ignored) -> row.get("n", Long.class)).one().block(WAIT)).isZero();
            } finally {
                database.sql("DROP TRIGGER z_fixture_skip_reviewer_b ON push_quality_golden_dataset_assignments")
                    .fetch().rowsUpdated().block(WAIT);
                database.sql("DROP FUNCTION fixture_skip_reviewer_b()")
                    .fetch().rowsUpdated().block(WAIT);
            }
        }
        if (scenario == Scenario.NATIVE_WAVE_FORKED) {
            GoldenWorkerFork.verifyCrash(releaseDatabase, releaseTransactions, mapper, projects, permissions, projectId, programId,
                "r2dbc:postgresql://qa_runtime:qa-runtime-test@" + postgres.getHost() + ":" + postgres.getMappedPort(5432) + "/push_golden_repository");
            return;
        }
        if (scenario == Scenario.NATIVE_ADMISSION_CONTROL_IMPORTED || scenario.name().startsWith("NATIVE_ADMISSION")) {
            NativeGoldenAdmissionFixture.run(releaseDatabase, releaseTransactions, mapper, projects, permissions,
                projectId, programId, target.id(), sourceCount, scenario == Scenario.NATIVE_ADMISSION_CONTROL_IMPORTED || scenario == Scenario.NATIVE_ADMISSION_MATERIALIZE
                    || scenario.name().startsWith("NATIVE_ADMISSION_CONTROL"), scenario == Scenario.NATIVE_ADMISSION_CONTROL_IMPORTED || scenario.name().startsWith("NATIVE_ADMISSION_CONTROL"),
                scenario == Scenario.NATIVE_ADMISSION_CONTROL_MISMATCH, false, database,
                scenario == Scenario.NATIVE_ADMISSION_CONTROL_RECOVERY ? "PROVEN" : scenario == Scenario.NATIVE_ADMISSION_CONTROL_UNPROVEN ? "UNPROVEN" :
                                                                                    scenario == Scenario.NATIVE_ADMISSION_CONTROL_EXECUTION_RECOVERY ? "EXECUTION" :
                                                                                    scenario == Scenario.NATIVE_ADMISSION_CONTROL_EXECUTION_RECOVERY_DRAFT ? "EXECUTION_DRAFT" :
                                                                                    scenario == Scenario.NATIVE_ADMISSION_CONTROL_PUBLICATION_FORK ? "PUBLICATION_FORK:r2dbc:postgresql://qa_runtime:qa-runtime-test@"
                                                                                                                                                     + postgres.getHost() + ":" + postgres.getMappedPort(5432) + "/push_golden_repository" : null,
                scenario == Scenario.NATIVE_ADMISSION_CONTROL_ROW_CONSUMER);
            return;
        }
        var wave = annotations.startWave(projectId, target.id(), frozen.aggregateRevision(), 120,
            "ai-manifest-start-labeling-wave", UUID.randomUUID(),
            execution(configured, "CURATOR", "wave", configured.authorityManifestHash())).block(WAIT);
        assertThat(wave).isNotNull();
        assertThat(wave.sourcePurpose()).isEqualTo(PushGoldenDatasetAnnotationPort.SourcePurpose.INDEPENDENT_SOURCE);
        if (scenario == Scenario.NATIVE_PACKET_CLAIMS) {
            verifyNativePacketClaims(database, transactions, annotationRepository,
                projectId, programId, target.id(), wave.id(), operator,
                principal(configured, "REVIEWER_A").principalGrantId(),
                principal(configured, "REVIEWER_B").principalGrantId());
            return;
        }
        if (scenario == Scenario.NATIVE_PACKET_EXECUTION) {
            NativeGoldenReviewPacketFixture.run(database, transactions, mapper, projectId, programId,
                target, wave.id(), operator, principal(configured, "REVIEWER_A").principalGrantId(),
                configured.authorityManifestHash(), releaseDatabase, releaseTransactions);
            return;
        }
        if (scenario.name().startsWith("NATIVE_WAVE_")) {
            NativeGoldenReviewWaveFixture.run(database, releaseDatabase, releaseTransactions, mapper, projectId, programId, target.id(),
                wave.id(), operator, NativeGoldenReviewWaveFixture.Behavior.valueOf(scenario.name().substring("NATIVE_WAVE_".length())),
                new PushGoldenDatasetAnnotationService(projects, permissions,
                    new PostgresPushGoldenDatasetAnnotationRepository(releaseDatabase, mapper, releaseTransactions),
                    new PostgresPushQualityDatasetArtifactStore(releaseDatabase), mapper), projects, permissions);
            return;
        }
        if (scenario == Scenario.NATIVE_ADMISSION_CONTROL_IMPORTED) {
            var regressionReads = new com.svedentsov.qa.pushquality.evaluatorquality.application.PushGoldenRegressionWaveService(
                projects, permissions, annotationRepository, new PostgresPushGoldenExecutionCandidateRepository(database, transactions), mapper);
            UUID independentWaveId = wave.id();
            assertThatThrownBy(() -> regressionReads.find(projectId, target.id(), independentWaveId).block(WAIT))
                .isInstanceOf(PushQualityFailure.class).hasMessageContaining("GOLDEN_REGRESSION_WAVE_NOT_FOUND");
        }
        Map<UUID, String> labels = new HashMap<>();
        for (String role : List.of("REVIEWER_A", "REVIEWER_B")) {
            UUID grant = principal(configured, role).principalGrantId();
            for (int index = 0; index < 120; index++) {
                var assignment = annotations.claim(projectId, target.id(), false, grant).block(WAIT);
                assertThat(assignment).isNotNull();
                assertThat(assignment.blind()).isTrue();
                assertThat(assignment.primaryVotes()).isEmpty();
                String label = "REVIEWER_A".equals(role) ? !multiWave && index < 60 ? "PASS" : "FAIL" : labels.get(assignment.unitId());
                assertThat(label).isNotNull();
                labels.put(assignment.unitId(), label);
                var vote = annotations.submit(projectId, target.id(), assignment.unitId(), false,
                    assignment.assignmentRevision(), assignment.leaseToken(), label,
                    "Deterministic independent fixture reviewer answer for this exact input.",
                    "ai-manifest-vote-" + role + "-" + index, UUID.randomUUID(),
                    execution(configured, role, "vote-" + index, hash(assignment.inputPreview()))).block(WAIT);
                assertThat(vote).isNotNull();
            }
        }
        var annotated = datasets.find(projectId, target.id()).block(WAIT);
        var finalWave = annotations.currentWave(projectId, target.id()).block(WAIT);
        var readiness = annotations.assessReadiness(projectId, target.id(), wave.id(),
            annotated.aggregateRevision(), finalWave.aggregateRevision(), "ai-manifest-assess-readiness", UUID.randomUUID(),
            execution(configured, "CURATOR", "readiness", wave.selectionHash())).block(WAIT);
        assertThat(readiness).isNotNull();
        if (multiWave) {
            assertThat(readiness.status()).isEqualTo("INSUFFICIENT_EVIDENCE");
            wave = annotations.startWave(projectId, target.id(), readiness.datasetRevision(), 60,
                "ai-manifest-second-labeling-wave", UUID.randomUUID(),
                execution(configured, "CURATOR", "second-wave", configured.authorityManifestHash())).block(WAIT);
            assertThat(wave.waveNumber()).isEqualTo(2);
            for (String role : List.of("REVIEWER_A", "REVIEWER_B")) {
                for (int index = 0; index < 60; index++) {
                    var assignment = annotations.claim(projectId, target.id(), false, principal(configured, role).principalGrantId()).block(WAIT);
                    assertThat(assignment.waveId()).isEqualTo(wave.id());
                    annotations.submit(projectId, target.id(), assignment.unitId(), false, assignment.assignmentRevision(),
                        assignment.leaseToken(), "PASS", "Technical independent second-wave decision.",
                        "ai-manifest-second-vote-" + role + "-" + index, UUID.randomUUID(),
                        execution(configured, role, "second-vote-" + index, hash(assignment.inputPreview()))).block(WAIT);
                }
            }
            annotated = datasets.find(projectId, target.id()).block(WAIT);
            finalWave = annotations.currentWave(projectId, target.id()).block(WAIT);
            readiness = annotations.assessReadiness(projectId, target.id(), wave.id(), annotated.aggregateRevision(),
                finalWave.aggregateRevision(), "ai-manifest-second-readiness", UUID.randomUUID(),
                execution(configured, "CURATOR", "second-readiness", wave.selectionHash())).block(WAIT);
            assertThat(database.sql("SELECT count(DISTINCT wave_id) AS n FROM push_quality_golden_dataset_annotation_units WHERE golden_dataset_id=:id")
                .bind("id", target.id()).map((row, ignored) -> row.get("n", Long.class)).one().block(WAIT)).isEqualTo(2);
        }
        assertThat(readiness.status()).isEqualTo("READY");
        if (scenario.name().startsWith("NATIVE_READY_")) {
            NativeGoldenAdmissionFixture.run(releaseDatabase, releaseTransactions, mapper, projects, permissions,
                projectId, programId, target.id(), sourceCount, true, false, false, true, database, null, false);
            return;
        }
        throw new IllegalStateException("Unhandled native scenario: " + scenario);
    }

    private static boolean requiresHumanSourceIntentFidelity(Scenario scenario) {
        return scenario == Scenario.NATIVE_WAVE_SCHEDULED
            || scenario.name().startsWith("NATIVE_ADMISSION")
            || scenario.name().startsWith("NATIVE_READY_");
    }

    private static void assertAiOnlyNativeReadinessIsFailClosed(DatabaseClient database,
                                                                R2dbcTransactionManager transactions, ObjectMapper mapper,
                                                                PushProjectScopeAuthorizer projects, PermissionDecisionService permissions,
                                                                PostgresPushGoldenDatasetAnnotationRepository annotations,
                                                                UUID projectId, UUID programId, UUID datasetId, String evaluatorCode, long datasetRevision,
                                                                PushGoldenAiAuthorityPort.ConfiguredAuthority authority) {
        var lifecycle = new PushGoldenDatasetAnnotationService(projects, permissions, annotations,
            new PostgresPushQualityDatasetArtifactStore(database), mapper);
        var wave = lifecycle.startWave(projectId, datasetId, datasetRevision, 120,
                "ai-manifest-source-intent-gated-wave", UUID.randomUUID(),
                execution(authority, "CURATOR", "wave", authority.authorityManifestHash()))
            .block(WAIT);
        assertThat(wave).isNotNull();

        var sourceIntentFidelity = new PushGoldenSourceIntentFidelityService(
            new PostgresPushGoldenSourceIntentFidelityRepository(database, transactions));
        assertThatThrownBy(() -> sourceIntentFidelity.require(new PushGoldenSourceIntentFidelity.Scope(
            projectId, programId, datasetId, evaluatorCode, wave.id())).block(WAIT))
            .hasMessage(PushGoldenSourceIntentFidelity.FAILURE_CODE);

        assertThat(database.sql("SELECT count(*) AS n FROM push_quality_golden_dataset_readiness_assessments WHERE golden_dataset_id=:id")
            .bind("id", datasetId).map((row, ignored) -> row.get("n", Long.class)).one().block(WAIT)).isZero();
        assertThat(database.sql("SELECT count(*) AS n FROM push_quality_golden_dataset_release_candidates WHERE golden_dataset_id=:id")
            .bind("id", datasetId).map((row, ignored) -> row.get("n", Long.class)).one().block(WAIT)).isZero();
        assertThat(database.sql("SELECT count(*) AS n FROM push_quality_golden_dataset_ai_control_evidence WHERE golden_dataset_id=:id")
            .bind("id", datasetId).map((row, ignored) -> row.get("n", Long.class)).one().block(WAIT)).isZero();
        assertThat(database.sql("SELECT count(*) AS n FROM push_quality_golden_inference_operations WHERE golden_dataset_id=:id")
            .bind("id", datasetId).map((row, ignored) -> row.get("n", Long.class)).one().block(WAIT)).isZero();
    }

    private static PushArtifactStorePort inMemoryArtifacts(UUID projectId, ObjectMapper mapper) throws Exception {
        var artifacts = mock(PushArtifactStorePort.class);
        Map<UUID, NormalizedContent> sources = new java.util.concurrent.ConcurrentHashMap<>();
        when(artifacts.storeGoldenDatasetImport(eq(projectId), any(), any(), any())).thenAnswer(call -> {
            byte[] content = call.getArgument(3);
            String sha = java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(content));
            return Mono.just(new StoredArtifact("pushquality://projects/" + projectId + "/golden-datasets/"
                + call.getArgument(1) + "/imports/" + call.getArgument(2), sha, content.length));
        });
        when(artifacts.storeGoldenDatasetSource(eq(projectId), any(), any(), any())).thenAnswer(call -> {
            UUID id = call.getArgument(2);
            NormalizedContent content = call.getArgument(3);
            sources.put(id, content);
            return Mono.just(new StoredArtifact("pushquality://projects/" + projectId + "/golden-datasets/"
                + call.getArgument(1) + "/source/" + id, PushContentFingerprints.normalizedContentHash(content),
                mapper.writeValueAsBytes(content).length));
        });
        when(artifacts.readGoldenDatasetSource(eq(projectId), any(), any(), anyString())).thenAnswer(call ->
            Mono.justOrEmpty(sources.get((UUID) call.getArgument(2))));
        return artifacts;
    }

    private static byte[] independentSourceCsv(int sourceCount) {
        StringBuilder csv = new StringBuilder("id,insight_title,insight_description,push_title,push_text\n");
        for (int index = 0; index < sourceCount; index++) {
            String token = "" + (char) ('a' + index / 26) + (char) ('a' + index % 26);
            csv.append("source-").append(index).append(',')
                .append("Insightalpha").append(token).append(" Insightbeta").append(token).append(',')
                .append("Insightsigma").append(token).append(" Insightomega").append(token).append(',')
                .append("Sourcealpha").append(token).append(" Sourcebeta").append(token).append(',')
                .append("Sourcesigma").append(token).append(" Sourceomega").append(token).append('\n');
        }
        return csv.toString().getBytes(StandardCharsets.UTF_8);
    }

    static PushGoldenAiAuthorityPort.Principal principal(PushGoldenAiAuthorityPort.ConfiguredAuthority authority, String role) {
        return authority.principals().stream().filter(value -> role.equals(value.workflowRole())).findFirst().orElseThrow();
    }

    private static PushGoldenAiExecution execution(PushGoldenAiAuthorityPort.ConfiguredAuthority authority,
                                                   String role, String subject, String inputHash) {
        return new PushGoldenAiExecution(UUID.nameUUIDFromBytes((authority.goldenDatasetId() + "|" + role + "|" + subject)
            .getBytes(StandardCharsets.UTF_8)), principal(authority, role).principalGrantId(),
            "ai-manifest-fixture-" + subject, inputHash, "DECLARED");
    }

    private static String hash(String value) {
        return PushEvaluatorQualityPolicyService.sha256Text(value);
    }

    private static void verifyNativePacketClaims(DatabaseClient database,
                                                 R2dbcTransactionManager transactions, PostgresPushGoldenDatasetAnnotationRepository annotations,
                                                 UUID projectId, UUID programId, UUID datasetId, UUID waveId, UUID operator,
                                                 UUID reviewerA, UUID reviewerB) {
        var ids = database.sql("""
                SELECT assignment.id FROM push_quality_golden_dataset_assignments assignment
                JOIN push_quality_golden_dataset_annotation_units unit ON unit.id=assignment.unit_id
                WHERE assignment.wave_id=:wave AND assignment.assignment_role='REVIEWER_A'
                ORDER BY unit.ordinal, assignment.id LIMIT 3
                """).bind("wave", waveId).map((row, ignored) -> row.get("id", UUID.class))
            .all().collectList().block(WAIT);
        assertThat(ids).hasSize(3);
        var desired = ids.subList(1, 3);
        int datasetCount = database.sql("SELECT count(*)::INTEGER AS n FROM push_quality_golden_datasets WHERE program_id=:program")
            .bind("program", programId).map((row, ignored) -> row.get("n", Integer.class)).one().block(WAIT);
        var runs = new PostgresPushGoldenPipelineRunRepository(database, transactions);
        var now = Instant.now();
        var run = runs.startOrResume(new PushGoldenPipelineRunPort.StartCommand(
            UUID.randomUUID(), projectId, programId, hash("native-packet-config"), hash("native-packet-request"),
            hash("native-packet-key"), "native-packet-fixture", UUID.randomUUID(), datasetCount,
            now, now.plusSeconds(300))).block(WAIT);
        var lease = new PushGoldenInferencePort.Lease(projectId, programId, run.id(),
            run.workerId(), run.fencingToken(), run.fenceGeneration());
        var command = new PushGoldenDatasetAnnotationPort.ClaimAssignment(projectId, datasetId, operator,
            false, hash("native-packet-lease"), Duration.ofMinutes(5), now, reviewerA);
        var before = assignmentMetadata(database, waveId);

        assertThatThrownBy(() -> annotations.claimExactPacket(lease, command,
            List.of(desired.getFirst(), UUID.randomUUID())).block(WAIT))
            .isInstanceOf(PushQualityFailure.class).hasMessage("GOLDEN_NATIVE_PACKET_ASSIGNMENT_UNAVAILABLE");
        assertThat(assignmentMetadata(database, waveId)).as("the whole failed packet rolls back").isEqualTo(before);
        assertThatThrownBy(() -> annotations.claimExactPacket(lease, command,
            List.of(desired.getFirst(), desired.getFirst())).block(WAIT))
            .isInstanceOf(PushQualityFailure.class).hasMessage("GOLDEN_NATIVE_PACKET_CLAIM_INVALID");
        var stale = new PushGoldenInferencePort.Lease(projectId, programId, run.id(),
            run.workerId(), run.fencingToken(), run.fenceGeneration() + 1);
        assertThatThrownBy(() -> annotations.claimExactPacket(stale, command, desired).block(WAIT))
            .isInstanceOf(PushQualityFailure.class).hasMessage("GOLDEN_NATIVE_PACKET_OWNER_LOST");
        var otherRole = new PushGoldenDatasetAnnotationPort.ClaimAssignment(projectId, datasetId, operator,
            false, command.leaseTokenHash(), command.leaseDuration(), now, reviewerB);
        assertThatThrownBy(() -> annotations.claimExactPacket(lease, otherRole, desired).block(WAIT))
            .isInstanceOf(PushQualityFailure.class).hasMessage("GOLDEN_NATIVE_PACKET_ASSIGNMENT_UNAVAILABLE");
        assertThat(assignmentMetadata(database, waveId)).as("invalid role and fence never mutate assignments").isEqualTo(before);

        var claimed = annotations.claimExactPacket(lease, command, desired).block(WAIT);
        assertThat(claimed).extracting(PushGoldenDatasetAnnotationPort.Assignment::id).containsExactlyElementsOf(desired);
        assertThat(claimed).allSatisfy(value -> {
            assertThat(value.projectId()).isEqualTo(projectId);
            assertThat(value.goldenDatasetId()).isEqualTo(datasetId);
            assertThat(value.role()).isEqualTo("REVIEWER_A");
        });
        var after = assignmentMetadata(database, waveId);
        assertThat(after.stream().filter(row -> "CLAIMED".equals(row.get("status"))).count()).isEqualTo(2);
        assertThat(after.stream().filter(row -> ids.getFirst().equals(row.get("id"))).findFirst().orElseThrow().get("status"))
            .as("exact packet never consumes the unrelated head of the singleton queue").isEqualTo("AVAILABLE");
        var resumed = new PushGoldenDatasetAnnotationPort.ClaimAssignment(projectId, datasetId, operator,
            false, hash("native-packet-resumed-lease"), Duration.ofMinutes(5), Instant.now(), reviewerA);
        assertThat(annotations.claimExactPacket(lease, resumed, desired).block(WAIT))
            .extracting(PushGoldenDatasetAnnotationPort.Assignment::id).containsExactlyElementsOf(desired);
        assertThat(assignmentMetadata(database, waveId).stream().filter(row -> "CLAIMED".equals(row.get("status"))).count())
            .as("reclaim retains the same two assignment identities").isEqualTo(2);
    }

    private static List<Map<String, Object>> assignmentMetadata(DatabaseClient database, UUID waveId) {
        return database.sql("""
            SELECT id, status, aggregate_revision FROM push_quality_golden_dataset_assignments
            WHERE wave_id=:wave ORDER BY id
            """).bind("wave", waveId).map((row, ignored) -> Map.<String, Object>of(
            "id", row.get("id", UUID.class), "status", row.get("status", String.class),
            "revision", row.get("aggregate_revision", Long.class))).all().collectList().block(WAIT);
    }

}
