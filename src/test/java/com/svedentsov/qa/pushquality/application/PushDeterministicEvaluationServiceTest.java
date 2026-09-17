package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.integration.platform.scoring.PushSoftScoringAdapter;

import com.svedentsov.qa.agentops.domain.scoring.service.HardGateEvaluator;
import com.svedentsov.qa.agentops.domain.scoring.service.MetricAggregationService;
import com.svedentsov.qa.agentops.domain.scoring.service.MetricNormalizationService;
import com.svedentsov.qa.agentops.domain.scoring.service.MetricThresholdEvaluator;
import com.svedentsov.qa.agentops.domain.scoring.service.ScoringEngine;
import com.svedentsov.qa.agentops.domain.scoring.service.VerdictResolver;
import com.svedentsov.qa.pushquality.application.port.evaluation.PushEvaluationRepositoryPort;
import com.svedentsov.qa.pushquality.domain.PushContentFingerprints;
import com.svedentsov.qa.pushquality.domain.PushCorrectedRunContracts
        .SelectedCorrection;
import com.svedentsov.qa.pushquality.domain.PushEvaluationAggregationContracts.BatchRow;
import com.svedentsov.qa.pushquality.domain.PushEvaluationAggregationContracts.Verdict;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.InputSchemaSnapshot;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.RunStatus;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.RunType;
import com.svedentsov.qa.pushquality.domain.PushEvaluationPersistenceContracts.BatchFacts;
import com.svedentsov.qa.pushquality.domain.PushEvaluationPersistenceContracts
        .BatchSemanticContext;
import com.svedentsov.qa.pushquality.domain.PushEvaluationPersistenceContracts.ContentMeasurements;
import com.svedentsov.qa.pushquality.domain.PushEvaluationPersistenceContracts.EvaluationContext;
import com.svedentsov.qa.pushquality.domain.PushEvaluationPersistenceContracts.PersistedRowEvaluation;
import com.svedentsov.qa.pushquality.domain.PushEvaluationPersistenceContracts
        .ReusableSemanticResultSnapshot;
import com.svedentsov.qa.pushquality.domain.PushRowDetailContracts
        .CacheStatus;
import com.svedentsov.qa.pushquality.domain.PushRowDetailContracts
        .SemanticCachePolicy;
import com.svedentsov.qa.pushquality.domain.PushRowEvaluationContracts
        .SemanticCompletion;
import com.svedentsov.qa.pushquality.domain.PushRowEvaluationContracts
        .SemanticVersionSnapshot;
