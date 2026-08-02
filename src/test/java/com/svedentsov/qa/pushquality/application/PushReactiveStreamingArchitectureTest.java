package com.svedentsov.qa.pushquality.application;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.pushquality.application.PushExportPorts
        .ExportRepository;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.ColumnMapping;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.CsvRow;
import com.svedentsov.qa.pushquality.domain.PushExportContracts.ExportRow;
import com.svedentsov.qa.pushquality.domain.PushExportContracts.ExportRunContext;
import com.svedentsov.qa.pushquality.domain.PushExportContracts.ExportSnapshot;
import com.svedentsov.qa.pushquality.infrastructure.ApacheCommonsPushCsvParser;
import com.svedentsov.qa.pushquality.infrastructure
        .EncryptedFilesystemPushQualityArtifactStore;
import com.svedentsov.qa.pushquality.infrastructure.PushQualityStorageProperties;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.core.io.buffer.DefaultDataBufferFactory;
import reactor.blockhound.BlockHound;
import reactor.blockhound.BlockingOperationError;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;
import reactor.test.StepVerifier;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;
import java.util.List;
import java.util.UUID;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

@Tag("push-quality-architecture")
class PushReactiveStreamingArchitectureTest {

    private static final Path APPLICATION =
            Path.of("src/main/java/com/svedentsov/qa/pushquality/application");
    private static final Pattern BLOCK = Pattern.compile("\\.block\\s*\\(");

    @TempDir
    Path temporary;

    @BeforeAll
    static void installBlockHound() {
        BlockHound.install();
    }

    @Test
    void applicationLayerContainsNoBlockingReactorJoin() throws Exception {
        try (var paths = Files.walk(APPLICATION)) {
            List<Path> blocking = paths
                    .filter(Files::isRegularFile)
                    .filter(path -> path.toString().endsWith(".java"))
                    .filter(path -> {
                        try {
                            return BLOCK.matcher(Files.readString(path)).find();
                        } catch (Exception error) {
                            throw new IllegalStateException(error);
                        }
                    })
                    .toList();

            assertThat(blocking).isEmpty();
        }
    }

    @Test
    void blockHoundRejectsAControlBlockingCallOnParallelScheduler() {
        StepVerifier.create(Mono.fromCallable(() -> {
                            Thread.sleep(1);
                            return Boolean.TRUE;
                        })
                        .subscribeOn(Schedulers.parallel()))
                .expectError(BlockingOperationError.class)
                .verify();
    }

    @Test
    void reactiveCsvParserKeepsBlockingReaderOffParallelScheduler() {
        byte[] csv = ("user_id,title,description\r\n"
                + "u-1,first,description one\r\n"
                + "u-2,second,description two\r\n")
                .getBytes(StandardCharsets.UTF_8);
        var parser = new ApacheCommonsPushCsvParser();

        StepVerifier.create(parser.rows(
                                Flux.just(DefaultDataBufferFactory
                                        .sharedInstance.wrap(csv)),
                                new ColumnMapping(
                                        "user_id",
                                        "title",
                                        "description"
                                )
                        )
                        .publishOn(Schedulers.parallel(), 1))
                .expectNext(new CsvRow(
                        1,
                        "u-1",
                        "first",
                        "description one"
                ))
                .expectNext(new CsvRow(
                        2,
                        "u-2",
                        "second",
                        "description two"
                ))
                .verifyComplete();
    }

    @Test
    void reactiveEncryptedExportPipelineIsBlockHoundClean() {
        UUID projectId = UUID.randomUUID();
        UUID runId = UUID.randomUUID();
        UUID artifactId = UUID.randomUUID();
        ExportRunContext context = new ExportRunContext(
                projectId,
                runId,
                "a".repeat(64),
                "AVAILABLE",
                new ColumnMapping("user_id", "title", "description"),
                1,
                1,
                1,
                "b".repeat(64)
        );
        ExportSnapshot snapshot = new ExportSnapshot(
                context,
                List.of(),
                "c".repeat(64)
        );
        ExportRow row = row(runId);
        ExportRepository repository = mock(ExportRepository.class);
        when(repository.loadRowPage(
                eq(projectId),
                eq(runId),
                eq(0),
                anyInt()
        )).thenReturn(Mono.just(List.of(row)));
        when(repository.loadRowPage(
                eq(projectId),
                eq(runId),
                eq(1),
                anyInt()
        )).thenReturn(Mono.just(List.of()));
        when(repository.findCompletedRun(runId)).thenReturn(Mono.just(context));
        var writer = new PushExportStructuredWriter(
                repository,
                new ObjectMapper()
        );
        var artifacts = artifactStore();

        StepVerifier.create(artifacts.writeEphemeralExportReactive(
                                projectId,
                                runId,
                                artifactId,
                                output -> writer.writeStructuredJson(
                                        snapshot,
                                        "d".repeat(64),
                                        output
                                )
                        )
                        .subscribeOn(Schedulers.parallel()))
                .assertNext(stored -> {
                    assertThat(stored.plaintextBytes()).isPositive();
                    assertThat(stored.plaintextSha256())
                            .matches("[0-9a-f]{64}");
                })
                .verifyComplete();
    }

    private EncryptedFilesystemPushQualityArtifactStore artifactStore() {
        byte[] key = new byte[32];
        java.util.Arrays.fill(key, (byte) 31);
        return new EncryptedFilesystemPushQualityArtifactStore(
                new PushQualityStorageProperties(
                        temporary.toString(),
                        Base64.getEncoder().encodeToString(key)
                )
        );
    }

    private static ExportRow row(UUID runId) {
        return new ExportRow(
                stable(runId + ":row"),
                stable(runId + ":origin"),
                stable(runId + ":evaluation"),
                1,
                "e".repeat(64),
                "f".repeat(64),
                "PASS",
                "PASS",
                BigDecimal.valueOf(100),
                null,
                List.of(),
                "[]",
                List.of(),
                null,
                "[]",
                List.of(),
                null,
                false,
                1,
                "rules-v1",
                null,
                null,
                null,
                "recommend-v1"
        );
    }

    private static UUID stable(String value) {
        return UUID.nameUUIDFromBytes(value.getBytes(StandardCharsets.UTF_8));
    }
}
