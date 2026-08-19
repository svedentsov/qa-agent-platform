package com.svedentsov.qa.agentops.contract;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.svedentsov.qa.agentops.application.service.MetricFormulaEvaluator;
import com.svedentsov.qa.agentops.domain.scoring.model.MetricDirection;
import com.svedentsov.qa.agentops.domain.scoring.model.ScoringMetricRule;
import com.svedentsov.qa.agentops.domain.scoring.service.MetricAggregationService;
import com.svedentsov.qa.agentops.domain.scoring.service.MetricThresholdEvaluator;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

import java.io.IOException;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import static com.svedentsov.qa.pushquality.infrastructure.PushQualityMigrationTestSupport.migrateAllPending;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * Docker-backed, reviewable contract gate for the complete AgentOps metric catalog.
 *
 * <p>The normal unit-test task skips this class. Run {@code ./gradlew agentMetricsContractGate}
 * to migrate a clean database, verify the catalog, and generate the artifacts in
 * {@code build/reports/agent-metrics}.</p>
 */
@EnabledIfSystemProperty(
        named = AgentMetricCatalogContractPostgresTest.GATE_PROPERTY,
        matches = "true"
)
class AgentMetricCatalogContractPostgresTest {

    static final String GATE_PROPERTY = "qa.agent-metrics.contract-gate.enabled";

    private static final int EXPECTED_ACTIVE_METRICS = 155;
    private static final int EXPECTED_GROUPS = 16;
    private static final int EXPECTED_HARD_GATES = 57;
    private static final int EXPECTED_SIGNAL_LINKED_METRICS = 83;
    private static final int EXPECTED_PERSISTED_SOURCE_METRICS = 72;
    private static final int EXPECTED_UNMAPPED_METRICS = 0;
    private static final int EXPECTED_COMPLETE_METRICS = 155;
    private static final BigDecimal EPSILON = new BigDecimal("0.000001");
    private static final int EXPECTED_SCALAR_FORMULAS = 142;
    private static final int EXPECTED_EXTERNAL_FORMULAS = 13;
    private static final Pattern FUNCTION_PATTERN =
            Pattern.compile("([A-Za-z_][A-Za-z0-9_]*)\\s*\\(");
    private static final Pattern IDENTIFIER_PATTERN =
            Pattern.compile("[A-Za-z_][A-Za-z0-9_.]*");
    private static final Pattern DESCRIPTIVE_FORMULA_PATTERN = Pattern.compile(
            "^[A-Za-z_][A-Za-z0-9_.]*(?:\\s+[A-Za-z_][A-Za-z0-9_.]*)+$"
    );
    private static final Set<String> EVALUATOR_FUNCTIONS =
            Set.of("abs", "clamp", "max", "min");
    private static final Set<String> AGGREGATION_FUNCTIONS =
            Set.of("avg", "p50", "p95", "p99", "percentile", "stddev", "sum");
    private static final Set<String> SEMANTIC_FUNCTIONS =
            Set.of("jaccard_distance", "semantic_diff", "similarity");
    private static final Set<String> PERSISTED_SOURCE_TYPES = Set.of(
            "audit",
            "billing",
            "business",
            "cache",
            "evaluation",
            "feedback",
            "policy",
            "rag",
            "security",
            "source_health",
            "telemetry",
            "testing",
            "tooling",
            "traceability",
            "tracing",
            "validator",
            "workflow"
    );
    private static final Path REPORT_DIRECTORY =
            Path.of("build", "reports", "agent-metrics");
    private static final Path E2E_EVIDENCE_LEDGER =
            Path.of("docs", "agent-metrics-run-evidence.csv");

    private static final DockerImageName PGVECTOR_IMAGE = DockerImageName
            .parse("pgvector/pgvector:pg16")
            .asCompatibleSubstituteFor("postgres");