import com.svedentsov.qa.pushquality.domain.PushEvaluationWorkContracts.ClaimedJob;
import com.svedentsov.qa.pushquality.domain.PushExactDuplicateAnalyzer.CorpusRow;
import com.svedentsov.qa.pushquality.domain.PushIngestionContracts.NormalizedContent;
import com.svedentsov.qa.pushquality.domain.PushStableIds;
import com.svedentsov.qa.pushquality.infrastructure.ApacheCommonsPushCsvParser;
import com.svedentsov.qa.pushquality.infrastructure.InMemoryPushArtifactStore;
import com.svedentsov.qa.pushquality.infrastructure.PushQualityStorageProperties;
import com.svedentsov.qa.pushquality.infrastructure.PushRecipientIdentityHasher;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.core.io.buffer.DefaultDataBufferFactory;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class PushDeterministicEvaluationServiceTest {

    private static final Instant STARTED_AT =
            Instant.parse("2026-07-28T05:00:00Z");
    private static final String INSIGHT_TITLE = "Insight";
    private static final String INSIGHT_DESCRIPTION = "Insight context";

    @TempDir
    Path tempDir;

    @Test
    void llmPublicationWithoutSemanticPinsCannotSilentlyUseDeterministicOnlyExecution() {
        UUID project=UUID.randomUUID(), run=UUID.randomUUID();
        var context=mock(EvaluationContext.class);
        var semanticContext=mock(BatchSemanticContext.class);
        var runtime=mock(com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.ProfileRuntimeSnapshot.class);
        var publication=mock(com.svedentsov.qa.pushquality.domain.PushEvaluatorProfileContracts.Publication.class);
        var evaluator=new PushEvaluatorDiagnosticFixture();
        var bindings=evaluator.material().bindings();
        when(context.batchSemantic()).thenReturn(semanticContext);
        when(semanticContext.versions()).thenReturn(new SemanticVersionSnapshot(null,null,null,null));
        when(semanticContext.profileRuntime()).thenReturn(runtime);
        when(runtime.evaluatorPublication()).thenReturn(publication);
        when(publication.bindings()).thenReturn(bindings);
        var repository=mock(PushEvaluationRepositoryPort.class);
        when(repository.loadEvaluationContext(project,run)).thenReturn(Mono.just(context));
        when(repository.loadCorpusRows(project,run)).thenReturn(Mono.just(List.of()));
        var references=mock(PushReferenceSnapshotPort.class);
        when(references.findBoundToRun(project,run)).thenReturn(Mono.empty());
        var artifacts=mock(com.svedentsov.qa.pushquality.application.port.artifact.PushArtifactStorePort.class);
        var parser=mock(com.svedentsov.qa.pushquality.application.port.evaluation.PushCsvParserPort.class);
        var semantic=mock(PushRowSemanticRuntimeService.class);
        var service=new PushDeterministicEvaluationService(artifacts,parser,repository,repository,repository,
            mock(PushEvaluationControlPort.class),mock(com.svedentsov.qa.pushquality.application.port.identity.PushRecipientHasher.class),
            mock(PushDeterministicRuleEngine.class),mock(PushEvaluationAggregator.class),semantic,references,
            new PushReferenceEvaluationEngine());

        reactor.test.StepVerifier.create(service.process(job(project,run)))
            .expectErrorMessage("EVALUATION_SEMANTIC_ADMISSION_UNAVAILABLE").verify();

        org.mockito.Mockito.verifyNoInteractions(artifacts,parser,semantic);
    }

    @Test
    void evaluatesEveryRowAndResumesFromNonzeroCheckpointWithoutReprocessing() {
        UUID projectId = UUID.randomUUID();
        UUID runId = UUID.randomUUID();
        UUID rootRunId = UUID.randomUUID();
        UUID parentRunId = UUID.randomUUID();
        byte[] key = new byte[32];
        java.util.Arrays.fill(key, (byte) 19);
        var properties = new PushQualityStorageProperties("isolated-test-integrity-secret-0123456789");
        var artifacts = new InMemoryPushArtifactStore();
        var recipientHasher = new PushRecipientIdentityHasher(properties);
        String rawRecipient = "recipient-secret-42";
        List<RowSource> sourceRows = List.of(
                new RowSource(
                        rawRecipient,
                        "Hello {{customer_name}}!!",
                        "Safe first body"
                ),
                new RowSource(rawRecipient, "Safe second title", "Safe second body")
        );
        byte[] csv = (
                "id,insight_title,insight_description,push_title,push_text\n"
                        + rawRecipient + "," + INSIGHT_TITLE + ","
                        + INSIGHT_DESCRIPTION + ",Hello {{customer_name}}!!"
                        + ",Safe first body\n"
                        + rawRecipient + "," + INSIGHT_TITLE + ","
                        + INSIGHT_DESCRIPTION
                        + ",Safe second title,Safe second body\n"
        ).getBytes(StandardCharsets.UTF_8);
        artifacts.storeSource(
                projectId,
                runId,
                Flux.just(DefaultDataBufferFactory.sharedInstance.wrap(csv))
        ).block();

        EvaluationContext context = new EvaluationContext(
                runId,
                projectId,
                rootRunId,
                parentRunId,
                RunType.FULL_RESCORE,
                "owner-1",
                InputSchemaSnapshot.v2(),
                2,
                1,
                "a".repeat(64),
                STARTED_AT
        );
        List<CorpusRow> corpus = corpus(
                context,
                sourceRows,
                recipientHasher
        );
        var repository = new InMemoryEvaluationRepository(context, corpus);
        var ruleEngine = new PushDeterministicRuleEngine(List.of(
                new PushUnresolvedPlaceholderRule(),
                new PushUnicodeIntegrityRule(),
                new PushConfirmedPiiRule(),
                new PushSecretExposureRule(),
                new PushPiiCandidateRule()
        ));
        var service = new PushDeterministicEvaluationService(
                artifacts,
                new ApacheCommonsPushCsvParser(),
                repository,
                repository,
                repository,
                unpausedControls(),
                recipientHasher,
                ruleEngine,
                aggregator(),
                mock(PushRowSemanticRuntimeService.class),
                unboundReferences(),
                new PushReferenceEvaluationEngine()
        );

        var outcome = service.process(job(projectId, runId)).block();

        assertThat(outcome).isNotNull();
        assertThat(outcome.reasonCode())
                .isEqualTo("DETERMINISTIC_EVALUATION_COMPLETED");
        assertThat(outcome.processedRows()).isEqualTo(2);
        assertThat(repository.evaluations).hasSize(2);
        assertThat(repository.evaluations.values())
                .extracting(evaluation -> evaluation.decision().verdict())
                .containsExactlyInAnyOrder(Verdict.BLOCK, Verdict.PASS);
        assertThat(repository.evaluations.values())
                .flatExtracting(PersistedRowEvaluation::findings)
                .extracting(finding -> finding.ruleCode())
                .contains("UNRESOLVED_PLACEHOLDER")
                .doesNotContain("RECIPIENT_ID_EXPOSED")
                .doesNotContain("DUPLICATE_RECIPIENT");
        assertThat(repository.evaluations.values())
                .extracting(evaluation ->
                        evaluation.contentMeasurements().available())
                .containsOnly(true);
        assertThat(repository.evaluations.values())
                .extracting(evaluation ->
                        evaluation.contentMeasurements().payloadUtf8Bytes())
                .containsExactlyInAnyOrder(40, 33);
        assertThat(repository.evaluations.values())
                .extracting(PersistedRowEvaluation::originRowId)
                .containsExactlyInAnyOrder(
                        PushStableIds.forRunRow(rootRunId, 1, "origin"),
                        PushStableIds.forRunRow(rootRunId, 2, "origin")
                );
        assertThat(repository.evaluations.values())
                .extracting(PersistedRowEvaluation::contentRevisionId)
                .containsExactlyInAnyOrder(
                        PushStableIds.forRunRow(
                                rootRunId,
                                1,
                                "content-revision"
                        ),
                        PushStableIds.forRunRow(
                                rootRunId,
                                2,
                                "content-revision"
                        )
                );
        assertThat(repository.evaluations.values().toString())
                .doesNotContain(rawRecipient);

        repository.persistedRowNumbers.clear();
        repository.evaluations.values().removeIf(
                evaluation -> evaluation.rowNumber() == 2
        );
        repository.partialEvaluationCount = 1;

        var resumed = service.process(job(projectId, runId, 1)).block();

        assertThat(resumed).isNotNull();
        assertThat(resumed.checkpointRowNumber()).isEqualTo(2);
        assertThat(resumed.partialFailureCount()).isEqualTo(1);
        assertThat(repository.persistedRowNumbers).containsExactly(2);
        assertThat(repository.evaluations).hasSize(2);
        @SuppressWarnings("unchecked")
        Map<String, Long> findingCounts = (Map<String, Long>)
                resumed.metadata().get("findingCounts");
        long persistedFindingCount = repository.evaluations.values()
                .stream()
                .mapToLong(evaluation -> evaluation.findings().size())
                .sum();
        assertThat(findingCounts.values()
                .stream()
                .mapToLong(Long::longValue)
                .sum()).isEqualTo(persistedFindingCount);
    }

    @Test
    void checkpointsEveryFiveHundredRowsOrThirtySeconds() {
        assertThat(PushDeterministicEvaluationService.checkpointDue(
                499,
                Duration.ofSeconds(30).toNanos() - 1
        )).isFalse();
        assertThat(PushDeterministicEvaluationService.checkpointDue(500, 0))
                .isTrue();
        assertThat(PushDeterministicEvaluationService.checkpointDue(
                1,
                Duration.ofSeconds(30).toNanos()
        )).isTrue();
    }

    @Test
    void completesBatchSemanticBeforeAdvancingTheRowCheckpoint() {
        UUID projectId = UUID.randomUUID();
        UUID runId = UUID.randomUUID();
        byte[] key = new byte[32];
        java.util.Arrays.fill(key, (byte) 23);
        var properties = new PushQualityStorageProperties("isolated-test-integrity-secret-0123456789");
        var artifacts = new InMemoryPushArtifactStore();
        var recipientHasher = new PushRecipientIdentityHasher(properties);
        byte[] csv = (
                "id,insight_title,insight_description,push_title,push_text\n"
                        + "recipient-1," + INSIGHT_TITLE + ","
                        + INSIGHT_DESCRIPTION + ",Сделайте это,"
                        + "Сделайте это прямо сейчас — вы обязаны купить это.\n"
        ).getBytes(StandardCharsets.UTF_8);
        artifacts.storeSource(
                projectId,
                runId,
                Flux.just(DefaultDataBufferFactory.sharedInstance.wrap(csv))
        ).block();
        SemanticVersionSnapshot versions = new SemanticVersionSnapshot(
                PushRowSemanticRuntimeService.INITIAL_PROMPT_SET_VERSION,
                com.svedentsov.qa.pushquality.domain
                        .PushSemanticRubricContracts.REGISTRY_VERSION,
                PushSemanticOllamaCapabilityProbe.PROFILE_VERSION,
                "2".repeat(64)
        );
        EvaluationContext context = new EvaluationContext(
                runId,
                projectId,
                runId,
                null,
                RunType.INITIAL,
                "owner-1",
                InputSchemaSnapshot.v2(),
                1,
                1,
                "a".repeat(64),
                STARTED_AT,
                null,
                new BatchSemanticContext(
                        UUID.randomUUID(),
                        STARTED_AT.plus(Duration.ofDays(7)),
                        SemanticCachePolicy.ALLOW_REUSE,
                        versions,
                        null,
                        "{\"proposedTotalInSevenDays\":\"2\"}"
                )
        );
        List<RowSource> rows = List.of(new RowSource(
                "recipient-1",
                "Сделайте это",
                "Сделайте это прямо сейчас — вы обязаны купить это."
        ));
        var repository = new InMemoryEvaluationRepository(
                context,
                corpus(context, rows, recipientHasher)
        );
        PushRowSemanticRuntimeService runtime =
                mock(PushRowSemanticRuntimeService.class);
        List<PushSemanticEvaluationRequest> semanticRequests =
                new ArrayList<>();
        when(runtime.evaluate(
                any(PushSemanticEvaluationRequest.class),
                any(NormalizedContent.class),
                any(),
                any(),
                any()
        )).thenAnswer(invocation -> {
            semanticRequests.add(invocation.getArgument(0));
            return Mono.just(SemanticCompletion.partial(
                UUID.randomUUID(),
                versions.promptVersion(),
                versions.rubricVersion(),
                versions.modelCapabilityProfileVersion(),
                versions.modelFingerprint(),
                "SEMANTIC_REVIEW_REQUIRED",
                CacheStatus.MISS
            ));
        });
        var service = new PushDeterministicEvaluationService(
                artifacts,
                new ApacheCommonsPushCsvParser(),
                repository,
                repository,
                repository,
                unpausedControls(),
                recipientHasher,
                new PushDeterministicRuleEngine(List.of()),
                aggregator(),
                runtime,
                unboundReferences(),
                new PushReferenceEvaluationEngine()
        );

        var outcome = service.process(job(projectId, runId)).block();

        assertThat(outcome).isNotNull();
        assertThat(repository.semanticEvents)
                .containsExactly("DRAFT:1", "COMPLETE:1");
        assertThat(repository.semanticCompletions).hasSize(1);
        PersistedRowEvaluation completed = repository.evaluations.values()
                .stream()
                .findFirst()
                .orElseThrow();
        assertThat(completed.decision().softScore().dimensions())
                .hasSize(5);
        assertThat(completed.decision().softScore().total())
                .isLessThan(BigDecimal.valueOf(100));
        assertThat(semanticRequests).hasSize(1);
        PushSemanticEvaluationRequest request =
                semanticRequests.getFirst();
        assertThat(request.evaluationSubjectType())
                .isEqualTo(PushSemanticBatchAccess
                        .EvaluationSubjectType.BATCH_RUN);
        assertThat(request.evaluationSubjectId()).isEqualTo(runId);
        assertThat(request.rowEvaluationId())
                .isNotEqualTo(request.evaluationSubjectId());
        assertThat(request.campaignContext())
                .isEqualTo("{\"proposedTotalInSevenDays\":\"2\"}");
    }

    @Test
    void reusesPersistedSemanticResultsWithoutCallingTheModel() {
        UUID projectId = UUID.randomUUID();
        UUID runId = UUID.randomUUID();
        UUID parentRunId = UUID.randomUUID();
        var properties = new PushQualityStorageProperties(
                "isolated-test-integrity-secret-0123456789"
        );
        var artifacts = new InMemoryPushArtifactStore();
        var recipientHasher = new PushRecipientIdentityHasher(properties);
        RowSource source = new RowSource(
                "recipient-1",
                "Safe title",
                "Safe body"
        );
        byte[] csv = (
                "id,insight_title,insight_description,push_title,push_text\n"
                        + source.userId() + "," + INSIGHT_TITLE + ","
                        + INSIGHT_DESCRIPTION + "," + source.title() + ","
                        + source.description() + "\n"
        ).getBytes(StandardCharsets.UTF_8);
        artifacts.storeSource(
                projectId,
                runId,
                Flux.just(DefaultDataBufferFactory.sharedInstance.wrap(csv))
        ).block();

        SemanticVersionSnapshot versions = new SemanticVersionSnapshot(
                PushRowSemanticRuntimeService.INITIAL_PROMPT_SET_VERSION,
                com.svedentsov.qa.pushquality.domain
                        .PushSemanticRubricContracts.REGISTRY_VERSION,
                PushSemanticOllamaCapabilityProbe.PROFILE_VERSION,
                "2".repeat(64)
        );
        EvaluationContext context = new EvaluationContext(
                runId,
                projectId,
                runId,
                parentRunId,
                RunType.FULL_RESCORE,
                "owner-1",
                InputSchemaSnapshot.v2(),
                1,
                2,
                "a".repeat(64),
                STARTED_AT,
                null,
                new BatchSemanticContext(
                        UUID.randomUUID(),
                        STARTED_AT.plus(Duration.ofDays(7)),
                        SemanticCachePolicy.ALLOW_REUSE,
                        versions,
                        null,
                        null
                )
        );
        List<CorpusRow> corpus = corpus(
                context,
                List.of(source),
                recipientHasher
        );
        var repository = new InMemoryEvaluationRepository(context, corpus);
        repository.reusableSemanticResults = Map.of(
                1,
                new ReusableSemanticResultSnapshot(
                        1,
                        corpus.getFirst().contentHash(),
                        List.of()
                )
        );
        PushRowSemanticRuntimeService runtime =
                mock(PushRowSemanticRuntimeService.class);
        SemanticCompletion reused = SemanticCompletion.partial(
                UUID.randomUUID(),
                versions.promptVersion(),
                versions.rubricVersion(),
                versions.modelCapabilityProfileVersion(),
                versions.modelFingerprint(),
                "EVALUATOR_RESULT_REUSE_INCOMPLETE",
                CacheStatus.REUSED
        );
        when(runtime.reuse(
                any(PushSemanticEvaluationRequest.class),
                any(NormalizedContent.class),
                any(),
                any(),
                any()
        )).thenReturn(Mono.just(reused));
        when(runtime.evaluate(
                any(PushSemanticEvaluationRequest.class),
                any(NormalizedContent.class),
                any(),
                any(),
                any()
        )).thenReturn(Mono.error(
                new AssertionError("profile rescore must not call the model")
        ));
        var service = new PushDeterministicEvaluationService(
                artifacts,
                new ApacheCommonsPushCsvParser(),
                repository,
                repository,
                repository,
                unpausedControls(),
                recipientHasher,
                new PushDeterministicRuleEngine(List.of()),
                aggregator(),
                runtime,
                unboundReferences(),
                new PushReferenceEvaluationEngine()
        );

        var outcome = service.process(job(projectId, runId)).block();

        assertThat(outcome).isNotNull();
        assertThat(outcome.processedRows()).isEqualTo(1);
        assertThat(repository.semanticCompletions).hasSize(1);
        assertThat(repository.semanticCompletions.values())
                .extracting(SemanticCompletion::cacheStatus)
                .containsExactly(CacheStatus.REUSED);
        verify(runtime).reuse(
                any(PushSemanticEvaluationRequest.class),
                any(NormalizedContent.class),
                any(),
                any(),
                any()
        );
        verify(runtime, never()).evaluate(
                any(PushSemanticEvaluationRequest.class),
                any(NormalizedContent.class),
                any(),
                any(),
                any()
        );

        repository.reusableSemanticResults = Map.of();
        repository.evaluations.clear();
        repository.semanticEvents.clear();
        repository.semanticCompletions.clear();
        repository.persistedRowNumbers.clear();

        var missingSnapshotOutcome = service.process(
                job(projectId, runId)
        ).block();

        assertThat(missingSnapshotOutcome).isNotNull();
        assertThat(repository.semanticCompletions.values())
                .extracting(SemanticCompletion::cacheStatus)
                .containsExactly(CacheStatus.REUSED);
        verify(runtime, never()).evaluate(
                any(PushSemanticEvaluationRequest.class),
                any(NormalizedContent.class),
                any(),
                any(),
                any()
        );
    }

    @Test
    void evaluatesTheSelectedEditedRevisionInACorrectedChildSnapshot() {
        UUID projectId = UUID.randomUUID();
        UUID childRunId = UUID.randomUUID();
        UUID parentRunId = UUID.randomUUID();
        UUID rootRunId = UUID.randomUUID();
        UUID selectedRevisionId = UUID.randomUUID();
        byte[] key = new byte[32];
        java.util.Arrays.fill(key, (byte) 37);
        var properties = new PushQualityStorageProperties("isolated-test-integrity-secret-0123456789");
        var artifacts = new InMemoryPushArtifactStore();
        var recipientHasher = new PushRecipientIdentityHasher(properties);
        NormalizedContent edited = new NormalizedContent(
                "Safe corrected title",
                "Safe corrected body",
                INSIGHT_TITLE,
                INSIGHT_DESCRIPTION
        );
        var storedRevision = artifacts.storeNormalizedRow(
                projectId,
                childRunId,
                selectedRevisionId,
                edited
        ).block();
        assertThat(storedRevision).isNotNull();
        SelectedCorrection correction = new SelectedCorrection(
                parentRunId,
                PushStableIds.forRunRow(parentRunId, 1, "row"),
                PushStableIds.forRunRow(rootRunId, 1, "origin"),
                UUID.randomUUID(),
                selectedRevisionId,
                1,
                recipientHasher.hash(projectId, "recipient-1"),
                PushContentFingerprints.normalizedContentHash(edited),
                storedRevision.locator()
        );
        EvaluationContext context = new EvaluationContext(
                childRunId,
                projectId,
                rootRunId,
                parentRunId,
                RunType.ROW_CORRECTION,
                "owner-1",
                InputSchemaSnapshot.v2(),
                2,
                1,
                "a".repeat(64),
                STARTED_AT,
                correction
        );
        List<RowSource> sources = List.of(
                new RowSource(
                        "recipient-1",
                        "{{unsafe_original}}",
                        "Original body"
                ),
                new RowSource(
                        "recipient-2",
                        "Second title",
                        "Second body"
                )
        );
        byte[] csv = (
                "id,insight_title,insight_description,push_title,push_text\n"
                        + "recipient-1," + INSIGHT_TITLE + ","
                        + INSIGHT_DESCRIPTION
                        + ",{{unsafe_original}},Original body\n"
                        + "recipient-2," + INSIGHT_TITLE + ","
                        + INSIGHT_DESCRIPTION
                        + ",Second title,Second body\n"
        ).getBytes(StandardCharsets.UTF_8);
        artifacts.storeSource(
                projectId,
                childRunId,
                Flux.just(DefaultDataBufferFactory.sharedInstance.wrap(csv))
        ).block();
        List<CorpusRow> corpus = new ArrayList<>();
        corpus.add(new CorpusRow(
                PushStableIds.forRunRow(childRunId, 1, "row"),
                1,
                recipientHasher.hash(projectId, "recipient-1"),
                correction.contentHash()
        ));
        RowSource second = sources.get(1);
        corpus.add(new CorpusRow(
                PushStableIds.forRunRow(childRunId, 2, "row"),
                2,
                recipientHasher.hash(projectId, second.userId()),
                PushContentFingerprints.normalizedContentHash(
                        new NormalizedContent(
                                second.title(),
                                second.description(),
                                INSIGHT_TITLE,
                                INSIGHT_DESCRIPTION
                        )
                )
        ));
        var repository = new InMemoryEvaluationRepository(
                context,
                List.copyOf(corpus)
        );
        var service = new PushDeterministicEvaluationService(
                artifacts,
                new ApacheCommonsPushCsvParser(),
                repository,
                repository,
                repository,
                unpausedControls(),
                recipientHasher,
                new PushDeterministicRuleEngine(List.of(
                        new PushUnresolvedPlaceholderRule()
                )),
                aggregator(),
                mock(PushRowSemanticRuntimeService.class),
                unboundReferences(),
                new PushReferenceEvaluationEngine()
        );

        var outcome = service.process(
                job(projectId, childRunId)
        ).block();

        assertThat(outcome).isNotNull();
        PersistedRowEvaluation corrected =
                repository.evaluations.values().stream()
                        .filter(row -> row.rowNumber() == 1)
                        .findFirst()
                        .orElseThrow();
        assertThat(corrected.contentRevisionId())
                .isEqualTo(selectedRevisionId);
        assertThat(corrected.contentHash())
                .isEqualTo(correction.contentHash());
        assertThat(corrected.findings())
                .extracting(finding -> finding.ruleCode())
                .doesNotContain("UNRESOLVED_PLACEHOLDER");
        PersistedRowEvaluation unchanged =
                repository.evaluations.values().stream()
                        .filter(row -> row.rowNumber() == 2)
                        .findFirst()
                        .orElseThrow();
        assertThat(unchanged.contentRevisionId()).isEqualTo(
                PushStableIds.forRunRow(
                        rootRunId,
                        2,
                        "content-revision"
                )
        );

        repository.evaluations.values().removeIf(
                row -> row.rowNumber() == 2
        );
        artifacts.deleteNormalizedRows(
                projectId,
                childRunId,
                List.of(selectedRevisionId)
        ).block();
        var resumed = service.process(
                job(projectId, childRunId, 1)
        ).block();
        assertThat(resumed).isNotNull();
        assertThat(resumed.checkpointRowNumber()).isEqualTo(2);
        assertThat(repository.evaluations).hasSize(2);
    }

    @Test
    void measuresUnicodePayloadWithoutApproximation() {
        ContentMeasurements measured = ContentMeasurements.measure(
                new NormalizedContent("🚀", "é")
        );

        assertThat(measured.titleCodePoints()).isOne();
        assertThat(measured.titleGraphemes()).isOne();
        assertThat(measured.titleUtf8Bytes()).isEqualTo(4);
        assertThat(measured.descriptionCodePoints()).isOne();
        assertThat(measured.descriptionGraphemes()).isOne();
        assertThat(measured.descriptionUtf8Bytes()).isEqualTo(2);
        assertThat(measured.payloadUtf8Bytes()).isEqualTo(6);
    }

    private static List<CorpusRow> corpus(
            EvaluationContext context,
            List<RowSource> rows,
            PushRecipientIdentityHasher hasher
    ) {
        List<CorpusRow> corpus = new ArrayList<>();
        for (int index = 0; index < rows.size(); index++) {
            int rowNumber = index + 1;
            RowSource row = rows.get(index);
            corpus.add(new CorpusRow(
                    PushStableIds.forRunRow(context.runId(), rowNumber, "row"),
                    rowNumber,
                    hasher.hash(context.projectId(), row.userId()),
                    PushContentFingerprints.normalizedContentHash(
                            new NormalizedContent(
                                    row.title(),
                                    row.description(),
                                    INSIGHT_TITLE,
                                    INSIGHT_DESCRIPTION
                            )
                    )
            ));
        }
        return List.copyOf(corpus);
    }

    private static PushEvaluationAggregator aggregator() {
        MetricThresholdEvaluator thresholds = new MetricThresholdEvaluator();
        var engine = new ScoringEngine(
                new MetricNormalizationService(),
                new MetricAggregationService(),
                new HardGateEvaluator(thresholds),
                thresholds,
                new VerdictResolver(
                        BigDecimal.valueOf(80),
                        BigDecimal.valueOf(65),
                        BigDecimal.ZERO
                )
        );
        return new PushEvaluationAggregator(new PushSoftScoringAdapter(engine));
    }

    private static PushEvaluationControlPort unpausedControls() {
        PushEvaluationControlPort controls = mock(
                PushEvaluationControlPort.class
        );
        when(controls.pauseRequested(any())).thenReturn(Mono.just(false));
        return controls;
    }

    private static PushReferenceSnapshotPort unboundReferences() {
        PushReferenceSnapshotPort references = mock(
                PushReferenceSnapshotPort.class
        );
        when(references.findBoundToRun(any(), any())).thenReturn(Mono.empty());
        return references;
    }

    private static ClaimedJob job(UUID projectId, UUID runId) {
        return job(projectId, runId, 0);
    }

    private static ClaimedJob job(
            UUID projectId,
            UUID runId,
            int checkpoint
    ) {
        return new ClaimedJob(
                runId,
                projectId,
                RunStatus.EVALUATING,
                checkpoint,
                1,
                "worker-1",
                UUID.randomUUID(),
                STARTED_AT.plus(Duration.ofMinutes(2))
        );
    }

    private record RowSource(String userId, String title, String description) {
    }

    private static final class InMemoryEvaluationRepository
            implements PushEvaluationRepositoryPort {

        private final EvaluationContext context;
        private final List<CorpusRow> corpus;
        private final Map<UUID, PersistedRowEvaluation> evaluations =
                new LinkedHashMap<>();
        private long partialEvaluationCount;
        private final List<Integer> persistedRowNumbers = new ArrayList<>();
        private final List<String> semanticEvents = new ArrayList<>();
        private final Map<UUID, SemanticCompletion> semanticCompletions =
                new LinkedHashMap<>();
        private Map<Integer, ReusableSemanticResultSnapshot>
                reusableSemanticResults = Map.of();

        private InMemoryEvaluationRepository(
                EvaluationContext context,
                List<CorpusRow> corpus
        ) {
            this.context = context;
            this.corpus = corpus;
        }

        @Override
        public Mono<EvaluationContext> loadEvaluationContext(
                UUID projectId,
                UUID runId
        ) {
            return context.projectId().equals(projectId)
                    && context.runId().equals(runId)
                    ? Mono.just(context)
                    : Mono.empty();
        }

        @Override
        public Mono<Map<Integer, ReusableSemanticResultSnapshot>>
                loadReusableSemanticResults(UUID projectId, UUID sourceRunId) {
            return Mono.just(reusableSemanticResults);
        }

        @Override
        public Mono<Boolean> verifyPersistedCorrection(
                EvaluationContext ignored
        ) {
            SelectedCorrection correction = context.selectedCorrection();
            if (correction == null) {
                return Mono.just(false);
            }
            PersistedRowEvaluation persisted = evaluations.get(
                    PushStableIds.forRunRow(
                            context.runId(),
                            correction.rowNumber(),
                            "row"
                    )
            );
            return Mono.just(persisted != null
                    && persisted.originRowId().equals(
                            correction.originRowId()
                    )
                    && persisted.contentRevisionId().equals(
                            correction.contentRevisionId()
                    )
                    && persisted.userIdHmac().equals(
                            correction.userIdHmac()
                    )
                    && persisted.contentHash().equals(
                            correction.contentHash()
                    ));
        }

        @Override
        public Mono<EvaluationContext> loadCompletedEvaluationContext(
                UUID projectId,
                UUID runId
        ) {
            return Mono.empty();
        }

        @Override
        public Mono<List<com.svedentsov.qa.pushquality.application.port.evaluation
                .PushEvaluationContextReader.DeterministicRuleIdentity>>
                loadDeterministicRuleIdentities(
                        UUID projectId,
                        UUID runId,
                        UUID rowEvaluationId
                ) {
            return Mono.just(List.of());
        }

        @Override
        public Mono<EvaluationContext> loadAggregationContext(
                UUID projectId,
                UUID runId
        ) {
            return Mono.empty();
        }

        @Override
        public Mono<List<CorpusRow>> loadCorpusRows(UUID projectId, UUID runId) {
            return Mono.just(corpus);
        }

        @Override
        public Mono<Void> persistEvaluations(
                ClaimedJob ignoredJob,
                EvaluationContext ignored,
                List<PersistedRowEvaluation> incoming
        ) {
            incoming.forEach(evaluation ->
                    persistedRowNumbers.add(evaluation.rowNumber()));
            incoming.forEach(evaluation -> evaluations.putIfAbsent(
                    evaluation.rowId(),
                    evaluation
            ));
            return Mono.empty();
        }

        @Override
        public Mono<Void> persistEvaluationDraft(
                ClaimedJob ignoredJob,
                EvaluationContext ignored,
                PersistedRowEvaluation evaluation
        ) {
            semanticEvents.add("DRAFT:" + evaluation.rowNumber());
            evaluations.putIfAbsent(evaluation.rowId(), evaluation);
            return Mono.empty();
        }

        @Override
        public Mono<Void> completeSemanticEvaluation(
                ClaimedJob ignoredJob,
                EvaluationContext ignored,
                PersistedRowEvaluation evaluation,
                SemanticCompletion semantic
        ) {
            semanticEvents.add("COMPLETE:" + evaluation.rowNumber());
            semanticCompletions.put(evaluation.rowId(), semantic);
            evaluations.put(evaluation.rowId(), evaluation);
            persistedRowNumbers.add(evaluation.rowNumber());
            return Mono.empty();
        }

        @Override
        public Mono<Long> countCompletedEvaluations(
                UUID projectId,
                UUID runId
        ) {
            return Mono.just((long) evaluations.size());
        }

        @Override
        public Mono<Long> countPartialEvaluations(
                UUID projectId,
                UUID runId
        ) {
            return Mono.just(partialEvaluationCount);
        }

        @Override
        public Mono<Map<String, Long>> loadFindingCounts(
                UUID projectId,
                UUID runId
        ) {
            Map<String, Long> counts = new LinkedHashMap<>();
            evaluations.values().stream()
                    .flatMap(evaluation ->
                            evaluation.findings().stream())
                    .forEach(finding -> counts.merge(
                            finding.severity().name()
                                    + "|"
                                    + finding.ruleCode(),
                            1L,
                            Long::sum
                    ));
            return Mono.just(Map.copyOf(counts));
        }

        @Override
        public Mono<BatchFacts> loadBatchFacts(UUID projectId, UUID runId) {
            List<BatchRow> rows = evaluations.values().stream()
                    .map(evaluation -> new BatchRow(
                            evaluation.rowId(),
                            evaluation.decision().softScore().total(),
                            evaluation.decision().verdict()
                    ))
                    .toList();
            return Mono.just(new BatchFacts(rows, 0));
        }
    }
}
