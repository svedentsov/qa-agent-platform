package com.svedentsov.qa.pushquality.infrastructure;

import com.svedentsov.qa.pushquality.application.PushEvaluationPorts.*;
import com.svedentsov.qa.pushquality.application.PushSemanticPrivateArtifactPort.*;
import com.svedentsov.qa.pushquality.domain.PushIngestionContracts.NormalizedContent;
import com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts.SemanticTaskType;
import io.r2dbc.spi.ConnectionFactories;
import org.junit.jupiter.api.*;
import org.springframework.core.io.buffer.*;
import org.springframework.r2dbc.connection.R2dbcTransactionManager;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.transaction.reactive.TransactionalOperator;
import org.testcontainers.containers.PostgreSQLContainer;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.*;

import static org.assertj.core.api.Assertions.*;

/** Only generated RAM values and real PostgreSQL; reports contain metadata only. */
@Tag("push-quality-postgres")
class PostgresPushDatasetRunArtifactStorePostgresTest {
    private static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine");
    private static DatabaseClient owner;
    private static DatabaseClient runtime;
    private UUID project;
    private UUID run;
    private Path forbiddenRoot;
    private PostgresPushQualityDatasetArtifactStore store;

    @BeforeAll static void database() throws Exception {
        POSTGRES.start();
        String password = UUID.randomUUID().toString();
        try (var connection = POSTGRES.createConnection(""); var sql = connection.createStatement()) {
            sql.execute("CREATE EXTENSION pgcrypto");
            sql.execute("CREATE ROLE qa_runtime LOGIN PASSWORD '"+password+"'");
            sql.execute("CREATE ROLE qa_audit_query NOLOGIN");
            sql.execute("ALTER DEFAULT PRIVILEGES IN SCHEMA public GRANT ALL ON TABLES TO qa_runtime,qa_audit_query");
            sql.execute("CREATE TABLE test_case_projects(id UUID PRIMARY KEY)");
            sql.execute("CREATE TABLE push_evaluation_runs(id UUID PRIMARY KEY,project_id UUID,status TEXT,source_state TEXT,source_sha256 TEXT)");
            sql.execute("CREATE TABLE push_evaluator_test_runs(id UUID PRIMARY KEY,project_id UUID)");
            sql.execute("CREATE TABLE push_quality_dataset_test_runs(id UUID PRIMARY KEY,project_id UUID,operational_run_id UUID)");
            sql.execute("CREATE TABLE push_quality_dataset_run_provisioning(project_id UUID,run_id UUID,operational_run_id UUID)");
            sql.execute("CREATE TABLE push_content_revisions(id UUID PRIMARY KEY,project_id UUID,artifact_locator TEXT,content_hash TEXT,content_visibility TEXT)");
            sql.execute(Files.readString(Path.of("src/main/resources/db/migration/V823__Store_dataset_run_payloads_in_postgresql.sql")));
            sql.execute(Files.readString(Path.of("src/main/resources/db/migration/V831__Bind_all_audit_runs_to_postgresql_storage.sql")));
        }
        owner = database(POSTGRES.getUsername(),POSTGRES.getPassword());
        runtime = database("qa_runtime",password);
    }
    private static DatabaseClient database(String user, String password) {
        return DatabaseClient.create(ConnectionFactories.get("r2dbc:postgresql://"+user+":"+password+"@"
            +POSTGRES.getHost()+":"+POSTGRES.getMappedPort(5432)+"/"+POSTGRES.getDatabaseName()));
    }
    @AfterAll static void closeDatabase() { POSTGRES.stop(); }
    @BeforeEach void scope() {
        project = UUID.randomUUID(); run = UUID.randomUUID();
        forbiddenRoot = Path.of(System.getProperty("java.io.tmpdir"),"database-run-no-files-"+UUID.randomUUID());
        store = new PostgresPushQualityDatasetArtifactStore(runtime);
        owner.sql("INSERT INTO test_case_projects(id) VALUES(:id)").bind("id",project).fetch().rowsUpdated().block();
    }
    @AfterEach void noFiles() { assertThat(Files.exists(forbiddenRoot)).isFalse(); }
    private static byte[] generated() { return UUID.randomUUID().toString().getBytes(StandardCharsets.UTF_8); }
    private static void same(byte[] actual, byte[] expected) {
        assertThat(PushDatasetRunDatabaseArtifacts.hash(actual)).isEqualTo(PushDatasetRunDatabaseArtifacts.hash(expected));
    }
    private NormalizedContent content() { return new NormalizedContent(UUID.randomUUID().toString(),UUID.randomUUID().toString()); }
    private long count(String key) {
        return runtime.sql("SELECT count(*) AS n FROM push_quality_dataset_run_artifacts WHERE project_id=:project AND run_id=:run AND starts_with(artifact_key,:key)")
            .bind("project",project).bind("run",run).bind("key",key).map((row,ignored)->row.get("n",Long.class)).one().block();
    }
    private byte[] bytes(Flux<DataBuffer> stream) {
        return DataBufferUtils.join(stream).map(buffer -> {
            byte[] bytes = new byte[buffer.readableByteCount()];
            try { buffer.read(bytes); return bytes; } finally { DataBufferUtils.release(buffer); }
        }).block();
    }
    private PostgresPushDatasetSemanticArtifactStore semantic() {
        return new PostgresPushDatasetSemanticArtifactStore(runtime);
    }
    private SemanticArtifactCoordinate coordinate(SemanticArtifactKind kind) {
        return new SemanticArtifactCoordinate(project,run,UUID.randomUUID(),SemanticTaskType.CONFIGURABLE_EVALUATOR_EXECUTE,
            kind,UUID.randomUUID(),kind==SemanticArtifactKind.STAGE_RESULT ? UUID.randomUUID() : null,Instant.now().plusSeconds(3600));
    }

