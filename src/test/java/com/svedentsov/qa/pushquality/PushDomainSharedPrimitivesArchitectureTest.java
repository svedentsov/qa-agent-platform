package com.svedentsov.qa.pushquality;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("push-quality-architecture")
class PushDomainSharedPrimitivesArchitectureTest {

    private static final Path ROOT = Path.of(
            "src/main/java/com/svedentsov/qa/pushquality"
    );
    private static final Path DOMAIN = ROOT.resolve("domain");
    private static final Path APPLICATION = ROOT.resolve("application");
    private static final Path INFRASTRUCTURE = ROOT.resolve(
            "infrastructure"
    );
    private static final Pattern LIVE_LEASE = Pattern.compile(
            "lease_expires_at\\s*>\\s*"
                    + "(?:clock_timestamp\\(\\)|db_time\\.renewed_at)"
    );

    @Test
    void domainFacadesDelegateToVerticalOwners() throws IOException {
        String personalization = read(
                DOMAIN.resolve("PushPersonalizationContracts.java")
        );
        String metrics = read(DOMAIN.resolve("PushMetricContracts.java"));
        String rows = read(
                DOMAIN.resolve("PushRowEvaluationContracts.java")
        );
        String references = read(
                DOMAIN.resolve("PushReferenceContracts.java")
        );
        String evaluationPorts = read(
                APPLICATION.resolve("PushEvaluationPorts.java")
        );
        String audit = read(
                APPLICATION.resolve("PushQualityAuditPort.java")
        );

        assertThat(personalization)
                .contains("PushPersonalizationContractPolicy.*")
                .doesNotContain("private static BigDecimal probability(");
        assertThat(metrics)
                .contains("PushMetricContractPolicy.*")
                .contains("PushMetricResultDeserializer delegate")
                .doesNotContain("private static List<String> languages(");
        assertThat(rows)
                .contains("PushRowEvaluationContractPolicy.*")
                .doesNotContain("private static void generation(");
        assertThat(references)
                .contains("PushReferenceContractPolicy.*")
                .doesNotContain("private static String campaignType(");
        assertThat(evaluationPorts).doesNotContain(
                "interface PrivateArtifactStore",
                "interface CsvParser",
                "interface RunRepository",
                "interface WorkRepository",
                "interface StageProcessor",
                "interface StageHandler",
                "interface IngestionRepository",
                "interface EvaluationContextReader",
                "interface EvaluationFactWriter",
                "interface EvaluationProjectionReader",
                "interface EvaluationRepository",
                "interface RecipientHasher"
        );
        assertThat(audit)
                .contains(
                        "PushRunAuditPort",
                        "PushRowEvaluationAuditPort",
                        "PushExportAuditPort",
                        "PushAuditContractPolicy.*"
                )
                .doesNotContain("private static void requireCoordinates(");

        assertThat(lines(personalization)).isLessThanOrEqualTo(1_550);
        assertThat(lines(metrics)).isLessThanOrEqualTo(1_025);
        assertThat(lines(rows)).isLessThanOrEqualTo(900);
        assertThat(lines(references)).isLessThanOrEqualTo(600);
        assertThat(lines(evaluationPorts)).isLessThanOrEqualTo(425);
        assertThat(lines(audit)).isLessThanOrEqualTo(500);
    }

