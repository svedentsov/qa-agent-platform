package com.svedentsov.qa.pushquality;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("push-quality-architecture")
class PushPersistenceDecompositionArchitectureTest {

    private static final Path APPLICATION = Path.of(
            "src/main/java/com/svedentsov/qa/pushquality/application"
    );
    private static final Path INFRASTRUCTURE = Path.of(
            "src/main/java/com/svedentsov/qa/pushquality/infrastructure"
    );
    private static final Path EVALUATOR_QUALITY_INFRASTRUCTURE = Path.of(
            "src/main/java/com/svedentsov/qa/pushquality/evaluatorquality",
            "infrastructure"
    );

    @Test
    void compatibilityFacadesOwnTheOnlyOuterTransactionBoundary()
            throws IOException {
        String rowFacade = read("PostgresPushRowEvaluationRepository.java");
        String rowPersistence = read(
                "PostgresPushRowEvaluationPersistence.java"
        );
        String evaluationFacade = read(
                "PostgresPushEvaluationRepository.java"
        );
        String evaluationPersistence = read(
                "PostgresPushEvaluationPersistence.java"
        );

        assertThat(rowFacade)
                .contains("TransactionalOperator")
                .contains("CommandLedgerStore")
                .contains("LeaseStore")
                .contains("CompletionFactWriter")
                .contains("ProjectionWriter")
                .contains("ReadStore")
                .doesNotContain("database.sql(");
        assertThat(evaluationFacade)
                .contains("TransactionalOperator")
                .contains("ContextReadStore")
                .contains("CompletionFactWriter")
                .contains("ProjectionReadStore")
                .doesNotContain("database.sql(");
        assertThat(rowPersistence)
                .doesNotContain(
                        "TransactionalOperator",
                        "ReactiveTransactionManager",
                        ".transactional("
                );
        assertThat(evaluationPersistence)
                .doesNotContain(
                        "TransactionalOperator",
                        "ReactiveTransactionManager",
                        ".transactional("
                );
        // Start, retry and cancellation each retain one facade-owned outer
        // boundary; cancellation must never open a nested persistence tx.
        assertThat(occurrences(rowFacade, ".transactional("))
                .isEqualTo(7);
        assertThat(occurrences(evaluationFacade, ".transactional("))
                .isEqualTo(2);
        assertThat(Files.readAllLines(INFRASTRUCTURE.resolve(
                "PostgresPushRowEvaluationRepository.java"
        ))).hasSizeLessThan(350);
        assertThat(Files.readAllLines(INFRASTRUCTURE.resolve(
                "PostgresPushEvaluationRepository.java"
        ))).hasSizeLessThan(350);
    }

    @Test
    void rowAuditWritesJoinTheFacadeOwnedTransaction() throws IOException {
        String stores = read("PushRowEvaluationPersistenceStores.java");
        String auditWriter = read(
                "PostgresPushRowEvaluationAuditOutboxWriter.java"
        );
        String persistence = read(
                "PostgresPushRowEvaluationPersistence.java"
        );

        assertThat(stores).contains("interface AuditOutboxWriter");
        assertThat(auditWriter)
                .contains("registerInCurrentTransaction")
                .doesNotContain(
                        "TransactionalOperator",
                        "ReactiveTransactionManager"
                );
        assertThat(persistence)
                .contains("auditOutbox.started(")
                .contains("auditOutbox.retryRequested(")
                .contains("auditOutbox.completed(")
                .contains(".failed(")
                .doesNotContain(
                        "PushQualityAuditReceiptBoundary",
                        "PushQualityAuditPort"
                );
    }

    @Test
    void applicationCallersDependOnNarrowRolePorts() throws IOException {
        assertThat(readApplication("PushRowEvaluationService.java"))
                .contains("PushRowEvaluationCommandPort")
                .doesNotContain("PushRowEvaluationPort evaluations");
        assertThat(readWorker("PushRowEvaluationWorker.java"))
                .contains("PushRowEvaluationWorkPort")
                .doesNotContain("PushRowEvaluationPort jobs");
        assertThat(readApplication("PushBatchAggregationService.java"))
                .contains("EvaluationProjectionReader")
                .doesNotContain("EvaluationRepository repository");
        assertThat(readApplication("PushRowEvaluationProcessor.java"))
                .contains("EvaluationContextReader")
                .doesNotContain("EvaluationRepository repository");
        assertThat(readApplication("PushSemanticClusteringService.java"))
                .contains("EvaluationContextReader")
                .doesNotContain("EvaluationRepository evaluations");
        assertThat(readApplication("PushDeterministicEvaluationService.java"))
                .contains(
                        "EvaluationContextReader contexts",
                        "EvaluationFactWriter facts",
                        "EvaluationProjectionReader projections"
                )
                .doesNotContain("EvaluationRepository repository;");
    }

    @Test
    void repositoryBeansRemainProxyableBySpring() throws IOException {
        try (Stream<Path> sources = Files.list(
                EVALUATOR_QUALITY_INFRASTRUCTURE
        )) {
            sources.filter(path -> path.toString().endsWith(".java"))
                    .forEach(path -> assertThat(readNormalized(path))
                            .as("repository bean %s", path.getFileName())
                            .doesNotContain(
                                    "@Repository\npublic final class"
                            ));
        }
    }

    private static String read(String name) throws IOException {
        return Files.readString(INFRASTRUCTURE.resolve(name));
    }

    private static String readApplication(String name) throws IOException {
        return Files.readString(APPLICATION.resolve(name));
    }

    private static String readWorker(String name) throws IOException {
        return Files.readString(Path.of(
                "src/main/java/com/svedentsov/qa/pushquality/worker",
                name
        ));
    }

    private static int occurrences(String source, String token) {
        int count = 0;
        int offset = 0;
        while ((offset = source.indexOf(token, offset)) >= 0) {
            count++;
            offset += token.length();
        }
        return count;
    }

    private static String readNormalized(Path path) {
        try {
            return Files.readString(path).replace("\r\n", "\n");
        } catch (IOException exception) {
            throw new IllegalStateException(
                    "Cannot read architecture source " + path,
                    exception
            );
        }
    }
}