    @Test void aNewManualUploadEstablishesDatabaseScopeWithoutCreatingFiles() {
        var payloads = new PushDatasetRunDatabaseArtifacts(runtime);
        assertThat(payloads.owns(project,run).block()).isFalse();
        byte[] source = generated();
        store.storeSource(project,run,Mono.just(new DefaultDataBufferFactory().wrap(source))).block();
        assertThat(payloads.owns(project,run).block()).isTrue();
        same(store.readSource(project,run,InputStream::readAllBytes).block(),source);
        var coordinate = coordinate(SemanticArtifactKind.STAGE_RESULT);
        byte[] result = generated();
        var saved = semantic().store(coordinate,result).block();
        same(semantic().read(coordinate,saved).block(),result);
    }

    @Test void bothAuditKindsEstablishDatabaseOwnershipInTheirCreationTransaction() {
        for (String table : List.of("push_evaluation_runs", "push_evaluator_test_runs")) {
            UUID id = UUID.randomUUID(), row = UUID.randomUUID();
            runtime.sql("INSERT INTO "+table+"(id,project_id) VALUES(:id,:project)")
                .bind("id",id).bind("project",project).fetch().rowsUpdated().block();
            assertThat(new PushDatasetRunDatabaseArtifacts(runtime).owns(project,id).block()).isTrue();
            var value = content();
            store.stageNormalizedRow(project,id,UUID.randomUUID(),row,value).block();
            assertThatThrownBy(() -> store.readSource(project,id,InputStream::readAllBytes).block())
                .hasMessageContaining("MISSING_FROM_DATABASE");
            UUID rolledBack = UUID.randomUUID();
            var tx = TransactionalOperator.create(new R2dbcTransactionManager(runtime.getConnectionFactory()));
            assertThatThrownBy(() -> tx.transactional(runtime.sql("INSERT INTO "+table+"(id,project_id) VALUES(:id,:project)")
                .bind("id",rolledBack).bind("project",project).fetch().rowsUpdated()
                .then(Mono.error(new IllegalStateException("rollback")))).block()).hasMessageContaining("rollback");
            assertThat(new PushDatasetRunDatabaseArtifacts(runtime).owns(project,rolledBack).block()).isFalse();
        }
    }