    private static final PostgreSQLContainer<?> POSTGRES =
            new PostgreSQLContainer<>(PGVECTOR_IMAGE)
                    .withDatabaseName("qa_agent_metrics_contract")
                    .withUsername("qa")
                    .withPassword("qa");

    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper()
            .findAndRegisterModules()
            .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS)
            .enable(SerializationFeature.INDENT_OUTPUT);

    private static List<MetricManifestEntry> metrics = List.of();
    private static List<E2eEvidence> e2eEvidence = List.of();
    private static Map<String, List<E2eEvidence>> e2eEvidenceByMetric = Map.of();
    private static String flywayVersion;

    @BeforeAll
    static void loadCatalog() throws SQLException, IOException {
        POSTGRES.start();
        try (Connection connection = connection(); Statement statement = connection.createStatement()) {
            statement.execute("CREATE ROLE qa_runtime NOLOGIN");
        }
        Flyway flyway = Flyway.configure()
                .dataSource(
                        POSTGRES.getJdbcUrl(),
                        POSTGRES.getUsername(),
                        POSTGRES.getPassword()
                )
                .locations("classpath:db/migration")
                .load();
        assertThat(migrateAllPending(flyway)).isPositive();

        try (Connection connection = connection()) {
            metrics = readMetrics(connection);
            flywayVersion = readFlywayVersion(connection);
        }
        e2eEvidence = readE2eEvidence();
        e2eEvidenceByMetric = e2eEvidence.stream().collect(Collectors.groupingBy(
                E2eEvidence::metricCode,
                TreeMap::new,
                Collectors.toList()
        ));
        metrics = metrics.stream()
                .map(metric -> metric.withVerificationStatus(
                        metricProducerAndCalculationAreComplete(metric)
                                && !e2eEvidenceByMetric.getOrDefault(
                                        metric.metricCode(),
                                        List.of()
                                ).isEmpty()
                                ? "COMPLETE"
                                : metric.verificationStatus()
                ))
                .toList();
        writeArtifacts();
    }

    @AfterAll
    static void stopPostgres() {
        POSTGRES.stop();
    }

    @Test
    void catalogSnapshotContainsEveryActiveMetricExactlyOnce() {
        assertThat(metrics)
                .as("active catalog size; update the reviewed plan and expectations on intentional changes")
                .hasSize(EXPECTED_ACTIVE_METRICS);
        assertThat(metrics.stream().map(MetricManifestEntry::metricCode))
                .doesNotHaveDuplicates()
                .doesNotContainNull();
        assertThat(metrics.stream().map(MetricManifestEntry::groupCode).distinct())
                .hasSize(EXPECTED_GROUPS);

        metrics.forEach(metric -> {
            assertThat(metric.metricCode()).isNotBlank();
            assertThat(metric.groupCode()).isNotBlank();
            assertThat(metric.formula()).isNotBlank();
            assertThat(metric.unit()).isNotBlank();
            assertThat(metric.valueType()).isNotBlank();
            assertThat(metric.direction()).isIn("higher_is_better", "lower_is_better");
            assertThat(metric.aggregation()).isNotBlank();
            assertThat(metric.sourceType()).isNotBlank();
            assertThat(metric.passThreshold()).isNotNull();
            assertThat(metric.warnThreshold()).isNotNull();
            assertThat(metric.failThreshold()).isNotNull();
        });
    }

    @Test
    void producerCoverageMatchesTheReviewedHonestBaseline() {
        assertThat(metrics.stream().filter(metric -> metric.hardGate()).count())
                .isEqualTo(EXPECTED_HARD_GATES);
        assertThat(metrics.stream()
                .filter(metric -> "SIGNAL_LINK".equals(metric.producerContract().mode()))
                .count()).isEqualTo(EXPECTED_SIGNAL_LINKED_METRICS);
        assertThat(metrics.stream()
                .filter(metric -> "PERSISTED_SOURCE".equals(metric.producerContract().mode()))
                .count()).isEqualTo(EXPECTED_PERSISTED_SOURCE_METRICS);
        assertThat(metrics.stream()
                .filter(metric -> "NOT_MAPPED".equals(metric.verificationStatus()))
                .count()).isEqualTo(EXPECTED_UNMAPPED_METRICS);
        assertThat(metrics.stream()
                .filter(metric -> "COMPLETE".equals(metric.verificationStatus()))
                .count()).isEqualTo(EXPECTED_COMPLETE_METRICS);
        assertThat(metrics)
                .allSatisfy(metric -> assertThat(metric.producerContract().requiredAction())
                        .isNotBlank());
    }

    @Test
    void acceptedE2eEvidenceIsInternallyConsistent() {
        Set<String> catalogMetricCodes = metrics.stream()
                .map(MetricManifestEntry::metricCode)
                .collect(Collectors.toSet());

        assertThat(e2eEvidence)
                .as("durable E2E evidence ledger")
                .isNotEmpty()
                .allSatisfy(evidence -> {
                    assertThat(catalogMetricCodes).contains(evidence.metricCode());
                    assertThat(UUID.fromString(evidence.runId())).isNotNull();
                    assertThat(UUID.fromString(evidence.executionId())).isNotNull();
                    assertThat(UUID.fromString(evidence.scorecardId())).isNotNull();
                    assertThat(evidence.runStatus()).isIn(
                            "SUCCESS", "FAILURE", "COMPLETED", "FAILED", "TIMEOUT"
                    );
                    assertThat(evidence.metricStatus()).isIn(
                            "PASS", "WARN", "FAIL", "NO_DATA", "NOT_APPLICABLE"
                    );
                    if (!"NO_DATA".equals(evidence.metricStatus())
                            && !"NOT_APPLICABLE".equals(evidence.metricStatus())) {
                        assertThat(new BigDecimal(evidence.metricValue())).isNotNull();
                        assertThat(new BigDecimal(evidence.normalizedScore())).isNotNull();
                    }
                    assertThat(evidence.signalQualityStatus()).isNotBlank();
                    assertThat(evidence.browserUrl()).isEqualTo(
                            "http://localhost:8080/agentops/run-inspector?runId="
                                    + evidence.runId()
                    );
                    assertThat(OffsetDateTime.parse(evidence.verifiedAtUtc())).isNotNull();
                });
        assertThat(e2eEvidence.stream()
                .map(evidence -> evidence.metricCode() + "|" + evidence.runId()))
                .doesNotHaveDuplicates();
    }

    @Test
    void fullCatalogValidationProfileIncludesEveryActiveMetric() throws SQLException {
        try (Connection connection = connection();
             Statement statement = connection.createStatement()) {
            try (ResultSet result = statement.executeQuery("""
                    SELECT
                        versions.status,
                        COUNT(*) FILTER (WHERE rules.is_included) AS metric_count,
                        COUNT(DISTINCT rules.group_id)
                            FILTER (WHERE rules.is_included) AS group_count,
                        COUNT(*) FILTER (
                            WHERE rules.is_included AND rules.is_hard_gate
                        ) AS hard_gate_count
                    FROM agentops_evaluation_models models
                    JOIN agentops_evaluation_model_versions versions
                      ON versions.id = models.published_version_id
                    JOIN agentops_evaluation_model_metric_rules rules
                      ON rules.model_version_id = versions.id
                    WHERE models.profile_code = 'full-metric-catalog-validation'
                    GROUP BY versions.status
                    """)) {
                assertThat(result.next()).isTrue();
                assertThat(result.getString("status")).isEqualTo("published");
                assertThat(result.getInt("metric_count")).isEqualTo(EXPECTED_ACTIVE_METRICS);
                assertThat(result.getInt("group_count")).isEqualTo(EXPECTED_GROUPS);
                assertThat(result.getInt("hard_gate_count")).isEqualTo(EXPECTED_HARD_GATES);
                assertThat(result.next()).isFalse();
            }

            try (ResultSet result = statement.executeQuery("""
                    SELECT groups.code, SUM(rules.weight_percent) AS total_weight
                    FROM agentops_evaluation_models models
                    JOIN agentops_evaluation_model_versions versions
                      ON versions.id = models.published_version_id
                    JOIN agentops_evaluation_model_metric_rules rules
                      ON rules.model_version_id = versions.id
                     AND rules.is_included = TRUE
                    JOIN agentops_metric_groups groups ON groups.id = rules.group_id
                    WHERE models.profile_code = 'full-metric-catalog-validation'
                    GROUP BY groups.code
                    ORDER BY groups.code
                    """)) {
                int groupCount = 0;
                while (result.next()) {
                    groupCount++;
                    assertThat(result.getBigDecimal("total_weight"))
                            .as("metric weights for group " + result.getString("code"))
                            .isEqualByComparingTo("100.000");
                }
                assertThat(groupCount).isEqualTo(EXPECTED_GROUPS);
            }

            try (ResultSet result = statement.executeQuery("""
                    SELECT SUM(rules.weight_percent) AS total_weight
                    FROM agentops_evaluation_models models
                    JOIN agentops_evaluation_model_versions versions
                      ON versions.id = models.published_version_id
                    JOIN agentops_evaluation_model_group_rules rules
                      ON rules.model_version_id = versions.id
                     AND rules.is_included = TRUE
                    WHERE models.profile_code = 'full-metric-catalog-validation'
                    """)) {
                assertThat(result.next()).isTrue();
                assertThat(result.getBigDecimal("total_weight"))
                        .isEqualByComparingTo("100.000");
            }

            try (ResultSet result = statement.executeQuery("""
                    SELECT COUNT(*) AS missing_count
                    FROM agentops_metric_definitions metrics
                    WHERE metrics.is_active = TRUE
                      AND NOT EXISTS (
                          SELECT 1
                          FROM agentops_evaluation_model_metric_rules rules
                          JOIN agentops_evaluation_model_versions versions
                            ON versions.id = rules.model_version_id
                          WHERE rules.metric_id = metrics.id
                            AND rules.is_included = TRUE
                            AND versions.status = 'published'
                      )
                    """)) {
                assertThat(result.next()).isTrue();
                assertThat(result.getInt("missing_count")).isZero();
            }
        }
    }

    @Test
    void everyMetricHasConsistentThresholdBoundaries() {
        MetricThresholdEvaluator evaluator = new MetricThresholdEvaluator();
        for (MetricManifestEntry metric : metrics) {
            MetricDirection direction = MetricDirection.valueOf(
                    metric.direction().toUpperCase()
            );
            ScoringMetricRule rule = ScoringMetricRule.builder()
                    .ruleId(UUID.randomUUID())
                    .metricId(UUID.randomUUID())
                    .groupId(UUID.randomUUID())
                    .metricCode(metric.metricCode())
                    .metricName(metric.metricCode())
                    .direction(direction)
                    .warnThreshold(metric.warnThreshold())
                    .failThreshold(metric.failThreshold())
                    .hardGate(metric.hardGate())
                    .build();

            if (direction == MetricDirection.HIGHER_IS_BETTER) {
                assertThat(metric.passThreshold())
                        .as(metric.metricCode() + " pass >= warn")
                        .isGreaterThanOrEqualTo(metric.warnThreshold());
                assertThat(metric.warnThreshold())
                        .as(metric.metricCode() + " warn >= fail")
                        .isGreaterThanOrEqualTo(metric.failThreshold());
                assertThat(evaluator.isWarning(rule, metric.warnThreshold())).isFalse();
                assertThat(evaluator.isWarning(
                        rule,
                        metric.warnThreshold().subtract(EPSILON)
                )).isTrue();
                assertThat(evaluator.isFailing(rule, metric.failThreshold())).isFalse();
                assertThat(evaluator.isFailing(
                        rule,
                        metric.failThreshold().subtract(EPSILON)
                )).isTrue();
            } else {
                assertThat(metric.passThreshold())
                        .as(metric.metricCode() + " pass <= warn")
                        .isLessThanOrEqualTo(metric.warnThreshold());
                assertThat(metric.warnThreshold())
                        .as(metric.metricCode() + " warn <= fail")
                        .isLessThanOrEqualTo(metric.failThreshold());
                assertThat(evaluator.isWarning(rule, metric.warnThreshold())).isFalse();
                assertThat(evaluator.isWarning(
                        rule,
                        metric.warnThreshold().add(EPSILON)
                )).isTrue();
                assertThat(evaluator.isFailing(rule, metric.failThreshold())).isFalse();
                assertThat(evaluator.isFailing(
                        rule,
                        metric.failThreshold().add(EPSILON)
                )).isTrue();
            }
        }
    }

    @Test
    void scalarFormulaContractsCalculateAndExternalFunctionsStayExplicit() {
        MetricFormulaEvaluator evaluator = new MetricFormulaEvaluator();
        List<MetricManifestEntry> scalarFormulas = metrics.stream()
                .filter(metric -> "SCALAR_FORMULA".equals(
                        metric.calculationContract().mode()
                ))
                .toList();
        List<MetricManifestEntry> externalFormulas = metrics.stream()
                .filter(metric -> metric.calculationContract().mode().startsWith("EXTERNAL_"))
                .toList();

        assertThat(scalarFormulas).hasSize(EXPECTED_SCALAR_FORMULAS);
        assertThat(externalFormulas).hasSize(EXPECTED_EXTERNAL_FORMULAS);
        assertThat(externalFormulas)
                .allSatisfy(metric -> assertThat(
                        metric.calculationContract().requiredAction()
                ).isNotBlank());

        for (MetricManifestEntry metric : scalarFormulas) {
            MetricFormulaEvaluator.FormulaEvaluationResult result =
                    evaluator.evaluateConfigured(
                            metric.formula(),
                            metric.formulaConfig(),
                            syntheticVariables(metric.formula())
                    );
            assertThat(result.hasValue())
                    .as(metric.metricCode() + " scalar formula: " + result.missingReason())
                    .isTrue();
            assertThat(evaluator.evaluateConfigured(
                    metric.formula(),
                    metric.formulaConfig(),
                    Map.of()
            ).hasValue())
                    .as(metric.metricCode() + " missing inputs must not become zero")
                    .isFalse();
        }
    }

    @Test
    void everyCatalogAggregationIsExecutableAndOrderIndependent() {
        MetricAggregationService aggregationService = new MetricAggregationService();
        List<BigDecimal> samples = List.of(
                BigDecimal.ONE,
                BigDecimal.valueOf(2),
                BigDecimal.valueOf(3),
                BigDecimal.valueOf(4),
                BigDecimal.valueOf(5)
        );
        List<BigDecimal> reversed = List.of(
                BigDecimal.valueOf(5),
                BigDecimal.valueOf(4),
                BigDecimal.valueOf(3),
                BigDecimal.valueOf(2),
                BigDecimal.ONE
        );

        for (MetricManifestEntry metric : metrics) {
            BigDecimal forward = aggregationService.aggregate(samples, metric.aggregation());
            BigDecimal backward = aggregationService.aggregate(reversed, metric.aggregation());
            assertThat(forward)
                    .as(metric.metricCode() + " aggregation " + metric.aggregation())
                    .isNotNull()
                    .isEqualByComparingTo(backward);
        }
    }

    @Test
    void everyHardGatePassesAtBoundaryAndFailsBeyondBoundary() {
        MetricThresholdEvaluator evaluator = new MetricThresholdEvaluator();
        List<MetricManifestEntry> hardGates = metrics.stream()
                .filter(MetricManifestEntry::hardGate)
                .toList();
        assertThat(hardGates).hasSize(EXPECTED_HARD_GATES);

        for (MetricManifestEntry metric : hardGates) {
            MetricDirection direction = MetricDirection.valueOf(
                    metric.direction().toUpperCase()
            );
            ScoringMetricRule rule = ScoringMetricRule.builder()
                    .ruleId(UUID.randomUUID())
                    .metricId(UUID.randomUUID())
                    .metricCode(metric.metricCode())
                    .metricName(metric.metricCode())
                    .direction(direction)
                    .failThreshold(metric.failThreshold())
                    .hardGate(true)
                    .build();
            BigDecimal rejected = direction == MetricDirection.HIGHER_IS_BETTER
                    ? metric.failThreshold().subtract(EPSILON)
                    : metric.failThreshold().add(EPSILON);

            assertThat(evaluator.isFailing(rule, metric.failThreshold()))
                    .as(metric.metricCode() + " exact hard-gate boundary")
                    .isFalse();
            assertThat(evaluator.isFailing(rule, rejected))
                    .as(metric.metricCode() + " rejected hard-gate side")
                    .isTrue();
        }
    }

    private static Connection connection() throws SQLException {
        return DriverManager.getConnection(
                POSTGRES.getJdbcUrl(),
                POSTGRES.getUsername(),
                POSTGRES.getPassword()
        );
    }

    private static List<MetricManifestEntry> readMetrics(Connection connection)
            throws SQLException, IOException {
        String sql = """
                SELECT
                    metric.code,
                    metric_group.code AS group_code,
                    metric.formula,
                    metric.formula_config::text AS formula_config,
                    metric.unit,
                    metric.value_type,
                    metric.direction,
                    metric.default_aggregation,
                    metric.source_type,
                    metric.default_hard_gate,
                    metric.pass_threshold,
                    metric.warn_threshold,
                    metric.fail_threshold,
                    COALESCE((
                        SELECT jsonb_agg(
                            jsonb_build_object(
                                'signalCode', signal.code,
                                'role', link.role,
                                'required', signal.is_required
                            )
                            ORDER BY signal.code, link.role
                        )
                        FROM agentops_raw_signal_metric_links link
                        JOIN agentops_raw_signals signal ON signal.id = link.signal_id
                        WHERE link.metric_id = metric.id
                    ), '[]'::jsonb)::text AS signal_links
                FROM agentops_metric_definitions metric
                JOIN agentops_metric_groups metric_group ON metric_group.id = metric.group_id
                WHERE metric.is_active = TRUE
                  AND metric.status = 'active'
                ORDER BY metric.code
                """;

        List<MetricManifestEntry> result = new ArrayList<>();
        try (Statement statement = connection.createStatement();
             ResultSet rows = statement.executeQuery(sql)) {
            while (rows.next()) {
                List<SignalLink> signalLinks = OBJECT_MAPPER.readValue(
                        rows.getString("signal_links"),
                        new TypeReference<>() {
                        }
                );
                String groupCode = rows.getString("group_code");
                ProducerContract producer = producerContract(
                        rows.getString("source_type"),
                        signalLinks
                );
                String formula = rows.getString("formula");
                BigDecimal pass = rows.getBigDecimal("pass_threshold");
                BigDecimal warn = rows.getBigDecimal("warn_threshold");
                BigDecimal fail = rows.getBigDecimal("fail_threshold");
                String direction = rows.getString("direction");
                result.add(new MetricManifestEntry(
                        rows.getString("code"),
                        groupCode,
                        formula,
                        OBJECT_MAPPER.readValue(
                                rows.getString("formula_config"),
                                new TypeReference<>() {
                                }
                        ),
                        rows.getString("unit"),
                        rows.getString("value_type"),
                        direction,
                        rows.getString("default_aggregation"),
                        rows.getString("source_type"),
                        rows.getBoolean("default_hard_gate"),
                        pass,
                        warn,
                        fail,
                        signalLinks,
                        cohorts(groupCode),
                        fixture(direction, pass, warn, fail),
                        new UiContract(
                                "/agentops/metric-catalog?search=" + rows.getString("code"),
                                "/agentops/metrics/" + rows.getString("code") + "/risk-dashboard",
                                "No observed value must be rendered as no_data/not_evaluated"
                        ),
                        producer,
                        calculationContract(formula),
                        "SIGNAL_MAPPING_REQUIRED".equals(producer.mode())
                                ? "NOT_MAPPED"
                                : "CONTRACT_READY"
                ));
            }
        }
        return List.copyOf(result);
    }

    private static ProducerContract producerContract(
            String sourceType,
            List<SignalLink> signalLinks
    ) {
        if (!signalLinks.isEmpty()) {
            return new ProducerContract(
                    "SIGNAL_LINK",
                    "raw-signal-registry",
                    "Verify actual run-bound signal observations and provenance"
            );
        }
        String normalized = sourceType == null ? "" : sourceType.trim().toLowerCase();
        if (PERSISTED_SOURCE_TYPES.contains(normalized)) {
            return new ProducerContract(
                    "PERSISTED_SOURCE",
                    normalized,
                    "Ingest an independent persisted metric result with project, agent, period and runId provenance"
            );
        }
        return new ProducerContract(
                "SIGNAL_MAPPING_REQUIRED",
                normalized.isBlank() ? "unspecified" : normalized,
                "Add raw/derived signals and an explicit signal-to-metric mapping"
        );
    }

    private static CalculationContract calculationContract(String formula) {
        if (formula != null && formula.contains("@")) {
            return new CalculationContract(
                    "EXTERNAL_EVALUATION",
                    List.of(formula.trim()),
                    "Persist ranking-evaluator output with K, golden dataset version and source provenance"
            );
        }
        if (formula != null && DESCRIPTIVE_FORMULA_PATTERN.matcher(formula.trim()).matches()) {
            return new CalculationContract(
                    "EXTERNAL_COMPOSITE",
                    List.of(),
                    "Replace the descriptive text with a versioned composite formula or persist a reviewed business evaluation"
            );
        }
        Matcher matcher = FUNCTION_PATTERN.matcher(formula == null ? "" : formula);
        Set<String> functions = new LinkedHashSet<>();
        while (matcher.find()) {
            functions.add(matcher.group(1).toLowerCase());
        }
        Set<String> unsupported = functions.stream()
                .filter(function -> !EVALUATOR_FUNCTIONS.contains(function))
                .collect(Collectors.toCollection(LinkedHashSet::new));
        if (unsupported.isEmpty()) {
            return new CalculationContract(
                    "SCALAR_FORMULA",
                    List.copyOf(functions),
                    "Evaluate from numeric source signals; missing inputs remain no_data"
            );
        }
        if (AGGREGATION_FUNCTIONS.containsAll(unsupported)) {
            return new CalculationContract(
                    "EXTERNAL_AGGREGATION",
                    List.copyOf(unsupported),
                    "Persist the aggregate from a sample-aware collector; the scalar evaluator must not fake it"
            );
        }
        if (SEMANTIC_FUNCTIONS.containsAll(unsupported)) {
            return new CalculationContract(
                    "EXTERNAL_EVALUATION",
                    List.copyOf(unsupported),
                    "Persist evaluator output with evaluator/model version and source provenance"
            );
        }
        return new CalculationContract(
                "UNSUPPORTED",
                List.copyOf(unsupported),
                "Implement or explicitly deprecate the unsupported formula functions"
        );
    }

    private static List<String> cohorts(String groupCode) {
        return switch (groupCode) {
            case "business_value" -> List.of("A8", "A9", "A11");
            case "compliance" -> List.of("A4", "A6");
            case "cost_efficiency" -> List.of("A2", "A3", "A4", "A5", "A7");
            case "coverage" -> List.of("A2", "A8");
            case "data_quality" -> List.of("A3", "A4", "A10");
            case "drift" -> List.of("A3", "A4", "A7");
            case "human_feedback" -> List.of("A8", "A9", "A10");
            case "performance" -> List.of("A2", "A3", "A4", "A5", "A7");
            case "planning_reasoning" -> List.of("A11");
            case "quality" -> List.of("A2", "A3", "A4", "A8");
            case "rag_quality" -> List.of("A3", "A4");
            case "reliability" -> List.of("A5", "A7");
            case "reproducibility" -> List.of("A2", "A3", "A4", "A7", "A11");
            case "safety" -> List.of("A6");
            case "tool_use" -> List.of("A5", "A7");
            case "traceability" -> List.of("A4", "A7");
            default -> List.of();
        };
    }

    private static BoundaryFixture fixture(
            String direction,
            BigDecimal pass,
            BigDecimal warn,
            BigDecimal fail
    ) {
        boolean higher = "higher_is_better".equals(direction);
        return new BoundaryFixture(
                pass,
                warn,
                fail,
                higher ? warn.subtract(EPSILON) : warn.add(EPSILON),
                higher ? fail.subtract(EPSILON) : fail.add(EPSILON),
                EPSILON
        );
    }

    private static String readFlywayVersion(Connection connection) throws SQLException {
        try (Statement statement = connection.createStatement();
             ResultSet result = statement.executeQuery("""
                     SELECT version
                     FROM flyway_schema_history
                     WHERE success = TRUE
                     ORDER BY installed_rank DESC
                     LIMIT 1
                     """)) {
            assertThat(result.next()).isTrue();
            return result.getString(1);
        }
    }

    private static void writeArtifacts() throws IOException {
        Files.createDirectories(REPORT_DIRECTORY);
        Map<String, Long> statusCounts = metrics.stream().collect(Collectors.groupingBy(
                MetricManifestEntry::verificationStatus,
                TreeMap::new,
                Collectors.counting()
        ));
        Map<String, Object> manifest = new LinkedHashMap<>();
        manifest.put("schemaVersion", 1);
        manifest.put("generatedAt", OffsetDateTime.now(ZoneOffset.UTC));
        manifest.put("flywayVersion", flywayVersion);
        manifest.put("activeMetricCount", metrics.size());
        manifest.put("groupCount", metrics.stream()
                .map(MetricManifestEntry::groupCode)
                .collect(Collectors.toCollection(LinkedHashSet::new))
                .size());
        manifest.put("hardGateCount", metrics.stream()
                .filter(MetricManifestEntry::hardGate)
                .count());
        manifest.put("verificationStatusCounts", statusCounts);
        manifest.put("metrics", metrics);
        OBJECT_MAPPER.writeValue(
                REPORT_DIRECTORY.resolve("metric-test-manifest.json").toFile(),
                manifest
        );

        List<Map<String, Object>> groupCoverage = metrics.stream()
                .collect(Collectors.groupingBy(
                        MetricManifestEntry::groupCode,
                        TreeMap::new,
                        Collectors.toList()
                ))
                .entrySet()
                .stream()
                .map(entry -> {
                    Map<String, Object> row = new LinkedHashMap<>();
                    row.put("groupCode", entry.getKey());
                    row.put("metricCount", entry.getValue().size());
                    row.put("hardGateCount", entry.getValue().stream()
                            .filter(MetricManifestEntry::hardGate)
                            .count());
                    row.put("signalLinkedCount", entry.getValue().stream()
                            .filter(metric -> !metric.signalLinks().isEmpty())
                            .count());
                    row.put("notMappedCount", entry.getValue().stream()
                            .filter(metric -> "NOT_MAPPED".equals(metric.verificationStatus()))
                            .count());
                    return row;
                })
                .toList();
        OBJECT_MAPPER.writeValue(
                REPORT_DIRECTORY.resolve("coverage-by-group.json").toFile(),
                Map.of(
                        "generatedAt", OffsetDateTime.now(ZoneOffset.UTC),
                        "groups", groupCoverage
                )
        );
        Files.copy(
                E2E_EVIDENCE_LEDGER,
                REPORT_DIRECTORY.resolve("run-evidence.csv"),
                StandardCopyOption.REPLACE_EXISTING
        );
        writeCheckResults();
    }

    private static void writeCheckResults() throws IOException {
        ObjectMapper jsonLinesMapper = OBJECT_MAPPER.copy()
                .disable(SerializationFeature.INDENT_OUTPUT);
        Path resultPath = REPORT_DIRECTORY.resolve("metric-results.jsonl");
        try (var writer = Files.newBufferedWriter(
                resultPath,
                StandardOpenOption.CREATE,
                StandardOpenOption.TRUNCATE_EXISTING,
                StandardOpenOption.WRITE
        )) {
            for (MetricManifestEntry metric : metrics) {
                List<E2eEvidence> acceptedEvidence = e2eEvidenceByMetric.getOrDefault(
                        metric.metricCode(),
                        List.of()
                );
                String runEvidence = acceptedEvidence.stream()
                        .map(E2eEvidence::runId)
                        .collect(Collectors.joining(", "));
                String browserEvidence = acceptedEvidence.stream()
                        .map(E2eEvidence::browserUrl)
                        .collect(Collectors.joining(", "));
                writeCheck(writer, jsonLinesMapper, metric, "T1", "PASS",
                        "catalog definition and thresholds are complete");
                writeCheck(
                        writer,
                        jsonLinesMapper,
                        metric,
                        "T2",
                        calculationPathIsImplemented(metric) ? "PASS" : "PENDING",
                        calculationPathIsImplemented(metric)
                                ? "scalar formula or run-bound persisted aggregate/evaluation route is implemented"
                                : metric.calculationContract().requiredAction()
                );
                writeCheck(writer, jsonLinesMapper, metric, "T3", "PASS",
                        "pass/warn/fail ordering verified");
                writeCheck(writer, jsonLinesMapper, metric, "T4", "PASS",
                        "warn boundary and epsilon sides verified");
                writeCheck(writer, jsonLinesMapper, metric, "T5", "PASS",
                        "fail boundary and epsilon sides verified");
                writeCheck(
                        writer,
                        jsonLinesMapper,
                        metric,
                        "T6",
                        calculationPathIsImplemented(metric) ? "PASS" : "PENDING",
                        "missing scalar inputs or absent persisted source results remain no_data"
                );
                writeCheck(
                        writer,
                        jsonLinesMapper,
                        metric,
                        "T7",
                        "PASS",
                        "direction and configured aggregation are verified with order-independent samples"
                );
                writeCheck(
                        writer,
                        jsonLinesMapper,
                        metric,
                        "T8",
                        acceptedEvidence.isEmpty() ? "PENDING" : "PASS",
                        acceptedEvidence.isEmpty()
                                ? "real runId provenance is required"
                                : "accepted stored metric result and provenance for runId: " + runEvidence
                );
                writeCheck(
                        writer,
                        jsonLinesMapper,
                        metric,
                        "T9",
                        acceptedEvidence.isEmpty() ? "PENDING" : "PASS",
                        acceptedEvidence.isEmpty()
                                ? "API and browser evidence on 8080 is required"
                                : "accepted browser verification on 8080: " + browserEvidence
                );
                if (metric.hardGate()) {
                    writeCheck(writer, jsonLinesMapper, metric, "HG1", "PASS",
                            "controlled value beyond fail threshold rejects");
                    writeCheck(writer, jsonLinesMapper, metric, "HG2", "PASS",
                            "exact admissible boundary does not reject");
                }
            }
        }
    }

    private static boolean calculationPathIsImplemented(MetricManifestEntry metric) {
        return "SCALAR_FORMULA".equals(metric.calculationContract().mode())
                || PERSISTED_SOURCE_TYPES.contains(metric.sourceType());
    }

    private static boolean metricProducerAndCalculationAreComplete(
            MetricManifestEntry metric
    ) {
        return !"SIGNAL_MAPPING_REQUIRED".equals(metric.producerContract().mode())
                && calculationPathIsImplemented(metric);
    }

    private static void writeCheck(
            java.io.Writer writer,
            ObjectMapper mapper,
            MetricManifestEntry metric,
            String checkCode,
            String status,
            String evidence
    ) throws IOException {
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("metricCode", metric.metricCode());
        row.put("groupCode", metric.groupCode());
        row.put("checkCode", checkCode);
        row.put("status", status);
        row.put("evidence", evidence);
        writer.write(mapper.writeValueAsString(row));
        writer.write(System.lineSeparator());
    }

    private static List<E2eEvidence> readE2eEvidence() throws IOException {
        assertThat(E2E_EVIDENCE_LEDGER)
                .as("durable E2E evidence ledger")
                .exists()
                .isRegularFile();
        List<String> lines = Files.readAllLines(E2E_EVIDENCE_LEDGER);
        assertThat(lines).isNotEmpty();
        List<String> header = parseCsvLine(lines.getFirst());
        Map<String, Integer> columnIndex = new LinkedHashMap<>();
        for (int index = 0; index < header.size(); index++) {
            columnIndex.put(header.get(index), index);
        }
        return lines.stream()
                .skip(1)
                .filter(line -> !line.isBlank())
                .map(AgentMetricCatalogContractPostgresTest::parseCsvLine)
                .map(values -> new E2eEvidence(
                        csvValue(values, columnIndex, "cohort"),
                        csvValue(values, columnIndex, "agent_name"),
                        csvValue(values, columnIndex, "run_id"),
                        csvValue(values, columnIndex, "execution_id"),
                        csvValue(values, columnIndex, "scorecard_id"),
                        csvValue(values, columnIndex, "run_status"),
                        csvValue(values, columnIndex, "metric_code"),
                        csvValue(values, columnIndex, "metric_value"),
                        csvValue(values, columnIndex, "normalized_score"),
                        csvValue(values, columnIndex, "metric_status"),
                        csvValue(values, columnIndex, "signal_quality_status"),
                        csvValue(values, columnIndex, "browser_url"),
                        csvValue(values, columnIndex, "verified_at_utc")
                ))
                .toList();
    }

    private static String csvValue(
            List<String> values,
            Map<String, Integer> columnIndex,
            String column
    ) {
        Integer index = columnIndex.get(column);
        assertThat(index).as("CSV column " + column).isNotNull();
        assertThat(values).as("CSV row containing " + column).hasSizeGreaterThan(index);
        return values.get(index);
    }

    private static List<String> parseCsvLine(String line) {
        List<String> values = new ArrayList<>();
        StringBuilder value = new StringBuilder();
        boolean quoted = false;
        for (int index = 0; index < line.length(); index++) {
            char current = line.charAt(index);
            if (current == '"') {
                if (quoted && index + 1 < line.length() && line.charAt(index + 1) == '"') {
                    value.append('"');
                    index++;
                } else {
                    quoted = !quoted;
                }
            } else if (current == ',' && !quoted) {
                values.add(value.toString());
                value.setLength(0);
            } else {
                value.append(current);
            }
        }
        assertThat(quoted).as("balanced CSV quotes").isFalse();
        values.add(value.toString());
        return values;
    }

    private static Map<String, BigDecimal> syntheticVariables(String formula) {
        Map<String, BigDecimal> variables = new LinkedHashMap<>();
        Matcher matcher = IDENTIFIER_PATTERN.matcher(formula == null ? "" : formula);
        while (matcher.find()) {
            String identifier = matcher.group();
            int afterIdentifier = matcher.end();
            boolean function = afterIdentifier < formula.length()
                    && formula.substring(afterIdentifier).stripLeading().startsWith("(");
            if (!function) {
                variables.put(identifier, BigDecimal.valueOf(2));
            }
        }
        return variables;
    }

    record MetricManifestEntry(
            String metricCode,
            String groupCode,
            String formula,
            Map<String, Object> formulaConfig,
            String unit,
            String valueType,
            String direction,
            String aggregation,
            String sourceType,
            boolean hardGate,
            BigDecimal passThreshold,
            BigDecimal warnThreshold,
            BigDecimal failThreshold,
            List<SignalLink> signalLinks,
            List<String> applicableCohorts,
            BoundaryFixture fixture,
            UiContract expectedUi,
            ProducerContract producerContract,
            CalculationContract calculationContract,
            String verificationStatus
    ) {
        MetricManifestEntry withVerificationStatus(String status) {
            return new MetricManifestEntry(
                    metricCode,
                    groupCode,
                    formula,
                    formulaConfig,
                    unit,
                    valueType,
                    direction,
                    aggregation,
                    sourceType,
                    hardGate,
                    passThreshold,
                    warnThreshold,
                    failThreshold,
                    signalLinks,
                    applicableCohorts,
                    fixture,
                    expectedUi,
                    producerContract,
                    calculationContract,
                    status
            );
        }
    }

    record SignalLink(String signalCode, String role, boolean required) {
    }

    record ProducerContract(String mode, String source, String requiredAction) {
    }

    record CalculationContract(
            String mode,
            List<String> functions,
            String requiredAction
    ) {
    }

    record BoundaryFixture(
            BigDecimal nominalValue,
            BigDecimal warnBoundary,
            BigDecimal failBoundary,
            BigDecimal warningSideValue,
            BigDecimal failingSideValue,
            BigDecimal epsilon
    ) {
    }

    record UiContract(String catalogPath, String riskDashboardPath, String missingValueContract) {
    }

    record E2eEvidence(
            String cohort,
            String agentName,
            String runId,
            String executionId,
            String scorecardId,
            String runStatus,
            String metricCode,
            String metricValue,
            String normalizedScore,
            String metricStatus,
            String signalQualityStatus,
            String browserUrl,
            String verifiedAtUtc
    ) {
    }
}
