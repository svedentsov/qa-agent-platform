package com.svedentsov.qa.pushquality.infrastructure;

import io.r2dbc.spi.ConnectionFactories;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.time.Duration;
import java.util.UUID;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushGoldenPipelineRunPort;

/** Test-only scheduled Spring worker JVM; payloads never cross process pipes or files. */
public final class GoldenWorkerFork {
    static void verifyCrash(org.springframework.r2dbc.core.DatabaseClient db,
        org.springframework.r2dbc.connection.R2dbcTransactionManager tx,com.fasterxml.jackson.databind.ObjectMapper mapper,
        com.svedentsov.qa.pushquality.application.PushProjectScopeAuthorizer projects,
        com.svedentsov.qa.iam.security.PermissionDecisionService permissions,UUID project,UUID program,String databaseUrl) throws Exception {
        var runs=new com.svedentsov.qa.pushquality.evaluatorquality.infrastructure.PostgresPushGoldenPipelineRunRepository(db,tx);
        var journal=new com.svedentsov.qa.pushquality.evaluatorquality.infrastructure.PostgresPushGoldenInferenceRepository(db,tx);
        var admission=new com.svedentsov.qa.pushquality.evaluatorquality.application.PushGoldenNativeAdmissionService(projects,permissions,
            new com.svedentsov.qa.pushquality.evaluatorquality.infrastructure.PostgresPushGoldenNativeAdmissionRepository(db),runs,
            new com.svedentsov.qa.pushquality.evaluatorquality.infrastructure.PostgresPushGoldenInferenceSettingsRepository(db,tx),
            new com.svedentsov.qa.pushquality.evaluatorquality.infrastructure.PostgresPushGoldenPipelineStageStateRepository(db,tx),
            mapper,tx,
            "native-fork-admission",new com.svedentsov.qa.pushquality.evaluatorquality.application.PushGoldenNativeAdmissionPort.Policy(32768,8192,15,10,5));
        var run=admission.start(project,program,"native-fork-"+UUID.randomUUID()).block(Duration.ofSeconds(30));
        var received=new java.util.concurrent.CountDownLatch(1);
        var release=new java.util.concurrent.CountDownLatch(1);
        var calls=new java.util.concurrent.atomic.AtomicInteger();
        var executor=java.util.concurrent.Executors.newVirtualThreadPerTaskExecutor();
        var http=com.sun.net.httpserver.HttpServer.create(new java.net.InetSocketAddress("127.0.0.1",0),0);
        http.setExecutor(executor);
        http.createContext("/api/chat",exchange->{
            calls.incrementAndGet(); received.countDown();
            try { release.await(60,java.util.concurrent.TimeUnit.SECONDS); }
            catch(InterruptedException interrupted) { Thread.currentThread().interrupt(); }
            finally { exchange.close(); }
        });
        http.start();
        try(var forks=new GoldenInferenceFork()) {
            String provider="http://127.0.0.1:"+http.getAddress().getPort();
            // Admission was made by the parent process. A different process must
            // respect its actual lease, not steal ownership for a faster test.
            org.awaitility.Awaitility.await().atMost(Duration.ofSeconds(110)).pollInterval(Duration.ofMillis(100)).until(()->
                runs.find(project,run.id()).block(Duration.ofSeconds(10)).leaseUntil().isBefore(java.time.Instant.now()));
            org.assertj.core.api.Assertions.assertThat(calls.get()).isZero();
            var original=start(forks,databaseUrl,provider,project,run.id());
            org.assertj.core.api.Assertions.assertThat(received.await(45,java.util.concurrent.TimeUnit.SECONDS)).as("scheduled Spring HTTP dispatch").isTrue();
            UUID operationId=db.sql("SELECT id FROM push_quality_golden_inference_operations WHERE original_run_id=:run AND state='IN_FLIGHT'")
                .bind("run",run.id()).map((row,metadata)->row.get("id",UUID.class)).one().block(Duration.ofSeconds(10));
            var before=journal.find(project,operationId).block(Duration.ofSeconds(10));
            var originalRequest=journal.request(project,operationId).block(Duration.ofSeconds(10));
            var owned=runs.find(project,run.id()).block(Duration.ofSeconds(10));
            org.assertj.core.api.Assertions.assertThat(original.isAlive()).isTrue();
            original.destroyForcibly();
            org.assertj.core.api.Assertions.assertThat(original.waitFor(10,java.util.concurrent.TimeUnit.SECONDS)).isTrue();
            org.assertj.core.api.Assertions.assertThat(original.exitValue()).isNotZero();
            release.countDown();
            org.awaitility.Awaitility.await().atMost(Duration.ofSeconds(110)).pollInterval(Duration.ofMillis(100)).until(()->
                runs.find(project,run.id()).block(Duration.ofSeconds(10)).leaseUntil().isBefore(java.time.Instant.now()));
            var first=start(forks,databaseUrl,provider,project,run.id());
            var second=start(forks,databaseUrl,provider,project,run.id());
            org.assertj.core.api.Assertions.assertThat(first.pid()).isNotEqualTo(second.pid());
            org.assertj.core.api.Assertions.assertThat(first.waitFor(60,java.util.concurrent.TimeUnit.SECONDS))
                .as("first recovery worker: %s",recoveryState(db,run.id())).isTrue();
            org.assertj.core.api.Assertions.assertThat(second.waitFor(60,java.util.concurrent.TimeUnit.SECONDS)).isTrue();
            org.assertj.core.api.Assertions.assertThat(first.exitValue()).isZero();
            org.assertj.core.api.Assertions.assertThat(second.exitValue()).isZero();
            var terminal=runs.find(project,run.id()).block(Duration.ofSeconds(10));
            org.assertj.core.api.Assertions.assertThat(terminal.status()).isEqualTo("FAILED");
            org.assertj.core.api.Assertions.assertThat(terminal.fenceGeneration()).isEqualTo(owned.fenceGeneration()+1);
            org.assertj.core.api.Assertions.assertThat(terminal.datasets()).isNotEmpty()
                .allSatisfy(value->org.assertj.core.api.Assertions.assertThat(value.status()).isEqualTo("FAILED"));
            var unknown=journal.find(project,operationId).block(Duration.ofSeconds(10));
            org.assertj.core.api.Assertions.assertThat(unknown.state()).isEqualTo(com.svedentsov.qa.pushquality.evaluatorquality.application.PushGoldenInferencePort.State.UNKNOWN);
            org.assertj.core.api.Assertions.assertThat(unknown.dispatchToken()).isEqualTo(before.dispatchToken());
            org.assertj.core.api.Assertions.assertThat(unknown.settings()).isEqualTo(before.settings());
            var retainedRequest=journal.request(project,operationId).block(Duration.ofSeconds(10));
            org.assertj.core.api.Assertions.assertThat(java.security.MessageDigest.isEqual(originalRequest.body(),retainedRequest.body()))
                .as("the prepared request survives the process crash byte-for-byte").isTrue();
            org.assertj.core.api.Assertions.assertThat(retainedRequest.bodySha256()).isEqualTo(originalRequest.bodySha256());
            org.assertj.core.api.Assertions.assertThat(unknown.failureCode()).isEqualTo("GOLDEN_INFERENCE_UNKNOWN_IN_FLIGHT");
            org.assertj.core.api.Assertions.assertThat(journal.response(project,operationId).block(Duration.ofSeconds(10))).isNull();
            org.assertj.core.api.Assertions.assertThat(calls.get()).as("three JVMs, one HTTP dispatch").isOne();
            var deadLease=new com.svedentsov.qa.pushquality.evaluatorquality.application.PushGoldenInferencePort.Lease(
                project,program,run.id(),owned.workerId(),owned.fencingToken(),owned.fenceGeneration());
            org.assertj.core.api.Assertions.assertThatThrownBy(()->journal.claim(deadLease,operationId).block(Duration.ofSeconds(10)))
                .hasMessageContaining("GOLDEN_INFERENCE_OWNER_FENCED");
        } finally { release.countDown(); http.stop(0); executor.shutdownNow(); }
    }