    @Test void noDatabaseScopeIsAnErrorAcrossReadWriteAndCleanupBoundaries() {
        UUID row = UUID.randomUUID(), lease = UUID.randomUUID();
        var semanticCoordinate = coordinate(SemanticArtifactKind.BATCH_INPUT);
        var proof = new DatabaseCleanupConfirmation(true,Instant.now());
        var runCoordinate = new ArtifactRunCoordinate(project,run);
        List<Mono<?>> calls = List.of(
            store.readSource(project,run,InputStream::readAllBytes),
            store.streamSource(project,run,new DefaultDataBufferFactory()).then(),
            store.readNormalizedRow(project,run,row),
            store.storeNormalizedRow(project,run,row,content()),
            store.stageNormalizedRow(project,run,lease,row,content()),
            store.writeExport(project,run,UUID.randomUUID(),out -> out.write(generated())),
            store.writeEphemeralExport(project,run,UUID.randomUUID(),out -> out.write(generated())),
            semantic().store(semanticCoordinate,generated()),
            store.deleteSource(project,run),
            store.deleteNormalizedArtifactPage(runCoordinate,10,proof),
            store.isRunStorageEmpty(runCoordinate,proof)
        );
        calls.forEach(call -> assertThatThrownBy(call::block).hasMessageContaining("DATABASE_SCOPE_REQUIRED"));
        assertThat(new PushDatasetRunDatabaseArtifacts(runtime).owns(project,run).block()).isFalse();
        assertThat(count("")).isZero();
    }

    @Test void cancelledUploadAndExportNeverPublishPartialPayloads() {
        var buffers = new DefaultDataBufferFactory();
        reactor.test.StepVerifier.create(store.storeSource(project,run,
            Flux.concat(Mono.just(buffers.wrap(generated())),Mono.never())))
            .thenCancel().verify(Duration.ofSeconds(5));
        assertThat(new PushDatasetRunDatabaseArtifacts(runtime).owns(project,run).block()).isFalse();
        store.storeExactSource(project,run,generated()).block();
        reactor.test.StepVerifier.create(store.writeExportReactive(project,run,UUID.randomUUID(),
            output -> Mono.fromRunnable(() -> {
                try { output.write(generated()); }
                catch (java.io.IOException error) { throw new IllegalStateException(error); }
            }).then(Mono.never()))).thenCancel().verify(Duration.ofSeconds(5));
        assertThat(count("exports/")).isZero();
    }

    @Test void normalizedCodecHasOneStrictVersionAndLocatorCannotSubstituteScope() throws Exception {
        var value = content();
        byte[] encoded = PushNormalizedContentCodec.encode(value);
        assertThat(PushNormalizedContentCodec.decode(new java.io.ByteArrayInputStream(encoded)).equals(value)).isTrue();
        byte[] oldVersion = encoded.clone(); oldVersion[4] = 1;
        byte[] invalidUtf8 = encoded.clone(); invalidUtf8[9] = (byte) 0xff;
        for (byte[] invalid : List.of(oldVersion, invalidUtf8, Arrays.copyOf(encoded,encoded.length-1), Arrays.copyOf(encoded,encoded.length+1))) {
            assertThatThrownBy(() -> PushNormalizedContentCodec.decode(new java.io.ByteArrayInputStream(invalid)))
                .isInstanceOfAny(IllegalStateException.class,java.io.IOException.class);
        }
        store.storeExactSource(project,run,generated()).block();
        UUID row = UUID.randomUUID();
        var stored = store.storeNormalizedRow(project,run,row,value).block();
        assertThatThrownBy(() -> store.readContentRevision(UUID.randomUUID(),run,stored.locator()).block())
            .hasMessageContaining("locator");
        assertThatThrownBy(() -> store.readContentRevision(project,run,stored.locator()+"/extra").block())
            .hasMessageContaining("locator");
        assertThat(store.readContentRevision(project,run,stored.locator()).block().equals(value)).isTrue();
    }

