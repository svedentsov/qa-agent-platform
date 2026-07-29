package com.svedentsov.qa.pushquality.worker;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

class PushFencedWorkerProtocolContractTest {

    private static final Path WORKERS = Path.of(
            "src/main/java/com/svedentsov/qa/pushquality/worker"
    );

    @ParameterizedTest
    @MethodSource("workers")
    void everyDurableWorkerUsesTheSharedFencedRunner(
            String sourceFile,
            String workerKind
    ) throws IOException {
        String source = Files.readString(WORKERS.resolve(sourceFile));

        assertThat(source)
                .contains(
                        "FencedLeaseRunner leaseRunner",
                        "new FencedLeaseRunner(",
                        "leaseRunner.run(",
                        "leaseRunner.observeQueue(",
                        "WorkerKind." + workerKind
                )
                .doesNotContain("Mono.when(outcome.then(), heartbeat)");
    }

    private static Stream<Arguments> workers() {
        return Stream.of(
                Arguments.of("PushEvaluationWorker.java", "EVALUATION"),
                Arguments.of("PushRowEvaluationWorker.java", "ROW"),
                Arguments.of("PushExportWorker.java", "EXPORT"),
                Arguments.of("PushRetentionWorker.java", "RETENTION"),
                Arguments.of(
                        "PushAgentOpsPublicationWorker.java",
                        "PUBLICATION"
                )
        );
    }
}