    static Process start(GoldenInferenceFork forks,String databaseUrl,String providerUrl,UUID project,UUID run) throws Exception {
        var process=forks.startProcess(GoldenWorkerFork.class);
        try(var out=new DataOutputStream(process.getOutputStream())) {
            out.writeUTF(databaseUrl); out.writeUTF(providerUrl);
            out.writeUTF(project.toString()); out.writeUTF(run.toString());
        }
        return process;
    }

    /** Diagnostic is deliberately restricted to lifecycle status/codes, never dataset or model values. */
    private static String recoveryState(org.springframework.r2dbc.core.DatabaseClient db,UUID run) {
        try {
            return db.sql("""
                SELECT concat(
                    'run=',r.status,':',r.stage,':',r.fence_generation,
                    ';datasets=',coalesce((SELECT string_agg(
                        d.status || ':' || d.stage || ':' || coalesce(d.failure_code,'NONE'),',' ORDER BY d.golden_dataset_id)
                        FROM push_quality_golden_pipeline_run_datasets d WHERE d.run_id=r.id),'NONE'),
                    ';dispatch=',coalesce((SELECT string_agg(
                        s.consecutive_failures::TEXT || ':' || coalesce(s.last_failure_code,'NONE'),',' ORDER BY s.golden_dataset_id)
                        FROM push_quality_golden_native_dataset_dispatch s WHERE s.run_id=r.id),'NONE'),
                    ';stages=',coalesce((SELECT string_agg(
                        a.stage || ':' || a.state || ':' || coalesce(a.failure_code,'NONE'),',' ORDER BY a.stage_rank,a.stage,a.attempt)
                        FROM push_quality_golden_pipeline_stage_attempts a WHERE a.run_id=r.id),'NONE')
                ) AS state
                FROM push_quality_golden_pipeline_runs r WHERE r.id=:run
                """).bind("run",run).map((row,ignored)->row.get("state",String.class)).one()
                .block(Duration.ofSeconds(10));
        } catch (Throwable ignored) {
            return "RECOVERY_STATE_UNAVAILABLE";
        }
    }