    @Test
    void retiredCompatibilityPathsCannotReturn() throws IOException {
        String evaluationWorker = read(ROOT.resolve("worker").resolve(
                "PushEvaluationWorker.java"
        ));
        String evaluationWorkPort = read(APPLICATION.resolve("port")
                .resolve("worker")
                .resolve("PushEvaluationWorkPort.java"));
        String rowWorkPort = read(APPLICATION.resolve(
                "PushRowEvaluationWorkPort.java"
        ));
        String exportPorts = read(APPLICATION.resolve(
                "PushExportPorts.java"
        ));
        String retentionPort = read(APPLICATION.resolve(
                "PushRetentionPort.java"
        ));
        String publicationPort = read(APPLICATION.resolve(
                "PushAgentOpsPublicationPort.java"
        ));
        String metricsPort = read(APPLICATION.resolve(
                "PushQualityMetricsPort.java"
        ));
        String telemetryPort = read(APPLICATION.resolve(
                "PushQualityTelemetryPort.java"
        ));
        String runRepository = read(INFRASTRUCTURE.resolve(
                "PostgresPushEvaluationRunRepository.java"
        ));
        String semanticCache = read(APPLICATION.resolve(
                "PushSemanticCacheService.java"
        ));

        assertThat(Files.exists(APPLICATION.resolve(
                "PushRowEvaluationPort.java"
        ))).isFalse();
        assertThat(Files.exists(APPLICATION.resolve(
                "PushSemanticCacheRetentionPort.java"
        ))).isFalse();
        assertThat(evaluationWorker)
                .contains("jobs::queueSnapshot")
                .doesNotContain("jobs.queueDepth(", "observeQueueDepth(");
        assertThat(evaluationWorkPort).doesNotContain(
                "queueDepth(",
                "default Mono<QueueSnapshot>",
                "default Mono<Instant> databaseTime"
        );
        assertThat(rowWorkPort).doesNotContain(
                "queueDepth(",
                "default Mono<PushWorkerLeaseMetricsPort.QueueSnapshot>"
        );
        assertThat(exportPorts).doesNotContain(
                "default Mono<PushWorkerLeaseMetricsPort.QueueSnapshot>"
        );
        assertThat(retentionPort).doesNotContain(
                "default Mono<PushWorkerLeaseMetricsPort.QueueSnapshot>"
        );
        assertThat(publicationPort).doesNotContain(
                "default Mono<PushWorkerLeaseMetricsPort.QueueSnapshot>"
        );
        assertThat(metricsPort).doesNotContain(
                "observeQueueDepth(",
                "default void",
                "noop()"
        );
        assertThat(telemetryPort).doesNotContain(
                "default <T>",
                "noop()"
        );
        assertThat(runRepository)
                .contains("PushQualityMetricsPort metrics")
                .doesNotContain("PushQualityOperationalMetrics metrics");
        assertThat(semanticCache)
                .contains("Instant authoritativeRetentionDeadline")
                .doesNotContain(
                        "PushSemanticCacheRetentionPort",
                        "retention.retentionDeadline("
                );
        assertThat(read(INFRASTRUCTURE.resolve(
                "ApacheCommonsPushCsvParser.java"
        ))).contains("implements PushCsvParserPort");
        assertThat(read(INFRASTRUCTURE.resolve(
                "PostgresPushDatasetRunArtifactStore.java"
        ))).contains("implements PushArtifactStorePort");
        assertThat(read(INFRASTRUCTURE.resolve(
                "PostgresPushEvaluationRepository.java"
        ))).contains("implements PushEvaluationRepositoryPort");
        assertThat(read(INFRASTRUCTURE.resolve(
                "PostgresPushEvaluationWorkRepository.java"
        ))).contains("implements PushEvaluationWorkPort");
    }

    @Test
    void productionCallersUseNarrowEvaluationAndAuditRoles()
            throws IOException {
        String uploadOwner = read(APPLICATION.resolve(
                "run/PushEvaluationUploadService.java"
        ));
        String startOwner = read(APPLICATION.resolve(
                "run/PushEvaluationStartService.java"
        ));
        String rescoreOwner = read(APPLICATION.resolve(
                "run/PushEvaluationRescoreService.java"
        ));
        assertThat(uploadOwner).contains(
                "PushArtifactStorePort artifactStore",
                "PushCsvParserPort csvParser",
                "PushRunRepositoryPort repository",
                "PushRunAuditPort audit"
        );
        assertThat(startOwner)
                .contains("PushRunRepositoryPort repository")
                .doesNotContain(
                        "PushArtifactStorePort artifactStore",
                        "PushCsvParserPort csvParser",
                        "PushRunAuditPort audit"
                );
        assertThat(rescoreOwner)
                .contains(
                        "PushArtifactStorePort artifactStore",
                        "PushRunRepositoryPort repository"
                )
                .doesNotContain(
                        "PushCsvParserPort csvParser",
                        "PushRunAuditPort audit"
                );
        assertThat(read(APPLICATION.resolve(
                "PushEvaluationExportService.java"
        ))).contains("PushExportAuditPort audit");
        assertThat(read(INFRASTRUCTURE.resolve(
                "PostgresPushRowEvaluationAuditOutboxWriter.java"
        ))).contains("PushRowEvaluationAuditPort audit");
        assertThat(read(INFRASTRUCTURE.resolve(
                "PostgresPushEvaluationRunRepository.java"
        ))).contains("PushRunAuditPort audit");
        assertThat(read(INFRASTRUCTURE.resolve(
                "PostgresPushExportRepository.java"
        ))).contains("PushExportAuditPort audit");
    }

