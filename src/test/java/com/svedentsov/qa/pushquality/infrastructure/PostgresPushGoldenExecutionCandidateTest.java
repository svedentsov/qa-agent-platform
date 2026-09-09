package com.svedentsov.qa.pushquality.infrastructure;

import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.Objects;
import java.util.UUID;
import org.junit.jupiter.api.*;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;
import static org.assertj.core.api.Assertions.*;

@Tag("push-quality-postgres")
class PostgresPushGoldenExecutionCandidateTest {
    private static final PostgreSQLContainer<?> POSTGRES=new PostgreSQLContainer<>(
        DockerImageName.parse("pgvector/pgvector:pg16").asCompatibleSubstituteFor("postgres"));
    private Connection connection;
    private UUID project,dataset;
    private com.svedentsov.qa.pushquality.evaluatorquality.infrastructure.PostgresPushGoldenExecutionCandidateRepository repository;
    @BeforeAll static void start() { POSTGRES.start(); }
    @AfterAll static void stop() { POSTGRES.stop(); }
    @BeforeEach void setup() throws Exception {
        connection=DriverManager.getConnection(POSTGRES.getJdbcUrl(),POSTGRES.getUsername(),POSTGRES.getPassword());
        try(var statement=connection.createStatement()) {
            statement.execute("DROP SCHEMA public CASCADE; CREATE SCHEMA public");
            statement.execute("CREATE TABLE push_quality_golden_datasets(id UUID,project_id UUID,evaluator_code VARCHAR(120),aggregate_revision BIGINT NOT NULL DEFAULT 1,UNIQUE(id,project_id,evaluator_code))");
            statement.execute("CREATE TABLE push_quality_golden_dataset_annotation_units(execution_candidate_id UUID,golden_dataset_id UUID,project_id UUID)");
            try(var migration=Objects.requireNonNull(getClass().getResourceAsStream("/db/migration/V793__Create_golden_execution_candidates.sql"))) {
                statement.execute(new String(migration.readAllBytes(),StandardCharsets.UTF_8));
            }
            try(var migration=Objects.requireNonNull(getClass().getResourceAsStream("/db/migration/V794__Record_golden_execution_candidate_intake_provenance.sql"))) {
                statement.execute(new String(migration.readAllBytes(),StandardCharsets.UTF_8));
            }
            try(var migration=Objects.requireNonNull(getClass().getResourceAsStream("/db/migration/V800__Distinguish_original_golden_execution_content.sql"))) {
                statement.execute(new String(migration.readAllBytes(),StandardCharsets.UTF_8));
            }
            statement.execute("ALTER TABLE push_quality_golden_execution_candidates "
                + "RENAME COLUMN encrypted_artifact_locator TO artifact_locator");
        }
        project=UUID.randomUUID(); dataset=UUID.randomUUID();
        try(var statement=connection.prepareStatement("INSERT INTO push_quality_golden_datasets(id,project_id,evaluator_code) VALUES (?,?,'TEST_RULE')")) {
            statement.setObject(1,dataset); statement.setObject(2,project); statement.executeUpdate();
        }
        var factory=io.r2dbc.spi.ConnectionFactories.get(io.r2dbc.spi.ConnectionFactoryOptions.builder()
            .option(io.r2dbc.spi.ConnectionFactoryOptions.DRIVER,"postgresql")
            .option(io.r2dbc.spi.ConnectionFactoryOptions.HOST,POSTGRES.getHost())
            .option(io.r2dbc.spi.ConnectionFactoryOptions.PORT,POSTGRES.getMappedPort(5432))
            .option(io.r2dbc.spi.ConnectionFactoryOptions.DATABASE,POSTGRES.getDatabaseName())
            .option(io.r2dbc.spi.ConnectionFactoryOptions.USER,POSTGRES.getUsername())
            .option(io.r2dbc.spi.ConnectionFactoryOptions.PASSWORD,POSTGRES.getPassword()).build());
        repository=new com.svedentsov.qa.pushquality.evaluatorquality.infrastructure.PostgresPushGoldenExecutionCandidateRepository(
            org.springframework.r2dbc.core.DatabaseClient.create(factory),new org.springframework.r2dbc.connection.R2dbcTransactionManager(factory));
    }
    @AfterEach void close() throws Exception { connection.close(); }
    private com.svedentsov.qa.pushquality.evaluatorquality.application.PushGoldenExecutionCandidatePort.Command command(UUID attempt,String hash) {
        var id=UUID.randomUUID(); var stable=UUID.fromString("71000000-0000-4000-8000-000000000001");
        var source=new com.svedentsov.qa.pushquality.application.PushEvaluatorAttemptExchangeBindingPort.Selection(
            project,"TEST_RULE",stable,stable,attempt,"member",stable,stable,1);
        return new com.svedentsov.qa.pushquality.evaluatorquality.application.PushGoldenExecutionCandidatePort.Command(
            id,dataset,source,"a".repeat(64),hash,"b".repeat(64),"c".repeat(64),
            "pushquality://projects/"+project+"/golden-datasets/"+dataset+"/execution-candidates/"+id,
            "curator",java.time.Instant.now(),java.time.Instant.now().plusSeconds(60));
    }
    @Test void reviewSelectionIsScopedOrderedAndExcludesAlreadyAssignedCandidates() throws Exception {
        var first=repository.createOrFind(command(UUID.randomUUID(),"d".repeat(64))).block();
        var second=repository.createOrFind(command(UUID.randomUUID(),"e".repeat(64))).block();
        var ids=java.util.List.of(second.id(),first.id());
        assertThat(repository.reviewSources(project,dataset,"TEST_RULE",ids).collectList().block())
            .extracting(value->value.id()).containsExactly(second.id(),first.id());
        assertThat(repository.reviewSources(UUID.randomUUID(),dataset,"TEST_RULE",ids).collectList().block()).isEmpty();
        assertThat(repository.reviewSources(project,UUID.randomUUID(),"TEST_RULE",ids).collectList().block()).isEmpty();
        assertThat(repository.reviewSources(project,dataset,"OTHER_RULE",ids).collectList().block()).isEmpty();
        try(var statement=connection.prepareStatement("INSERT INTO push_quality_golden_dataset_annotation_units VALUES(?,?,?)")) {
            statement.setObject(1,first.id()); statement.setObject(2,dataset); statement.setObject(3,project);
            statement.executeUpdate();
        }
        try(var statement=connection.prepareStatement("UPDATE push_quality_golden_execution_candidates SET status='EXPIRED',revision=revision+1 WHERE id=?")) {
            statement.setObject(1,second.id()); statement.executeUpdate();
        }
        assertThat(repository.reviewSources(project,dataset,"TEST_RULE",ids).collectList().block()).isEmpty();
        assertThatThrownBy(()->repository.reviewSources(project,dataset,"TEST_RULE",java.util.List.of(first.id(),first.id())).blockLast())
            .isInstanceOf(IllegalArgumentException.class);
    }

