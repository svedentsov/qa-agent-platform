package com.svedentsov.qa.pushquality.infrastructure;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.pushquality.dataset.application.*;
import com.svedentsov.qa.pushquality.dataset.infrastructure.PostgresPushGoldenWorkingSuccessorControlRepository;
import com.svedentsov.qa.pushquality.evaluatorquality.application.*;
import io.r2dbc.spi.ConnectionFactories;
import org.springframework.r2dbc.connection.R2dbcTransactionManager;
import org.springframework.r2dbc.core.DatabaseClient;
import reactor.core.publisher.Mono;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.time.Clock;
import java.time.Duration;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/** Test-only process boundary at committed CONTROL_PASSED ownership, before release. */
public final class GoldenPublicationFork {
    private static final Duration QUERY = Duration.ofSeconds(10);

    static void verifyCrash(DatabaseClient db, String databaseUrl, UUID golden) {
        try (var forks = new GoldenInferenceFork()) {
            long before = generation(db, golden);
            var original = start(forks, databaseUrl, golden, true);
            org.awaitility.Awaitility.await().atMost(Duration.ofSeconds(45)).until(() ->
                generation(db, golden) == before + 1);
            assertThat(original.isAlive()).isTrue();
            assertThat(state(db, golden)).isEqualTo("CONTROL_PASSED");
            original.destroyForcibly();
            assertThat(original.waitFor(10, TimeUnit.SECONDS)).isTrue();
            assertThat(original.exitValue()).isNotZero();
            assertThat(db.sql("SELECT count(*) AS n FROM push_quality_golden_working_release_receipts WHERE golden_dataset_id=:id")
                .bind("id", golden).map((r,m) -> r.get("n",Long.class)).one().block(QUERY)).isZero();
            // Do not rewrite the clock/lease to make recovery pass sooner.
            org.awaitility.Awaitility.await().atMost(Duration.ofSeconds(110)).until(() ->
                Boolean.TRUE.equals(db.sql("SELECT lease_until <= clock_timestamp() AS expired FROM push_quality_golden_working_successors WHERE golden_dataset_id=:id")
                    .bind("id",golden).map((r,m) -> r.get("expired",Boolean.class)).one().block(QUERY)));
            var first = start(forks, databaseUrl, golden, false);
            var second = start(forks, databaseUrl, golden, false);
            assertThat(first.pid()).isNotEqualTo(second.pid());
            assertThat(first.waitFor(60, TimeUnit.SECONDS)).isTrue();
            assertThat(second.waitFor(60, TimeUnit.SECONDS)).isTrue();
            assertThat(first.exitValue()).isZero();
            assertThat(second.exitValue()).isZero();
            assertThat(state(db,golden)).isEqualTo("RELEASED");
            assertThat(generation(db,golden)).isEqualTo(before + 2);
            assertThat(db.sql("SELECT count(*) AS n FROM push_quality_golden_working_release_receipts WHERE golden_dataset_id=:id")
                .bind("id", golden).map((r,m) -> r.get("n",Long.class)).one().block(QUERY)).isOne();
        } catch (Exception failure) {
            throw new AssertionError("Golden publication JVM recovery failed", failure);
        }
    }

    private static long generation(DatabaseClient db, UUID golden) {
        return db.sql("SELECT fence_generation FROM push_quality_golden_working_successors WHERE golden_dataset_id=:id")
            .bind("id",golden).map((r,m) -> r.get("fence_generation",Long.class)).one().block(QUERY);
    }

    private static String state(DatabaseClient db, UUID golden) {
        return db.sql("SELECT state FROM push_quality_golden_working_successors WHERE golden_dataset_id=:id")
            .bind("id",golden).map((r,m) -> r.get("state",String.class)).one().block(QUERY);
    }

    private static Process start(GoldenInferenceFork forks, String databaseUrl, UUID golden, boolean hold) throws Exception {
        var process = forks.startProcess(GoldenPublicationFork.class);
        try (var output = new DataOutputStream(process.getOutputStream())) {
            output.writeUTF(databaseUrl);
            output.writeUTF(golden.toString());
            output.writeBoolean(hold);
        }
        return process;
    }

    public static void main(String[] ignored) {
        try (var input = new DataInputStream(System.in)) {
            String databaseUrl = input.readUTF();
            UUID golden = UUID.fromString(input.readUTF());
            boolean hold = input.readBoolean();
            if (!databaseUrl.matches("r2dbc:postgresql://qa_runtime:qa-runtime-test@[^/]+/push_golden_repository"))
                System.exit(21);
            // No technical provider is started: publication must not dispatch inference.
            try (var context = PushGoldenNativeSpringBootstrapTest.createContext(
                    ConnectionFactories.get(databaseUrl), "http://127.0.0.1:1", false)) {
                var db = context.getBean(DatabaseClient.class);
                var mapper = context.getBean(ObjectMapper.class);
                var repository = new PostgresPushGoldenWorkingSuccessorControlRepository(
                        db, mapper, context.getBean(R2dbcTransactionManager.class)) {
                    @Override public Mono<Claimed> claimNext(String owner, Duration lease) {
                        return super.claimNext(owner,lease).flatMap(claim -> {
                            if (!claim.goldenDatasetId().equals(golden) || !claim.state().equals("CONTROL_PASSED"))
                                return Mono.error(new IllegalStateException("UNEXPECTED_PUBLICATION_CLAIM"));
                            // Test-only crash latch after the real repository commits ownership.
                            return hold ? Mono.never() : Mono.just(claim);
                        });
                    }
                };
                var processor = new PushGoldenWorkingSuccessorControlProcessor(repository,
                    context.getBean(PushDatasetTestRunPort.class), context.getBean(PushDatasetTestRunService.class),
                    context.getBean(PushGoldenDatasetCorpusService.class), mapper, Clock.systemUTC(),
                    context.getBean(PushGoldenWorkerIdentity.class));
                long deadline = System.nanoTime() + Duration.ofSeconds(45).toNanos();
                while (System.nanoTime() < deadline) {
                    if ("RELEASED".equals(state(db,golden))) return;
                    processor.processNext().block(Duration.ofMinutes(3));
                    Thread.sleep(100);
                }
                System.exit(24);
            }
        } catch (Throwable failure) {
            // Never emit connection details, payloads or SQL parameter values.
            System.exit(23);
        }
    }
}