    @Test void pipelineReadsAfterFreshAdaptersWithoutAnyFileCopy() {
        byte[] source = generated();
        var receipt = store.storeExactSource(project,run,source).block();
        same(store.readSource(project,run,InputStream::readAllBytes).block(),source);
        same(bytes(store.streamSource(project,run,new DefaultDataBufferFactory())),source);
        assertThat(store.storeSource(project,run,Mono.just(new DefaultDataBufferFactory().wrap(source))).block()).isEqualTo(receipt);
        var row = UUID.randomUUID(); var lease = UUID.randomUUID(); var value = content();
        store.stageNormalizedRow(project,run,lease,row,value).block();
        assertThat(store.promoteStagedNormalizedRows(project,run,lease,List.of(row)).block()).containsExactly(row);
        store = new PostgresPushQualityDatasetArtifactStore(runtime);
        assertThat(store.readContentRevision(project,run,receipt.locator().replace("/source","/normalized/"+row)).block().equals(value)).isTrue();
        for (var kind : SemanticArtifactKind.values()) {
            var coordinate = coordinate(kind); byte[] response = generated();
            var saved = semantic().store(coordinate,response).block();
            same(semantic().read(coordinate,saved).block(),response);
            assertThat(semantic().store(coordinate,response).block()).isEqualTo(saved);
            var changed = new SemanticArtifactCoordinate(project,run,UUID.randomUUID(),coordinate.taskType(),kind,
                coordinate.artifactId(),coordinate.stageAttemptId(),coordinate.retentionDeadline());
            assertThatThrownBy(() -> semantic().read(changed,saved).block()).hasMessageContaining("identity mismatch");
            semantic().delete(coordinate,saved).block();
            semantic().delete(coordinate,saved).block();
            semantic().store(coordinate,response).block();
        }
        byte[] export = generated(); UUID first = UUID.randomUUID(), second = UUID.randomUUID();
        store.writeExport(project,run,first,output -> output.write(export)).block();
        store.writeEphemeralExportReactive(project,run,second,output -> Mono.fromCallable(() -> { output.write(export); return true; }).then()).block();
        same(bytes(store.streamExport(project,run,first,new DefaultDataBufferFactory())),export);
        same(bytes(store.streamEphemeralExport(project,run,second,new DefaultDataBufferFactory())),export);
        UUID failedExport = UUID.randomUUID();
        assertThatThrownBy(() -> store.writeExportReactive(project,run,failedExport,output -> Mono.fromCallable(() -> {
            output.write(export); throw new IllegalStateException("simulated export cancellation");
        }).then()).block()).hasMessageContaining("simulated export cancellation");
        assertThat(count("exports/")).isEqualTo(1);
        UUID clone = UUID.randomUUID();
        store.cloneSource(project,run,clone).block();
        same(store.readSource(project,clone,InputStream::readAllBytes).block(),source);
        assertThat(count("semantic/")).isEqualTo(2);
    }

    @RepeatedTest(5) void concurrentImmutableWritesAndResubscriptionKeepOneIdentity() {
        byte[] source = generated();
        var publication = store.storeExactSource(project,run,source);
        assertThat(Flux.range(0,12).flatMap(ignored -> publication,12).collectList().block(Duration.ofSeconds(30))).hasSize(12);
        assertThat(count("source")).isEqualTo(1);
        same(store.readSource(project,run,InputStream::readAllBytes).block(),source);
        assertThatThrownBy(() -> store.storeExactSource(project,run,generated()).block()).hasMessageContaining("IDENTITY_CONFLICT");
        assertThatThrownBy(() -> store.readSource(UUID.randomUUID(),run,InputStream::readAllBytes).block()).hasMessageContaining("PROJECT_MISMATCH");
        assertThatThrownBy(() -> runtime.sql("UPDATE push_quality_dataset_run_artifacts SET created_at=now() WHERE run_id=:run")
            .bind("run",run).fetch().rowsUpdated().block()).hasMessageContaining("permission denied");
        assertThat(owner.sql("SELECT has_table_privilege('qa_audit_query','push_quality_dataset_run_artifacts','SELECT') AS allowed")
            .map((row,ignored)->row.get("allowed",Boolean.class)).one().block()).isFalse();
    }

    @Test void outerRollbackLeavesNeitherPayloadNorStorageScope() {
        var tx = TransactionalOperator.create(new R2dbcTransactionManager(runtime.getConnectionFactory()));
        assertThatThrownBy(() -> tx.transactional(store.storeExactSource(project,run,generated())
            .then(Mono.error(new IllegalStateException("intentional rollback")))).block()).hasMessageContaining("intentional rollback");
        assertThat(count("")).isZero();
        assertThat(new PushDatasetRunDatabaseArtifacts(runtime).owns(project,run).block()).isFalse();
    }

    @Test void stagingPromotionRollsBackAsAUnitAndNeverDeletesExistingRows() {
        store.storeExactSource(project,run,generated()).block();
        UUID lease = UUID.randomUUID(), first = UUID.randomUUID(), second = UUID.randomUUID(), existing = UUID.randomUUID();
        var firstValue = content(); var existingValue = content();
        store.storeNormalizedRow(project,run,existing,existingValue).block();
        store.stageNormalizedRow(project,run,lease,first,firstValue).block();
        assertThatThrownBy(() -> store.promoteStagedNormalizedRows(project,run,lease,List.of(first,second)).block())
            .hasMessageContaining("MISSING_FROM_DATABASE");
        assertThat(count("staging/")).isEqualTo(1); assertThat(count("normalized/")).isEqualTo(1);
        store.stageNormalizedRow(project,run,lease,existing,existingValue).block();
        assertThat(store.promoteStagedNormalizedRows(project,run,lease,List.of(first,existing)).block()).containsExactly(first);
        assertThat(count("staging/")).isZero(); assertThat(count("normalized/")).isEqualTo(2);
    }

