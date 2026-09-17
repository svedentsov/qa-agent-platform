package com.svedentsov.qa.pushquality.infrastructure;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.pushquality.application.PushEvaluationAggregator;
import com.svedentsov.qa.pushquality.application.port.scoring.PushSoftScoringPort;
import com.svedentsov.qa.pushquality.application.PushEvaluationBatchPorts.EvaluationBatchStagingStore;
import com.svedentsov.qa.pushquality.application.PushEvaluationBatchPorts.FencedBatchCommitter;
import com.svedentsov.qa.pushquality.domain.PushEvaluationAggregationContracts.BatchInput;
import com.svedentsov.qa.pushquality.domain.numeric.PushScoreFormulaContracts.*;
import com.svedentsov.qa.pushquality.domain.numeric.PushScoreDecisionPolicyContracts.*;
import com.svedentsov.qa.pushquality.domain.numeric.PushScoreSnapshotContracts.*;

import io.r2dbc.spi.ConnectionFactories;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.r2dbc.core.DatabaseClient;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.math.BigDecimal;
import java.sql.DriverManager;
import java.time.Duration;
import java.util.List;
import java.util.UUID;

import static com.svedentsov.qa.pushquality.domain.numeric.PushScoreFormulaContracts.*;
import static com.svedentsov.qa.pushquality.domain.numeric.PushScoreDecisionPolicyContracts.*;
import static com.svedentsov.qa.pushquality.domain.numeric.PushScoreSnapshotContracts.*;
import static com.svedentsov.qa.pushquality.domain.numeric.PushScoreFormulaDefinitionFactory.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;

/** Real SQL projection; synthetic scoring facts exist only in memory and isolated PostgreSQL. */
@Tag("push-quality-postgres")
@Testcontainers(disabledWithoutDocker = true)
class PostgresPushFrozenBatchPolicyPostgresTest {
    @Container
    static final PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine")
        .withCommand("postgres", "-c", "log_error_verbosity=terse", "-c", "log_min_error_statement=panic");
    static final ObjectMapper mapper = new ObjectMapper().findAndRegisterModules();
    static final Duration WAIT = Duration.ofSeconds(20);
    static DatabaseClient database;
    static final UUID EVALUATOR = UUID.randomUUID();

    @BeforeAll
    static void setup() throws Exception {
        try (var connection = DriverManager.getConnection(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword());
             var statement = connection.createStatement()) {
            statement.execute("""
                CREATE TABLE push_evaluation_runs(id UUID PRIMARY KEY, project_id UUID,
                    profile_id UUID, profile_version INTEGER, status TEXT, partial_failure_count INTEGER);
                CREATE TABLE push_evaluation_profiles(id UUID PRIMARY KEY, project_id UUID,
                    version INTEGER, thresholds_json JSONB);
                CREATE TABLE push_evaluator_profile_publications(id UUID PRIMARY KEY, project_id UUID,
                    profile_id UUID, profile_version INTEGER, runtime_configuration_json JSONB,
                    UNIQUE(project_id, profile_id, profile_version));
                CREATE TABLE push_evaluation_rows(id UUID PRIMARY KEY, project_id UUID, run_id UUID,
                    row_number INTEGER, quality_score NUMERIC, effective_verdict TEXT,
                    initial_row_evaluation_id UUID, latest_row_evaluation_id UUID);
                CREATE TABLE push_row_evaluations(id UUID PRIMARY KEY, project_id UUID,
                    score_formula_result_json JSONB);
                """);
        }
        database = DatabaseClient.create(ConnectionFactories.get("r2dbc:postgresql://" + postgres.getUsername()
            + ":" + postgres.getPassword() + "@" + postgres.getHost() + ":" + postgres.getMappedPort(5432)
            + "/" + postgres.getDatabaseName()));
    }

    @Test
    void aggregationUsesExactPublicationAfterMutableProfileChanges() throws Exception {
        var ids = seed();
        var facts = repository().loadBatchFacts(ids.project(), ids.run()).block(WAIT);
        assertThat(facts.batchThreshold()).isEqualTo(13);
        assertThat(facts.scoreFormula().formulaDigest()).isEqualTo("f".repeat(64));
        assertThat(facts.decisionPolicy().policyDigest()).isEqualTo("d".repeat(64));
        var result = new PushEvaluationAggregator(mock(PushSoftScoringPort.class))
            .aggregateBatch(new BatchInput(facts.rows(), facts.partialFailureCount(), facts.scoreFormula()));
        assertThat(result.scoreSnapshot().formulaDigest()).isEqualTo("f".repeat(64));
        assertThat(result.totalScore()).isEqualByComparingTo("70");
        database.sql("UPDATE push_evaluation_profiles SET version=99, thresholds_json='{}' WHERE id=:id")
            .bind("id", ids.profile()).fetch().rowsUpdated().block(WAIT);
        var replay = repository().loadBatchFacts(ids.project(), ids.run()).block(WAIT);
        assertThat(replay).isEqualTo(facts);
        assertThat(repository().loadBatchFacts(UUID.randomUUID(), ids.run()).block(WAIT)).isNull();
    }