    @Test void repositoryReturnsExistingCandidateWithoutRewritingItsRevision() throws Exception {
        var attempt=UUID.randomUUID();
        var first=repository.createOrFind(command(attempt,"d".repeat(64))).block();
        assertThat(first.existing()).isFalse();
        var bySource=repository.createOrFind(command(attempt,"e".repeat(64))).block();
        var byContent=repository.createOrFind(command(UUID.randomUUID(),"d".repeat(64))).block();
        assertThat(bySource.id()).isEqualTo(first.id()); assertThat(byContent.id()).isEqualTo(first.id());
        assertThat(bySource.existing()).isTrue(); assertThat(byContent.revision()).isEqualTo(1);
        var audit=repository.intakes(project,dataset,first.id(),null,10).collectList().block();
        assertThat(audit).hasSize(3);
        assertThat(audit).allMatch(value -> value.contentRepresentation() ==
            com.svedentsov.qa.pushquality.evaluatorquality.application.PushGoldenExecutionCandidatePort.ContentRepresentation.ORIGINAL_V2);
        assertThat(repository.intakes(UUID.randomUUID(),dataset,first.id(),null,10).collectList().block()).isEmpty();
        var next=repository.intakes(project,dataset,first.id(),audit.getFirst().id(),10).collectList().block();
        assertThat(next).containsExactlyElementsOf(audit.subList(1,3));
        try(var statement=connection.createStatement()) {
            try(var rows=statement.executeQuery("SELECT count(*),count(DISTINCT candidate_id) FROM push_quality_golden_execution_candidate_intakes")) {
                assertThat(rows.next()).isTrue(); assertThat(rows.getInt(1)).isEqualTo(3); assertThat(rows.getInt(2)).isEqualTo(1);
            }
            assertThatThrownBy(()->statement.executeUpdate("UPDATE push_quality_golden_execution_candidate_intakes SET created_by='other'"))
                .satisfies(error->assertThat(((SQLException)error).getSQLState()).isEqualTo("23514"));
        }
    }
    @Test void competingRequestsCreateOneCandidateAndAmbiguousMatchesAreRejected() {
        var attempt=UUID.randomUUID();
        var results=reactor.core.publisher.Flux.merge(
            repository.createOrFind(command(attempt,"d".repeat(64))),
            repository.createOrFind(command(attempt,"d".repeat(64)))).collectList().block();
        assertThat(results).hasSize(2);
        assertThat(results.stream().map(value->value.id()).distinct()).hasSize(1);
        assertThat(results.stream().filter(value->!value.existing())).hasSize(1);
        repository.createOrFind(command(UUID.randomUUID(),"e".repeat(64))).block();
        assertThatThrownBy(()->repository.createOrFind(command(attempt,"e".repeat(64))).block())
            .hasMessage("GOLDEN_CANDIDATE_DEDUP_AMBIGUOUS");
    }
    @Test void confirmationRevisionIsRequiredEvenForDeduplicatedCandidate() throws Exception {
        var command=command(UUID.randomUUID(),"d".repeat(64));
        assertThatThrownBy(()->repository.createOrFindAtRevision(command,2).block())
            .hasMessage("GOLDEN_CANDIDATE_TARGET_NOT_FOUND");
        var first=repository.createOrFindAtRevision(command,1).block();
        assertThat(first.existing()).isFalse();
        try(var statement=connection.createStatement()) {
            statement.executeUpdate("UPDATE push_quality_golden_datasets SET aggregate_revision=2");
        }
        assertThatThrownBy(()->repository.createOrFindAtRevision(command,1).block())
            .hasMessage("GOLDEN_CANDIDATE_TARGET_NOT_FOUND");
        assertThat(repository.createOrFindAtRevision(command,2).block().id()).isEqualTo(first.id());
    }
    @Test void concurrentIntakeBurstAndReplayPreserveEveryProvenanceWithoutDuplicateCandidates() throws Exception {
        var commands=java.util.stream.IntStream.range(0,32)
            .mapToObj(index->command(UUID.randomUUID(),"d".repeat(64))).toList();
        var results=reactor.core.publisher.Flux.fromIterable(commands)
            .flatMap(value->repository.createOrFindAtRevision(value,1),16)
            .collectList().block(java.time.Duration.ofSeconds(30));
        assertThat(results).hasSize(32);
        assertThat(results.stream().filter(value->!value.existing())).hasSize(1);
        assertThat(results.stream().map(value->value.id()).distinct()).hasSize(1);
        var candidate=results.getFirst().id();
        var replay=reactor.core.publisher.Flux.fromIterable(commands)
            .flatMap(value->repository.createOrFindAtRevision(value,1),16)
            .collectList().block(java.time.Duration.ofSeconds(30));
        assertThat(replay).hasSize(32).allMatch(value->value.existing() && candidate.equals(value.id()));
        var audit=repository.intakes(project,dataset,candidate,null,100).collectList().block();
        assertThat(audit).hasSize(32);
        assertThat(audit.stream().map(value->value.id())).containsExactlyInAnyOrderElementsOf(commands.stream().map(value->value.id()).toList());
        try(var statement=connection.createStatement();var rows=statement.executeQuery(
            "SELECT count(*),min(revision),bool_or(control_eligible) FROM push_quality_golden_execution_candidates")) {
            assertThat(rows.next()).isTrue(); assertThat(rows.getInt(1)).isEqualTo(1);
            assertThat(rows.getLong(2)).isEqualTo(1); assertThat(rows.getBoolean(3)).isFalse();
        }
    }
    @Test void replayCommandIdMustHaveExactlyTheSamePayload() throws Exception {
        var original=command(UUID.randomUUID(),"d".repeat(64));
        var first=repository.createOrFind(original).block();
        assertThat(repository.createOrFind(original).block().id()).isEqualTo(first.id());
        var changed=new com.svedentsov.qa.pushquality.evaluatorquality.application.PushGoldenExecutionCandidatePort.Command(
            original.id(),original.datasetId(),original.source(),original.sourceHash(),original.contentHash(),
            original.preparationFingerprint(),original.artifactHash(),original.artifactLocator(),"another-actor",original.createdAt(),original.expiresAt());
        assertThatThrownBy(()->repository.createOrFind(changed).block()).hasMessage("GOLDEN_INTAKE_COMMAND_CONFLICT");
        try(var statement=connection.createStatement();var rows=statement.executeQuery("SELECT count(*) FROM push_quality_golden_execution_candidate_intakes")) {
            assertThat(rows.next()).isTrue(); assertThat(rows.getInt(1)).isEqualTo(1);
        }
    }
    private void insert(UUID id,UUID target,UUID scope,UUID attempt,String hash) throws SQLException {
        try(var statement=connection.prepareStatement("""
            INSERT INTO push_quality_golden_execution_candidates (
                id,project_id,golden_dataset_id,evaluator_code,evaluator_version_id,source_run_id,source_attempt_id,
                source_row_evaluation_id,source_row_id,source_row_number,source_member_id,source_content_hash,
                prepared_content_hash,preparation_fingerprint,artifact_hash,artifact_locator,created_by,created_at,expires_at)
            VALUES (?,?,?,'TEST_RULE',?,?,?,?,?,1,'member',?,?,?,?,?,'curator',now(),now()+interval '1 day')
            """)) {
            statement.setObject(1,id); statement.setObject(2,scope); statement.setObject(3,target);
            var stable=UUID.fromString("71000000-0000-4000-8000-000000000001");
            statement.setObject(4,stable); statement.setObject(5,stable); statement.setObject(6,attempt);
            statement.setObject(7,stable); statement.setObject(8,stable);
            statement.setString(9,"a".repeat(64)); statement.setString(10,hash);
            statement.setString(11,"b".repeat(64)); statement.setString(12,"c".repeat(64));
            statement.setString(13,"pushquality://projects/"+scope+"/golden-datasets/"+target+"/execution-candidates/"+id);
            statement.executeUpdate();
        }
    }

