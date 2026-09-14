package com.svedentsov.qa.pushquality.infrastructure;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.agentops.domain.scoring.service.*;
import com.svedentsov.qa.pushquality.application.*;
import com.svedentsov.qa.pushquality.integration.platform.scoring.PushSoftScoringAdapter;
import com.svedentsov.qa.pushquality.dataset.application.*;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.RunStatus;
import com.svedentsov.qa.pushquality.domain.PushRowEvaluationContracts.SemanticCompletion;
import com.svedentsov.qa.pushquality.domain.PushSemanticClusteringContracts.*;
import com.svedentsov.qa.pushquality.evaluatorquality.application.*;
import com.svedentsov.qa.pushquality.evaluatorquality.infrastructure.PostgresPushGoldenNativeWorkerRepository;
import org.springframework.r2dbc.connection.R2dbcTransactionManager;
import org.springframework.r2dbc.core.DatabaseClient;
import reactor.core.publisher.Mono;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/** Actual DB source -> ingestion -> row facts -> aggregation -> dataset/control projection.
 * The semantic hardware boundary declines every request; no oracle is used as a prediction. */
final class NativeGoldenControlRowConsumerFixture {
    private static final Duration WAIT=Duration.ofMinutes(3);

    static void verify(NativeGoldenControlFixture.Components components,DatabaseClient db,
        R2dbcTransactionManager tx,ObjectMapper mapper,PushGoldenNativeWorkerPort.Work work,AtomicInteger generationCalls) {
        var control=NativeGoldenControlFixture.generateAndSeal(components,db,work,generationCalls,36,12);
        var nativeQueue=new PostgresPushGoldenNativeWorkerRepository(db,tx);
        nativeQueue.renewAndProject(work,Duration.ofMinutes(3)).block(WAIT);
        // No project override: the documented system default must capture an
        // observed manifest and actually enter semantic execution as well.
        assertThat(components.service().advance(work).block(WAIT)).isEqualTo(PushGoldenNativeControlService.Disposition.PROGRESSED);
        consume(components,db,tx,mapper,work,generationCalls);
    }