    public static void main(String[] ignored) {
        try(var input=new DataInputStream(System.in)) {
            String databaseUrl=input.readUTF(),providerUrl=input.readUTF();
            UUID project=UUID.fromString(input.readUTF()),run=UUID.fromString(input.readUTF());
            // Fail closed to the isolated migration-test database and local technical provider.
            if(!databaseUrl.matches("r2dbc:postgresql://qa_runtime:qa-runtime-test@[^/]+/push_golden_repository")
                || !providerUrl.matches("http://127\\.0\\.0\\.1:[0-9]+")) System.exit(21);
            try(var context=PushGoldenNativeSpringBootstrapTest.createContext(ConnectionFactories.get(databaseUrl),providerUrl,true)) {
                var runs=context.getBean(PushGoldenPipelineRunPort.class);
                long deadline=System.nanoTime()+Duration.ofMinutes(3).toNanos();
                while(System.nanoTime()<deadline) {
                    var current=runs.find(project,run).block(Duration.ofSeconds(10));
                    if(current!=null && !"RUNNING".equals(current.status())) {
                        if(!"FAILED".equals(current.status())) System.exit(22);
                        return;
                    }
                    Thread.sleep(100);
                }
                System.exit(24);
            }
        } catch(Throwable failure) {
            // Metadata-only exit code: never stringify exchange/SQL payloads.
            System.exit(23);
        }
    }
}