    @Test void fencedRetentionKeepsDatabaseScopeAndMissingPayloadNeverFallsBack() {
        store.storeExactSource(project,run,generated()).block();
        var coordinate = coordinate(SemanticArtifactKind.BATCH_INPUT);
        var saved = semantic().store(coordinate,generated()).block();
        var proof = new SemanticArtifactCleanupConfirmation(coordinate.artifactId(),UUID.randomUUID(),Instant.now());
        semantic().deleteRetained(coordinate.pathCoordinate(),proof).block();
        semantic().deleteRetained(coordinate.pathCoordinate(),proof).block();
        assertThatThrownBy(() -> semantic().read(coordinate,saved).block()).hasMessageContaining("MISSING_FROM_DATABASE");
        var dbProof = new DatabaseCleanupConfirmation(true,Instant.now());
        var runCoordinate = new ArtifactRunCoordinate(project,run);
        store.deleteSourceArtifact(runCoordinate,SourceArtifactKind.COMMITTED_SOURCE,dbProof).block();
        assertThat(store.isRunStorageEmpty(runCoordinate,dbProof).block()).isTrue();
        assertThat(new PushDatasetRunDatabaseArtifacts(runtime).owns(project,run).block()).isTrue();
        assertThatThrownBy(() -> store.readSource(project,run,InputStream::readAllBytes).block()).hasMessageContaining("MISSING_FROM_DATABASE");
        assertThatThrownBy(() -> owner.sql("DELETE FROM push_quality_dataset_run_artifact_scopes WHERE run_id=:run")
            .bind("run",run).fetch().rowsUpdated().block()).hasMessageContaining("immutable");
    }

    @Test void orphanAndCleanupPagesAreBoundedAndCanContinue() {
        store.storeExactSource(project,run,generated()).block();
        var lease = UUID.randomUUID();
        for (int index=0;index<3;index++) store.stageNormalizedRow(project,run,lease,UUID.randomUUID(),content()).block();
        var cutoff = Instant.now().plusSeconds(30);
        var candidates = store.findOrphanCandidates(new ArtifactOrphanCutoff(cutoff,500)).block();
        assertThat(candidates.stream().filter(candidate -> candidate.cursor().value().startsWith(project+"/"+run)).count()).isEqualTo(2);
        var firstPage = store.findOrphanCandidates(new ArtifactOrphanCutoff(cutoff,1)).block();
        var next = store.findOrphanCandidates(new ArtifactOrphanCutoff(cutoff,1,firstPage.getFirst().cursor())).block();
        assertThat(next.getFirst().cursor()).isGreaterThan(firstPage.getFirst().cursor());
        var path = new StagedLeaseCoordinate(new ArtifactRunCoordinate(project,run),lease);
        var proof = new DatabaseCleanupConfirmation(true,Instant.now());
        assertThat(store.deleteRunStaging(path,2,proof).block()).isEqualTo(new ArtifactCleanupPage(2,false));
        assertThat(store.deleteRunStaging(path,2,proof).block()).isEqualTo(new ArtifactCleanupPage(1,true));
        for (var kind : SemanticArtifactKind.values()) semantic().store(coordinate(kind),generated()).block();
        var semanticFirst = semantic().findOrphanCandidates(new SemanticArtifactOrphanCutoff(cutoff,1)).block();
        var semanticNext = semantic().findOrphanCandidates(new SemanticArtifactOrphanCutoff(cutoff,1,semanticFirst.getFirst().cursor())).block();
        assertThat(semanticNext.getFirst().cursor()).isGreaterThan(semanticFirst.getFirst().cursor());
        for (int index=0;index<3;index++) store.writeEphemeralExport(project,run,UUID.randomUUID(),output -> output.write(generated())).block();
        assertThat(store.deleteExpiredEphemeralExports(cutoff,2).block()).isEqualTo(2);
        assertThat(count("ephemeral/")).isEqualTo(1);
    }

}