    static void consume(NativeGoldenControlFixture.Components components,DatabaseClient db,
        R2dbcTransactionManager tx,ObjectMapper mapper,PushGoldenNativeWorkerPort.Work work,AtomicInteger generationCalls) {
        var nativeQueue=new PostgresPushGoldenNativeWorkerRepository(db,tx);
        var attached=components.controls().find(work).block(WAIT);
        var testRun=components.runs().findRun(work.lease().projectId(),attached.testRunId()).block(WAIT);
        UUID runId=testRun.operationalRunId();
        var queue=new PostgresPushEvaluationWorkRepository(db,tx,mapper);
        var artifacts=new PostgresPushQualityDatasetArtifactStore(db);
        var parser=new ApacheCommonsPushCsvParser();
        var hasher=new PushRecipientIdentityHasher(new PushQualityStorageProperties("isolated-row-consumer-integrity-secret"));
        var ingestion=new PushCsvIngestionService(artifacts,parser,new PostgresPushCsvIngestionRepository(db,tx,mapper),hasher);
        var validating=claim(queue,db,runId);
        assertThat(validating.runStatus()).isEqualTo(RunStatus.VALIDATING);
        var ingested=ingestion.process(validating).block(WAIT);
        assertThat(ingested.totalRows()).isEqualTo(120);
        assertThat(ingested.processedRows()).isZero();
        assertThat(queue.advance(validating,ingested,RunStatus.EVALUATING,Instant.now()).block(WAIT)).isTrue();

        var evaluations=new PostgresPushEvaluationRepository(db,tx,mapper);
        assertThat(evaluations.loadCorpusRows(work.lease().projectId(),runId).block(WAIT)).hasSize(120);
        var context=evaluations.loadEvaluationContext(work.lease().projectId(),runId).block(WAIT);
        assertThat(context.batchSemantic()).isNotNull();
        assertThat(context.batchSemantic().versions().available()).isTrue();
        var semantic=mock(PushRowSemanticRuntimeService.class);
        var semanticCalls=new AtomicInteger();
        when(semantic.evaluate(any(),any(),any(),any(),any())).thenAnswer(invocation->{
            PushSemanticEvaluationRequest request=invocation.getArgument(0);
            semanticCalls.incrementAndGet();
            // Verify the real transaction committed the draft before the provider boundary.
            return db.sql("SELECT count(*) AS n FROM push_row_evaluations WHERE id=:id AND status='EVALUATING'")
                .bind("id",request.rowEvaluationId()).map((row,ignored)->row.get("n",Long.class)).one()
                .map(count->{
                    assertThat(count).isOne();
                    return SemanticCompletion.partial(null,request.promptVersion(),request.rubricVersion(),
                        request.modelCapabilityProfileVersion(),request.modelFingerprint(),"TECHNICAL_PROVIDER_UNAVAILABLE");
                });
        });
        var thresholds=new MetricThresholdEvaluator();
        var aggregator=new PushEvaluationAggregator(new PushSoftScoringAdapter(new ScoringEngine(
            new MetricNormalizationService(),new MetricAggregationService(),new HardGateEvaluator(thresholds),thresholds,
            new VerdictResolver(BigDecimal.valueOf(80),BigDecimal.valueOf(65),BigDecimal.ZERO))));
        var consumer=new PushDeterministicEvaluationService(artifacts,parser,evaluations,evaluations,evaluations,
            new PostgresPushEvaluationControlRepository(db,tx),hasher,
            new PushDeterministicRuleEngine(List.of(new PushUnresolvedPlaceholderRule(),new PushUnicodeIntegrityRule(),
                new PushConfirmedPiiRule(),new PushSecretExposureRule(),new PushPiiCandidateRule())),aggregator,semantic,
            new PostgresPushReferenceSnapshotRepository(db,mapper),new PushReferenceEvaluationEngine());
        var evaluating=claim(queue,db,runId);
        var evaluated=consumer.process(evaluating).block(WAIT);
        assertThat(evaluated.processedRows()).isEqualTo(120);
        assertThat(semanticCalls).hasValue(120);
        assertThat(evaluations.countCompletedEvaluations(work.lease().projectId(),runId).block(WAIT)).isEqualTo(120);
        assertThat(evaluations.countPartialEvaluations(work.lease().projectId(),runId).block(WAIT)).isEqualTo(120);
        assertThat(queue.advance(evaluating,evaluated,RunStatus.AGGREGATING,Instant.now()).block(WAIT)).isTrue();

        var clustering=mock(PushSemanticClusteringService.class);
        when(clustering.ensureCompleted(any())).thenReturn(Mono.just(ClusteringOutcome.of(new ClusteringReceipt(
            context.projectId(),runId,context.configFingerprint(),ClusteringStatus.NOT_APPLICABLE,null,null,
            120,0,0,0,0,null,"TECHNICAL_CONTROL_NO_CLUSTERING",Map.of()))));
        var aggregating=claim(queue,db,runId);
        var aggregated=new PushBatchAggregationService(evaluations,aggregator,clustering).process(aggregating).block(WAIT);
        assertThat(aggregated.processedRows()).isEqualTo(120);
        assertThat(queue.advance(aggregating,aggregated,RunStatus.COMPLETED,Instant.now()).block(WAIT)).isTrue();
        assertThat(new PushDatasetTestRunProcessor(components.runs(),new PushDatasetQualityCalculator(),Clock.systemUTC(),components.launches())
            .processNext().block(WAIT)).isTrue();
        var terminal=components.runs().findRun(work.lease().projectId(),testRun.id()).block(WAIT);
        assertThat(terminal.status().name()).isEqualTo("FAILED");
        assertThat(terminal.failureCode()).isEqualTo("PUSH_DATASET_EXACT_EVALUATOR_OUTPUT_MISSING");
        nativeQueue.renewAndProject(work,Duration.ofMinutes(3)).block(WAIT);
        assertThat(components.service().advance(work).block(WAIT)).isEqualTo(PushGoldenNativeControlService.Disposition.FAILED);
        assertThat(components.service().advance(work).block(WAIT)).isEqualTo(PushGoldenNativeControlService.Disposition.FAILED);
        assertThat(generationCalls).hasValue(36);
        assertThat(semanticCalls).hasValue(120);
    }

    static com.svedentsov.qa.pushquality.domain.PushEvaluationWorkContracts.ClaimedJob claim(
        PostgresPushEvaluationWorkRepository queue,DatabaseClient db,UUID runId) {
        // Isolated test database: prioritize only this fixture's job over older unrelated fixtures.
        db.sql("UPDATE push_evaluation_jobs SET next_attempt_at=TIMESTAMPTZ '2000-01-01 00:00:00+00' WHERE run_id=:id")
            .bind("id",runId).fetch().rowsUpdated().block(WAIT);
        var claimed=queue.claimNext("native-control-row-consumer-test",Instant.now(),Duration.ofMinutes(3)).block(WAIT);
        assertThat(claimed).isNotNull();
        assertThat(claimed.runId()).isEqualTo(runId);
        return claimed;
    }
}