    @Test
    void missingFrozenPolicyNeverFallsBackToCurrentMutableProfile() throws Exception {
        var ids = seed();
        database.sql("UPDATE push_evaluator_profile_publications SET runtime_configuration_json='{}' WHERE id=:id")
            .bind("id", ids.publication()).fetch().rowsUpdated().block(WAIT);
        assertThatThrownBy(() -> repository().loadBatchFacts(ids.project(), ids.run()).block(WAIT))
            .isInstanceOf(IllegalStateException.class);
        database.sql("DELETE FROM push_evaluator_profile_publications WHERE id=:id")
            .bind("id", ids.publication()).fetch().rowsUpdated().block(WAIT);
        assertThat(repository().loadBatchFacts(ids.project(), ids.run()).block(WAIT)).isNull();
    }

    private Ids seed() throws Exception {
        var ids = new Ids(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID());
        var selected = formula("f".repeat(64), false);
        var current = formula("b".repeat(64), true);
        var policy = new ScoreDecisionPolicySnapshot(DECISION_POLICY_SNAPSHOT_VERSION,
            migratedCurrentBehaviorDecisionPolicy(), "d".repeat(64));
        var captured = mapper.createObjectNode().put("batchThreshold", 13);
        captured.set("scoreFormula", mapper.valueToTree(selected));
        captured.set("decisionPolicy", mapper.valueToTree(policy));
        var mutable = mapper.createObjectNode().put("batchThreshold", 91);
        mutable.set("scoreFormula", mapper.valueToTree(current));
        var runtime = mapper.createObjectNode().set("scorePolicy", captured);
        database.sql("INSERT INTO push_evaluation_profiles VALUES (:id,:project,83,CAST(:policy AS jsonb))")
            .bind("id", ids.profile()).bind("project", ids.project()).bind("policy", mutable.toString())
            .fetch().rowsUpdated().block(WAIT);
        database.sql("INSERT INTO push_evaluator_profile_publications VALUES (:id,:project,:profile,1569393389,CAST(:runtime AS jsonb))")
            .bind("id", ids.publication()).bind("project", ids.project()).bind("profile", ids.profile())
            .bind("runtime", runtime.toString()).fetch().rowsUpdated().block(WAIT);
        database.sql("INSERT INTO push_evaluation_runs VALUES (:id,:project,:profile,1569393389,'AGGREGATING',0)")
            .bind("id", ids.run()).bind("project", ids.project()).bind("profile", ids.profile())
            .fetch().rowsUpdated().block(WAIT);
        UUID evaluation = UUID.randomUUID();
        BigDecimal score = new BigDecimal("0.7");
        var rowScore = new RowScoreSnapshot(ROW_SCORE_SNAPSHOT_VERSION, FORMULA_ENGINE_VERSION,
            selected.formulaDigest(), ScoreState.COMPLETE, score, BigDecimal.ONE, BigDecimal.ONE,
            BigDecimal.ONE, BigDecimal.ONE, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ONE,
            new BigDecimal("70"), "GOOD", List.of(new GroupScore("QUALITY", 100, score,
                BigDecimal.ONE, BigDecimal.ONE, BigDecimal.ONE, BigDecimal.ZERO, BigDecimal.ZERO)),
            List.of(), java.util.Map.of());
        database.sql("INSERT INTO push_row_evaluations VALUES (:id,:project,CAST(:score AS jsonb))")
            .bind("id", evaluation).bind("project", ids.project()).bind("score", mapper.writeValueAsString(rowScore))
            .fetch().rowsUpdated().block(WAIT);
        database.sql("INSERT INTO push_evaluation_rows VALUES (:id,:project,:run,1,70,'PASS',:evaluation,:evaluation)")
            .bind("id", UUID.randomUUID()).bind("project", ids.project()).bind("run", ids.run())
            .bind("evaluation", evaluation).fetch().rowsUpdated().block(WAIT);
        return ids;
    }

    private ScoreFormulaSnapshot formula(String digest, boolean entireProfile) {
        var weights = entireProfile
            ? List.of(new EvaluatorWeight("CHECK_A", EVALUATOR, "QUALITY", 50, EvaluatorAggregation.AVERAGE, true, true),
                new EvaluatorWeight("CHECK_B", UUID.randomUUID(), "QUALITY", 50, EvaluatorAggregation.AVERAGE, true, true))
            : List.of(new EvaluatorWeight("CHECK_A", EVALUATOR, "QUALITY", 100, EvaluatorAggregation.AVERAGE, true, true));
        return new ScoreFormulaSnapshot(FORMULA_SNAPSHOT_VERSION, FORMULA_ENGINE_VERSION,
            new ScoreFormulaDefinition(FORMULA_SCHEMA_VERSION, Reducer.WEIGHTED_MEAN,
                List.of(new ScoreGroup("QUALITY", "Качество", 100, 0, GroupAggregation.AVERAGE, true, true)), weights,
                MissingResultPolicy.EXCLUDE_WITH_COVERAGE, new BigDecimal("0.5"),
                List.of(new DisplayBand("GOOD", "Результат", BigDecimal.ZERO, BigDecimal.ONE, "quality-good")),
                new RoundingPolicy(DisplayRoundingMode.HALF_UP, 1), List.of()), digest);
    }

    private PostgresPushEvaluationPersistence repository() {
        return new PostgresPushEvaluationPersistence(database, mapper,
            mock(EvaluationBatchStagingStore.class), mock(FencedBatchCommitter.class));
    }

    private record Ids(UUID project, UUID profile, UUID run, UUID publication) {}
}