    @Test
    void persistenceEnginesUseTypedReadersBindersAndSqlPolicies()
            throws IOException {
        String row = read(INFRASTRUCTURE.resolve(
                "PostgresPushRowEvaluationPersistence.java"
        ));
        String evaluation = read(INFRASTRUCTURE.resolve(
                "PostgresPushEvaluationPersistence.java"
        ));
        String combined = row + evaluation;

        assertThat(combined)
                .contains(
                        "PushR2dbcRowReaders",
                        "PushR2dbcJsonCodec",
                        "PushEvaluationContextRowMapper"
                )
                .doesNotContain(
                        "private static int number(",
                        "private static long longNumber(",
                        "private static Instant instant(",
                        "private static Instant nullableInstant(",
                        "private JsonNode jsonNode(",
                        "private Json json(",
                        "private static <T> DatabaseClient.GenericExecuteSpec"
                );
        // Cancellation adds three locked reads and three fenced writes while
        // keeping every statement on the typed persistence boundary.
        assertThat(textBlocks(row))
                .as("49 typed SQL statements including cancellation fencing")
                .isEqualTo(49);
        // loadReusableSemanticResults is an explicit typed read of immutable
        // completed-run results; countPartialEvaluations keeps PARTIAL,
        // ABSTAINED and FAILED evaluator outcomes visible to the batch verdict.
        assertThat(textBlocks(evaluation))
                .as("31 audited typed SQL statements, including reusable and partial outcomes")
                .isEqualTo(31);
        assertThat(occurrences(row, "liveLeaseStatement(\"\"\""))
                .isEqualTo(matches(LIVE_LEASE, row));
        assertThat(occurrences(evaluation, "liveLeaseStatement(\"\"\""))
                .isEqualTo(matches(LIVE_LEASE, evaluation));
        assertThat(row).contains("databaseClockStatement(\"\"\"");
        assertThat(evaluation)
                .contains("evaluationContexts.map(row)")
                .doesNotContain("private EvaluationContext mapEvaluationContext(");
        assertThat(lines(row)).isLessThanOrEqualTo(3_650);
        // countPartialEvaluations keeps its outcome audit SQL explicit. The
        // 2,825-line ceiling leaves only 11 lines above the current source.
        assertThat(lines(evaluation)).isLessThanOrEqualTo(2_825);
    }

    @Test
    void r2dbcMapperLayerDoesNotExposeAGenericRepositoryAbstraction()
            throws IOException {
        String reader = read(INFRASTRUCTURE.resolve("r2dbc").resolve(
                "PushR2dbcRowReader.java"
        ));
        assertThat(Files.exists(INFRASTRUCTURE.resolve("r2dbc").resolve(
                "PushStoredPlanFindingRowMapper.java"
        ))).isFalse();
        String contextMapper = read(INFRASTRUCTURE.resolve("r2dbc").resolve(
                "PushEvaluationContextRowMapper.java"
        ));

        assertThat(reader)
                .contains(
                        "requiredInt(String column)",
                        "requiredLong(String column)",
                        "requiredDecimal(String column)",
                        "requiredInstant(String column)"
                )
                .doesNotContain(
                        "Class<T> targetType",
                        "Map<String, Object>",
                        "java.lang.reflect"
                );
        assertThat(contextMapper)
                .contains("EvaluationContext map(Row row)")
                .doesNotContain("<T>", "Function<Row");
    }

    private static String read(Path path) throws IOException {
        return Files.readString(path);
    }

    private static long lines(String source) {
        return source.lines().count();
    }

    private static int textBlocks(String source) {
        return occurrences(source, "\"\"\"") / 2;
    }

    private static int matches(Pattern pattern, String source) {
        int count = 0;
        var matcher = pattern.matcher(source);
        while (matcher.find()) {
            count++;
        }
        return count;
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
}