    private void insertLegacyIntake(UUID candidateId, UUID attempt) throws SQLException {
        try(var statement=connection.prepareStatement("""
            INSERT INTO push_quality_golden_execution_candidate_intakes (
                id,command_fingerprint,candidate_id,project_id,golden_dataset_id,
                evaluator_code,evaluator_version_id,source_run_id,source_attempt_id,
                source_row_evaluation_id,source_row_id,source_row_number,source_member_id,
                source_content_hash,prepared_content_hash,preparation_fingerprint,created_by,
                created_at,content_representation)
            VALUES (?,?,?,?,?,'TEST_RULE',?,?,?,?,?,1,'member',?,?,?,'curator',now(),
                'LEGACY_TRANSFORMED_V1')
            """)) {
            var stable=UUID.fromString("71000000-0000-4000-8000-000000000001");
            statement.setObject(1,UUID.randomUUID()); statement.setString(2,"f".repeat(64));
            statement.setObject(3,candidateId); statement.setObject(4,project);
            statement.setObject(5,dataset); statement.setObject(6,stable);
            statement.setObject(7,stable); statement.setObject(8,attempt);
            statement.setObject(9,stable); statement.setObject(10,stable);
            statement.setString(11,"a".repeat(64)); statement.setString(12,"b".repeat(64));
            statement.setString(13,"c".repeat(64)); statement.executeUpdate();
        }
    }
    @Test void originalIntakeDoesNotReuseOrRewriteHistoricalTransformedCandidate() throws Exception {
        var attempt=UUID.randomUUID();
        var legacyId=UUID.randomUUID();
        insert(legacyId,dataset,project,attempt,"d".repeat(64));
        insertLegacyIntake(legacyId,attempt);
        var original=repository.createOrFind(command(attempt,"d".repeat(64))).block();
        assertThat(original.existing()).isFalse();
        assertThat(original.id()).isNotEqualTo(legacyId);
        assertThat(repository.createOrFind(command(attempt,"d".repeat(64))).block().id()).isEqualTo(original.id());
        assertThat(repository.intakes(project,dataset,legacyId,null,10).collectList().block()).isEmpty();
        try(var statement=connection.createStatement(); var rows=statement.executeQuery(
            "SELECT content_representation,count(*) FROM push_quality_golden_execution_candidates GROUP BY content_representation ORDER BY content_representation")) {
            assertThat(rows.next()).isTrue(); assertThat(rows.getString(1)).isEqualTo("LEGACY_TRANSFORMED_V1"); assertThat(rows.getInt(2)).isEqualTo(1);
            assertThat(rows.next()).isTrue(); assertThat(rows.getString(1)).isEqualTo("ORIGINAL_V2"); assertThat(rows.getInt(2)).isEqualTo(1);
            assertThat(rows.next()).isFalse();
        }
    }
    @Test void targetScopeAndBothDedupKeysAreEnforced() throws Exception {
        var attempt=UUID.randomUUID();
        insert(UUID.randomUUID(),dataset,project,attempt,"d".repeat(64));
        assertThatThrownBy(()->insert(UUID.randomUUID(),dataset,UUID.randomUUID(),UUID.randomUUID(),"e".repeat(64)))
            .isInstanceOf(SQLException.class).satisfies(error->assertThat(((SQLException)error).getSQLState()).isEqualTo("23503"));
        assertThatThrownBy(()->insert(UUID.randomUUID(),dataset,project,attempt,"e".repeat(64)))
            .satisfies(error->assertThat(((SQLException)error).getSQLState()).isEqualTo("23505"));
        assertThatThrownBy(()->insert(UUID.randomUUID(),dataset,project,UUID.randomUUID(),"d".repeat(64)))
            .satisfies(error->assertThat(((SQLException)error).getSQLState()).isEqualTo("23505"));
    }
    @Test void reviewCannotPromoteCandidateToIndependentControlOrRewriteProvenance() throws Exception {
        insert(UUID.randomUUID(),dataset,project,UUID.randomUUID(),"d".repeat(64));
        try(var statement=connection.createStatement()) {
            assertThat(statement.executeUpdate("UPDATE push_quality_golden_execution_candidates SET status='APPROVED',revision=revision+1")).isEqualTo(1);
            for(var mutation:new String[]{"control_eligible=true","source_content_hash='"+"e".repeat(64)+"'","revision=revision+2"}) {
                assertThatThrownBy(()->statement.executeUpdate("UPDATE push_quality_golden_execution_candidates SET "+mutation))
                    .satisfies(error->assertThat(((SQLException)error).getSQLState()).isEqualTo("23514"));
            }
            try(var rows=statement.executeQuery("SELECT status,control_eligible,revision FROM push_quality_golden_execution_candidates")) {
                assertThat(rows.next()).isTrue(); assertThat(rows.getString(1)).isEqualTo("APPROVED");
                assertThat(rows.getBoolean(2)).isFalse(); assertThat(rows.getLong(3)).isEqualTo(2);
            }
        }
    }
}
