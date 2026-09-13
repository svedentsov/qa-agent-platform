package com.svedentsov.qa.pushquality.infrastructure;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import com.svedentsov.qa.pushquality.application.PushQualityFailure;
import com.svedentsov.qa.pushquality.evaluatorquality.application.*;
import com.svedentsov.qa.pushquality.evaluatorquality.infrastructure.*;
import org.springframework.r2dbc.connection.R2dbcTransactionManager;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.web.reactive.function.client.WebClient;
import reactor.core.publisher.Mono;
import java.math.BigDecimal;
import java.net.InetSocketAddress;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import static com.svedentsov.qa.pushquality.evaluatorquality.application.PushGoldenInferencePort.*;
import static org.assertj.core.api.Assertions.*;
import static org.awaitility.Awaitility.await;

/** All selected sources flow through Java, real PostgreSQL runtime permissions and a local technical HTTP provider. */
final class NativeGoldenReviewWaveFixture {
    enum Behavior { ANNOTATED, UNKNOWN, REJECTED, SCHEDULED }
    private static final Duration WAIT=Duration.ofMinutes(3);

    static void run(DatabaseClient admin,DatabaseClient runtime,R2dbcTransactionManager transactions,ObjectMapper mapper,
        UUID project,UUID program,UUID dataset,UUID wave,UUID actor,Behavior behavior,PushGoldenDatasetAnnotationService assessments,
        com.svedentsov.qa.pushquality.application.PushProjectScopeAuthorizer projects,
        com.svedentsov.qa.iam.security.PermissionDecisionService permissions) throws Exception {
        var waves=new PostgresPushGoldenReviewWaveRepository(runtime,transactions);
        var inference=new PostgresPushGoldenInferenceRepository(runtime,transactions);
        var annotations=new PostgresPushGoldenDatasetAnnotationRepository(runtime,mapper,transactions);
        var protocol=new PushGoldenInferenceProtocol();
        var packetsProtocol=new PushGoldenReviewPacketProtocol(mapper);
        var packets=new PostgresPushGoldenReviewPacketRepository(runtime,transactions,inference,annotations,protocol,packetsProtocol);
        var settings=new PostgresPushGoldenInferenceSettingsRepository(runtime,transactions);
        var planner=new PushGoldenReviewPacketPlanner(new PostgresPushGoldenReviewPlanningRepository(runtime),
            new PostgresPushGoldenAiAuthorityRepository(runtime,mapper,transactions),settings,waves,new PostgresPushQualityDatasetArtifactStore(runtime),
            new PostgresPushProjectDictionaryRepository(runtime,mapper,new PushProjectDictionaryCodec(),transactions),packetsProtocol,protocol,mapper);
        var runs=new PostgresPushGoldenPipelineRunRepository(runtime,transactions);
        var dispatch=new PostgresPushGoldenNativeWorkerRepository(runtime,transactions);
        UUID runId=UUID.randomUUID();
        String key=hash("native-wave-"+wave);
        Instant started=Instant.now();
        var run=runs.startOrResume(new PushGoldenPipelineRunPort.StartCommand(runId,project,program,key,key,key,"wave-worker-before-crash",
            UUID.randomUUID(),1,started,started.plusSeconds(10))).block(WAIT);
        var oldLease=new Lease(project,program,runId,run.workerId(),run.fencingToken(),run.fenceGeneration());
        var grants=runtime.sql("SELECT id,workflow_role FROM push_quality_golden_ai_principal_grants WHERE project_id=:project AND revoked_at IS NULL")
            .bind("project",project).map((row,ignored)->Map.entry(row.get("workflow_role",String.class),row.get("id",UUID.class)))
            .all().collectList().block(WAIT);
        for (var grant:grants) settings.freeze(oldLease,dataset,grant.getKey(),grant.getValue(),
            new Settings("LOCAL_AI","native-review-fixture",32768,8192,BigDecimal.ZERO,behavior==Behavior.SCHEDULED ? 15:5)).block(WAIT);
        var configuration=new PushGoldenReviewWavePort.Configuration(wave,dataset,actor,10,behavior==Behavior.REJECTED ? 2:5);
        assertThat(waves.begin(oldLease,configuration).block(WAIT).required()).isEqualTo(120);
        assertThatThrownBy(() -> waves.begin(oldLease,new PushGoldenReviewWavePort.Configuration(wave,dataset,actor,20,5)).block(WAIT))
            .hasMessageContaining("GOLDEN_WAVE_CONFIGURATION_DRIFT");
        assertThatThrownBy(() -> waves.finish(oldLease,wave,null,null).block(WAIT))
            .hasMessageContaining("GOLDEN_WAVE_ANNOTATION_INCOMPLETE");
        var firstReview=planner.next(oldLease,dataset,wave,"REVIEWER_A").block(WAIT);
        var firstPacket=packets.prepare(oldLease,firstReview).block(WAIT);
        assertThat(dispatch.claimNext("native-premature-owner",Duration.ofSeconds(3)).block(WAIT)).isNull();
        if (behavior==Behavior.UNKNOWN) assertThat(inference.claim(oldLease,firstPacket.operationId()).block(WAIT).acquired()).isTrue();

        // The exact run, saved request, membership, authority and configuration survive an actual lease expiry.
        await().atMost(Duration.ofSeconds(15)).pollInterval(Duration.ofMillis(50)).until(() ->
            runs.find(project,runId).block(WAIT).leaseUntil().isBefore(Instant.now()));
        Instant recoveredAt=Instant.now();
        var recovered=behavior==Behavior.SCHEDULED ? null:runs.startOrResume(new PushGoldenPipelineRunPort.StartCommand(
            runId,project,program,key,key,key,"wave-worker-after-crash",UUID.randomUUID(),1,recoveredAt,recoveredAt.plusSeconds(600))).block(WAIT);
        var lease=recovered==null ? null:new Lease(project,program,runId,recovered.workerId(),recovered.fencingToken(),recovered.fenceGeneration());
        if (lease!=null) assertThat(lease.fenceGeneration()).isGreaterThan(oldLease.fenceGeneration());
        assertThatThrownBy(() -> waves.inspect(oldLease,wave).block(WAIT)).isInstanceOf(PushQualityFailure.class)
            .hasMessage("GOLDEN_INFERENCE_OWNER_FENCED");

        var calls=new AtomicInteger();
        var roles=new CopyOnWriteArrayList<String>();
        var requestHashes=new CopyOnWriteArrayList<String>();
        var workers=Executors.newVirtualThreadPerTaskExecutor();
        var http=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
        http.setExecutor(workers);
        http.createContext("/api/chat",exchange -> {
            int number=calls.incrementAndGet();
            try {
                if (behavior==Behavior.SCHEDULED && number==1) {
                    // Longer than the worker's entire lease: renewal must continue during HTTP, without a transaction spanning it.
                    try { Thread.sleep(4500); } catch (InterruptedException error) { Thread.currentThread().interrupt(); throw new java.io.IOException(error); }
                    var current=runs.find(project,runId).block(WAIT);
                    assertThat(current.leaseUntil()).isAfter(Instant.now());
                    assertThat(current.revision()).isGreaterThan(5);
                    assertThat(current.stage()).isEqualTo("ANNOTATION");
                    assertThat(current.sourceItemCount()).isEqualTo(120);
                    assertThat(current.datasets().getFirst().requiredCount()).isEqualTo(360);
                    assertThat(dispatch.claimNext("native-competitor-during-http",Duration.ofSeconds(3)).block(WAIT)).isNull();
                }
                byte[] request=exchange.getRequestBody().readAllBytes();
                requestHashes.add(PushGoldenInferenceProtocol.sha256(request));
                var body=mapper.readTree(request);
                var prompt=mapper.readTree(body.path("messages").path(1).path("content").asText());
                String role=prompt.path("role").asText(); roles.add(role);
                var decisions=mapper.createArrayNode();
                var cases=prompt.path("cases");
                for (int i=0;i<cases.size();i++) {
                    var item=cases.get(i);
                    boolean adjudicator=role.equals("ADJUDICATOR");
                    assertThat(item.has("primaryReviews")).isEqualTo(adjudicator);
                    boolean positive=(i%2==0)!=role.equals("REVIEWER_B");
                    decisions.addObject().put("caseId",item.path("caseId").asText())
                        .put("label",positive ? "PASS":"FAIL").put("rationale","Technical independent role response.");
                }
                // Known malformed response is retryable; the request itself must remain byte-identical.
                if (behavior==Behavior.REJECTED || number==1) decisions.remove(decisions.size()-1);
                byte[] response=mapper.writeValueAsBytes(Map.of("model",body.path("model").asText(),"done",true,"done_reason","stop",
                    "prompt_eval_count",40,"eval_count",25,"message",Map.of("role","assistant","content",
                        mapper.createObjectNode().set("decisions",decisions).toString())));
                exchange.getResponseHeaders().set("Content-Type","application/json");
                exchange.sendResponseHeaders(200,response.length); exchange.getResponseBody().write(response);
            } finally { exchange.close(); }
        });
        http.start();
        try {
            var transport=new HttpPushGoldenInferenceTransport(WebClient.builder(),"http://127.0.0.1:"+http.getAddress().getPort(),"LOCAL_AI");
            var executor=new PushGoldenReviewPacketExecutor(packets,new PushGoldenInferenceService(inference,transport,protocol));
            var coordinator=new PushGoldenReviewWaveCoordinator(waves,planner,packets,executor,inference,protocol);
            var another=new PushGoldenReviewWaveCoordinator(new PostgresPushGoldenReviewWaveRepository(runtime,transactions),planner,packets,
                new PushGoldenReviewPacketExecutor(packets,new PushGoldenInferenceService(inference,transport,protocol)),inference,protocol);
            if (behavior==Behavior.SCHEDULED) {
                var readiness=new PushGoldenNativeReadinessService(waves,settings,annotations,assessments,transactions);
                var nativeAdmission=new PostgresPushGoldenNativeAdmissionRepository(runtime);
                var bootstrap=new PushGoldenNativeWaveBootstrap(nativeAdmission,nativeAdmission,dispatch,
                    annotations,assessments,settings,waves,transactions);
                var materializations=NativeGoldenAdmissionFixture.materializations(runtime,transactions,mapper,projects,permissions,dispatch);
                var controls=NativeGoldenControlFixture.create(runtime,transactions,mapper,projects,permissions,planner,protocol,transport).service();
                var stageStates=new PostgresPushGoldenPipelineStageStateRepository(runtime,transactions);
                var evidence=new PostgresPushGoldenPipelineStageEvidenceRepository(runtime);
                var releases=new PostgresPushGoldenDatasetReleaseRepository(runtime,mapper,transactions);
                var nodeA=new PushGoldenNativeWorkerProcessor(dispatch,stageStates,
                    new PushGoldenNativeStageWorkflow(stageStates,evidence,coordinator,readiness,bootstrap,materializations,controls,releases),
                    "native-node-a",Duration.ofSeconds(3),Duration.ofMillis(400));
                var nodeB=new PushGoldenNativeWorkerProcessor(new PostgresPushGoldenNativeWorkerRepository(runtime,transactions),stageStates,
                    new PushGoldenNativeStageWorkflow(stageStates,evidence,another,readiness,bootstrap,materializations,controls,releases),
                    "native-node-b",Duration.ofSeconds(3),Duration.ofMillis(400));
                var competed=Mono.zip(nodeA.processNext(),nodeB.processNext()).block(WAIT);
                assertThat(competed.getT1() ^ competed.getT2()).isTrue();
                var current=runs.find(project,runId).block(WAIT);
                lease=new Lease(project,program,runId,current.workerId(),current.fencingToken(),current.fenceGeneration());
                assertThat(lease.fenceGeneration()).isGreaterThan(oldLease.fenceGeneration());
                assertThat(current.status()).isEqualTo("RUNNING"); // annotation is not control/publication
                assertThat(current.stage()).isEqualTo("READINESS");
                assertThat(current.packetCount()).isEqualTo(37);
                assertThat(current.sourceItemCount()).isEqualTo(120);
                assertThat(current.datasets().getFirst().completedCount()).isEqualTo(1);
                assertThat(current.datasets().getFirst().requiredCount()).isEqualTo(1);
                assertThat(current.datasets().getFirst().status()).isEqualTo("RUNNING");
                assertThat(annotations.findWave(project,dataset,wave).block(WAIT).status()).isEqualTo("INSUFFICIENT_EVIDENCE");
                readiness.assess(lease,wave).block(WAIT);
                assertThat(count(runtime,"push_quality_golden_dataset_readiness_assessments",wave)).isEqualTo(1);
                assertThat(nodeA.processNext().block(WAIT)).isFalse();
                assertThat(nodeB.processNext().block(WAIT)).isFalse();
                assertThat(runtime.sql("SELECT count(*) AS n FROM push_quality_golden_pipeline_run_events WHERE run_id=:run")
                    .bind("run",runId).map((row,ignored)->row.get("n",Long.class)).one().block(WAIT)).isEqualTo(current.revision());
            } else Mono.zip(coordinator.drain(lease,wave),another.drain(lease,wave)).block(WAIT);
            var result=coordinator.drain(lease,wave).block(WAIT);
            var progress=result.progress();
            if (behavior==Behavior.ANNOTATED || behavior==Behavior.SCHEDULED) {
                assertThat(result.disposition()).isEqualTo(PushGoldenReviewWaveCoordinator.Disposition.ANNOTATED);
                assertThat(progress.reviewerA()).isEqualTo(120);
                assertThat(progress.reviewerB()).isEqualTo(120);
                assertThat(progress.adjudicated()).isEqualTo(120);
                assertThat(progress.disagreements()).isZero();
                assertThat(calls.get()).isEqualTo(37);
                assertThat(requestHashes.stream().distinct().count()).isEqualTo(36);
                assertThat(roles.subList(0,13)).containsOnly("REVIEWER_A");
                assertThat(roles.subList(13,25)).containsOnly("REVIEWER_B");
                assertThat(roles.subList(25,37)).containsOnly("ADJUDICATOR");
                assertThat(count(runtime,"push_quality_golden_dataset_votes",wave)).isEqualTo(360);
                assertThat(count(runtime,"push_quality_golden_dataset_oracles",wave)).isEqualTo(120);
                assertThat(runtime.sql("SELECT status FROM push_quality_golden_dataset_waves WHERE id=:id").bind("id",wave)
                    .map((row,ignored)->row.get("status",String.class)).one().block(WAIT)).isNotEqualTo("READY");
            } else {
                assertThat(result.disposition()).isEqualTo(PushGoldenReviewWaveCoordinator.Disposition.FAILED);
                assertThat(progress.failureCode()).isEqualTo(behavior==Behavior.UNKNOWN
                    ? "GOLDEN_INFERENCE_UNKNOWN_IN_FLIGHT":"GOLDEN_REVIEW_ATTEMPTS_EXHAUSTED");
                assertThat(progress.adjudicated()).isZero();
                assertThat(calls.get()).isEqualTo(behavior==Behavior.UNKNOWN ? 0:2);
                assertThat(count(runtime,"push_quality_golden_dataset_votes",wave)).isZero();
            }
            int before=calls.get();
            assertThat(another.drain(lease,wave).block(WAIT).disposition()).isEqualTo(result.disposition());
            assertThat(calls.get()).isEqualTo(before);
            assertThatThrownBy(() -> runtime.sql("UPDATE push_quality_golden_wave_executions SET state='ACTIVE',completed_at=NULL WHERE wave_id=:wave")
                .bind("wave",wave).fetch().rowsUpdated().block(WAIT)).hasMessageContaining("GOLDEN_WAVE_EXECUTION_IMMUTABLE");
        } finally {
            http.stop(0); workers.shutdownNow();
            runtime.sql("""
                UPDATE push_quality_golden_pipeline_runs SET status='CANCELLED',completed_at=clock_timestamp(),
                    updated_at=clock_timestamp(),revision=revision+1 WHERE id=:id AND status='RUNNING'
                """).bind("id",runId).fetch().rowsUpdated().block(WAIT);
        }
    }
    private static long count(DatabaseClient database,String table,UUID wave) {
        return database.sql("SELECT count(*) AS n FROM "+table+" WHERE wave_id=:wave").bind("wave",wave)
            .map((row,ignored)->row.get("n",Long.class)).one().block(WAIT);
    }
    private static String hash(String text) { return PushEvaluatorQualityPolicyService.sha256Text(text); }
}
