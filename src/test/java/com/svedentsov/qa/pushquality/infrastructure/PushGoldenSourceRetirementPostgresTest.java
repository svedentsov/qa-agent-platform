package com.svedentsov.qa.pushquality.infrastructure;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.svedentsov.qa.pushquality.domain.PushContentFingerprints;
import com.svedentsov.qa.pushquality.domain.PushIngestionContracts.NormalizedContent;
import db.migration.V854__Retire_golden_source_artifact_store;
import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.CSVPrinter;
import org.flywaydb.core.api.migration.Context;
import org.junit.jupiter.api.*;
import org.testcontainers.containers.PostgreSQLContainer;

import java.io.StringWriter;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.sql.Connection;
import java.sql.DriverManager;
import java.util.*;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

/** Technical values are generated in RAM and kept only in isolated PostgreSQL; assertions never print them. */
@Tag("push-quality-postgres")
class PushGoldenSourceRetirementPostgresTest {
    private static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine")
        .withDatabaseName("source_retirement").withUsername("qa").withPassword("qa");
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final String P = "push_quality_golden_provenance_";
    private static final String PREFIX = ".ai-operated-golden-source-spool-0123456789abcdef/";
    private static final String CODE = "TOV_TECHNICAL";
    private final UUID project = UUID.randomUUID(), program = UUID.randomUUID(), dataset = UUID.randomUUID(),
        importId = UUID.randomUUID(), generation = UUID.randomUUID(), referenceId = UUID.randomUUID();
    private final Map<String, JsonNode> originals = new HashMap<>();
    private Connection db;

    @BeforeAll static void start() throws Exception {
        POSTGRES.start(); try (var connection = POSTGRES.createConnection(""); var sql = connection.createStatement()) { sql.execute("CREATE ROLE qa_runtime NOLOGIN"); }
    }
    @AfterAll static void stop() { POSTGRES.stop(); }
    @BeforeEach void setup() throws Exception {
        String name = "src_" + UUID.randomUUID().toString().replace("-", "");
        try (var connection = POSTGRES.createConnection(""); var sql = connection.createStatement()) { sql.execute("CREATE DATABASE " + name); }
        db = DriverManager.getConnection(POSTGRES.getJdbcUrl().replace(POSTGRES.getDatabaseName(), name), "qa", "qa"); db.setAutoCommit(false);
        try (var sql = db.createStatement()) {
            sql.execute("""
                CREATE EXTENSION pgcrypto;
                CREATE TABLE test_case_projects(id UUID PRIMARY KEY);
                CREATE TABLE push_quality_golden_programs(id UUID PRIMARY KEY,project_id UUID,UNIQUE(id,project_id));
                CREATE TABLE push_quality_golden_pipeline_runs(id UUID PRIMARY KEY);
                CREATE TABLE push_quality_golden_datasets(id UUID PRIMARY KEY,project_id UUID,program_id UUID,evaluator_code TEXT);
                CREATE TABLE push_quality_golden_dataset_imports(id UUID PRIMARY KEY,project_id UUID,golden_dataset_id UUID,artifact_sha256 CHAR(64),artifact_size_bytes BIGINT);
                CREATE TABLE push_quality_golden_dataset_source_items(id UUID PRIMARY KEY,project_id UUID,golden_dataset_id UUID,import_id UUID,source_key TEXT,content_sha256 CHAR(64));
                CREATE TABLE push_quality_dataset_artifacts(project_id UUID,artifact_kind TEXT,scope_id UUID,artifact_id UUID,payload BYTEA,content_sha256 CHAR(64),content_length BIGINT);
                CREATE TABLE push_project_dictionary_versions(id UUID PRIMARY KEY,project_id UUID,dictionary_type TEXT,version INT,content_digest CHAR(64),entries_payload BYTEA,entries_plaintext_sha256 CHAR(64),entries_plaintext_bytes BIGINT);
                ALTER DEFAULT PRIVILEGES IN SCHEMA public GRANT ALL ON TABLES TO qa_runtime;
                """);
            sql.execute(Files.readString(Path.of("src/main/resources/db/migration/V819__Store_golden_operator_artifacts_in_database.sql")));
            sql.execute("INSERT INTO test_case_projects VALUES ('" + project + "')");
            sql.execute("INSERT INTO push_quality_golden_programs VALUES ('" + program + "','" + project + "')");
            sql.execute("INSERT INTO push_quality_golden_datasets VALUES ('" + dataset + "','" + project + "','" + program + "','" + CODE + "')");
        }
        db.commit();
    }
    @AfterEach void close() throws Exception { db.rollback(); db.close(); }

    @Test void retiresEveryFamilyAfterExactCanonicalParityAndPreservesOrderedGraphAndHistory() throws Exception {
        fixture(503, false, false, false); long count = count("SELECT count(*) FROM push_quality_golden_operator_artifact_versions");
        db.commit(); migrate(); db.commit();
        assertThat(count("SELECT count(*) FROM " + P + "receipts")).isEqualTo(count);
        assertThat(count("SELECT count(*) FROM pg_class WHERE relname IN ('push_quality_golden_operator_artifact_versions','push_quality_golden_operator_artifact_heads')")).isZero();
        assertThat(count("SELECT count(*) FROM pg_proc WHERE proname='push_quality_golden_operator_artifact_immutable_v819'")).isZero();
        assertThat(count("SELECT count(DISTINCT kind) FROM " + P + "events")).isEqualTo(13);
        assertThat(count("SELECT count(*) FROM " + P + "source_intents")).isEqualTo(503);
        assertThat(count("SELECT count(*) FROM " + P + "source_packet_members")).isEqualTo(503);
        assertThat(count("SELECT count(*) FROM " + P + "events WHERE kind='GENERATION_CONTRACT'")).isEqualTo(2);
        assertThat(count("SELECT count(*) FROM " + P + "events WHERE kind='STAGE_PROGRESS'")).isEqualTo(2);
        assertThat(count("SELECT count(*) FROM push_quality_golden_dataset_source_items")).isEqualTo(503);
        assertThat(count("SELECT count(*) FROM push_quality_dataset_artifacts")).isEqualTo(504);
        assertThat(count("SELECT count(*) FROM push_project_dictionary_versions")).isOne();
        // Reconstruct the original intent map using canonical source identities, not copied source values.
        compareOriginal(PREFIX + "evaluators/" + CODE + "/intent-map.json", """
            SELECT e.header || jsonb_build_object('entries',jsonb_agg(jsonb_build_object('sourceId',s.source_key,'requestedIntent',i.requested_intent) ORDER BY i.ordinal))
            FROM push_quality_golden_provenance_events e JOIN push_quality_golden_provenance_source_intents i ON i.event_id=e.id
            JOIN push_quality_golden_dataset_source_items s ON s.id=i.source_item_id WHERE e.kind='SOURCE_INTENTS' GROUP BY e.id
            """, "");
        for (int packet = 1; packet <= 2; packet++) {
            compareOriginal(PREFIX + "drafts/" + CODE + "/packet-" + packet + "/metadata.json", """
                SELECT e.header || jsonb_build_object('acceptedOriginalOrdinals',jsonb_agg(m.ordinal ORDER BY m.accepted_ordinal))
                FROM push_quality_golden_provenance_events e JOIN push_quality_golden_provenance_source_packet_members m ON m.event_id=e.id
                WHERE e.kind='SOURCE_PACKET' AND (e.header->>'packetOrdinal')::int=
                """ + packet + " GROUP BY e.id", "");
        }
        compareOriginal("generation-contract.json", """
            SELECT e.header || jsonb_build_object('evaluators',jsonb_agg(c.binding || jsonb_build_object('definition',c.definition,'policy',c.policy,
                'profileBinding',c.profile_binding,'profileDecisionPolicy',c.decision_policy) ORDER BY c.ordinal))
            FROM push_quality_golden_provenance_events e JOIN push_quality_golden_provenance_contract_evaluators c ON c.event_id=e.id
            WHERE e.kind='GENERATION_CONTRACT' AND e.source_revision=2 GROUP BY e.id
            """, "");
        compareOriginal("operator-evidence.json", """
            SELECT e.header || jsonb_build_object('stageSummary',jsonb_object_agg(s.stage,s.facts)) FROM push_quality_golden_provenance_events e
            JOIN push_quality_golden_provenance_stage_states s ON s.event_id=e.id WHERE e.kind='STAGE_PROGRESS' AND e.source_revision=2 GROUP BY e.id
            """, "redaction");
        assertThat(count("""
            SELECT count(*) FROM pg_class c CROSS JOIN unnest(ARRAY['INSERT','UPDATE','DELETE','TRUNCATE','REFERENCES','TRIGGER']) capability
            WHERE c.relkind='r' AND c.relname LIKE 'push_quality_golden_provenance_%' AND has_table_privilege('qa_runtime',c.oid,capability)
            """)).isZero();
        try (var sql = db.createStatement()) { sql.execute("SET LOCAL ROLE qa_runtime"); }
        assertThat(count("SELECT count(*) FROM " + P + "source_intents")).isEqualTo(503);
    }

    @Test void aCanonicalSourceMismatchRollsBackWithoutRemovingAnyOriginalValues() throws Exception {
        fixture(3, true, false, false); assertRollback("CSV_CONTENT_MISMATCH");
    }
    @Test void anOriginalPacketMismatchCannotBeHiddenByTheAcceptedCopy() throws Exception {
        fixture(3, false, true, false); assertRollback("PACKET_SELECTION_MISMATCH");
    }
    @Test void canonicalReferenceMismatchRollsBackTheAlreadyNormalizedSourceGraph() throws Exception {
        fixture(3, false, false, true); assertRollback("REFERENCE_VALUES_MISMATCH");
    }
    @Test void anUnrecognizedArtifactPreventsDroppingTheStore() throws Exception {
        fixture(3, false, false, false); store("unrecognized.json", 1, JSON.createObjectNode().put("value", UUID.randomUUID().toString()));
        assertRollback("UNRECOGNIZED_ARTIFACT");
    }
    @Test void rejectedValuesWithoutCanonicalRepresentationArePreservedAndBlockRetirement() throws Exception {
        fixture(3, false, false, false);
        String key = PREFIX + "drafts/" + CODE + "/packet-1/metadata.json";
        ObjectNode value = (ObjectNode) originals.get(key); value.put("rejectedRowCount", 1);
        replaceUncommitted(key, value); assertRollback("UNREPRESENTED_PACKET_VALUES");
    }
    @Test void wrongProjectOnAnExistingDatasetCannotBeNormalized() throws Exception {
        fixture(3, false, false, false); String key = PREFIX + "evaluators/" + CODE + "/metadata.json";
        ObjectNode value = (ObjectNode) originals.get(key); value.put("projectId", UUID.randomUUID().toString());
        replaceUncommitted(key, value); assertRollback("SCOPE_MISMATCH");
    }


    private void fixture(int size, boolean wrongCanonical, boolean wrongPacket, boolean wrongReference) throws Exception {
        String configurationHash = hash(UUID.randomUUID().toString().getBytes(StandardCharsets.UTF_8));
        ObjectNode checkpoint = scoped().put("runId", generation.toString()).put("createdAt", "2026-09-13T12:00:00.1234567Z")
            .put("configurationSha256", configurationHash).put("outputPathSha256", configurationHash);
        checkpoint.putObject("configuration").put("projectId", project.toString()).put("programId", program.toString()).put("packetSize", 200)
            .putArray("adapterFileInputs").addObject().put("argumentIndex", 1).put("sha256", configurationHash);
        store(PREFIX + "checkpoint.json", 1, checkpoint);
        var values = new ArrayList<NormalizedContent>(); var sourceIds = new ArrayList<UUID>();
        var csvBuffer = new StringWriter();
        try (var csv = new CSVPrinter(csvBuffer, CSVFormat.DEFAULT.builder().setHeader("id", "insight_title", "insight_description", "push_title", "push_text").get())) {
            for (int i = 0; i < size; i++) {
                UUID source = UUID.randomUUID(); sourceIds.add(source);
                var value = new NormalizedContent(UUID.randomUUID() + ",\"\nЁ", UUID.randomUUID().toString(),
                    i % 2 == 0 ? null : UUID.randomUUID().toString(), i % 2 == 0 ? null : UUID.randomUUID().toString());
                values.add(value);
                NormalizedContent actual = wrongCanonical && i == 0 ? new NormalizedContent(UUID.randomUUID().toString(), value.description(), null, null) : value;
                try (var insert = db.prepareStatement("INSERT INTO push_quality_golden_dataset_source_items VALUES (?,?,?,?,?,?)")) {
                    insert.setObject(1, source); insert.setObject(2, project); insert.setObject(3, dataset); insert.setObject(4, importId);
                    insert.setString(5, source.toString()); insert.setString(6, PushContentFingerprints.normalizedContentHash(actual)); insert.executeUpdate();
                }
                canonicalArtifact("GOLDEN_DATASET_SOURCE", source, PushNormalizedContentCodec.encode(actual));
            }
            // The published CSV is independently reordered across packet boundaries.
            for (int i = 0; i < size; i++) {
                int original = (i + 1) % size; NormalizedContent value = values.get(original);
                csv.printRecord(sourceIds.get(original), Objects.toString(value.insightTitle(), ""), Objects.toString(value.insightDescription(), ""), value.title(), value.description());
            }
        }
        byte[] csvBytes = csvBuffer.toString().getBytes(StandardCharsets.UTF_8); String artifactHash = hash(csvBytes);
        try (var insert = db.prepareStatement("INSERT INTO push_quality_golden_dataset_imports VALUES (?,?,?,?,?)")) {
            insert.setObject(1, importId); insert.setObject(2, project); insert.setObject(3, dataset); insert.setString(4, artifactHash); insert.setLong(5, csvBytes.length); insert.executeUpdate();
        }
        canonicalArtifact("GOLDEN_DATASET_IMPORT", importId, csvBytes);
        String datasetPrefix = PREFIX + "evaluators/" + CODE + "/";
        storeBytes(datasetPrefix + "partition.csv", 1, csvBytes, "text/csv"); storeBytes("golden-source/" + CODE + ".csv", 1, csvBytes, "text/csv");
        ObjectNode intents = datasetRoot().put("runId", generation.toString()).put("rowCount", size); var entries = intents.putArray("entries");
        for (UUID source : sourceIds) entries.addObject().put("sourceId", source.toString()).put("requestedIntent", "technical-" + UUID.randomUUID());
        String intentHash = store(datasetPrefix + "intent-map.json", 1, intents);
        ObjectNode metadata = datasetRoot().put("runId", generation.toString()).put("rowCount", size).put("artifactSha256", artifactHash)
            .put("configurationSha256", configurationHash).put("intentMapSha256", intentHash).put("partitionFilename", "retired.csv").put("intentMapFilename", "retired.json");
        store(datasetPrefix + "metadata.json", 1, metadata);
        int offset = 0;
        for (int packet = 1; packet <= 2; packet++) {
            int length = packet == 1 ? size / 2 : size - offset;
            String prefix = PREFIX + "drafts/" + CODE + "/packet-" + packet + "/";
            ObjectNode raw = JSON.createObjectNode().put("schemaVersion", "technical-response-v1"), accepted = raw.deepCopy();
            var rawRows = raw.putArray("rows"); var acceptedRows = accepted.putArray("rows");
            var ordinals = JSON.createArrayNode();
            for (int i = 0; i < length; i++) {
                rawRows.add(content(values.get(offset + length - i - 1))); acceptedRows.add(content(values.get(offset + i))); ordinals.add(length - i);
            }
            if (wrongPacket && packet == 1) ((ObjectNode) rawRows.get(0)).put("push_title", UUID.randomUUID().toString());
            String rawHash = store(prefix + "adapter-response.json", 1, raw), acceptedHash = store(prefix + "response.json", 1, accepted);
            ObjectNode packetRoot = datasetRoot().put("runId", generation.toString()).put("configurationSha256", configurationHash)
                .put("packetOrdinal", packet).put("startOffset", offset).put("rawCandidateCount", length).put("acceptedRowCount", length).put("rejectedRowCount", 0)
                .put("rawResponseSha256", rawHash).put("responseSha256", acceptedHash);
            packetRoot.set("acceptedOriginalOrdinals", ordinals); store(prefix + "metadata.json", 1, packetRoot); offset += length;
        }
        ObjectNode contract = scoped(); var evaluator = contract.putArray("evaluators").addObject().put("evaluatorCode", CODE).put("goldenDatasetId", dataset.toString());
        for (String key : List.of("definition", "policy", "profileBinding", "profileDecisionPolicy")) evaluator.putObject(key).put("technicalValue", UUID.randomUUID().toString());
        store("generation-contract.json", 1, contract); evaluator.put("aggregateRevision", 2); store("generation-contract.json", 2, contract);
        ObjectNode authority = scoped().put("datasetCount", 1); var authDataset = authority.putArray("datasets").addObject().put("evaluatorCode", CODE).put("goldenDatasetId", dataset.toString());
        authDataset.putArray("roles").addObject().put("role", "REVIEWER_A").put("agentProfileHash", configurationHash).put("instructionHash", configurationHash);
        store("authority-evidence.json", 1, authority);
        ObjectNode lineage = scoped(); lineage.putArray("parents").addObject().put("evaluatorCode", CODE).put("workDirectory", "retired-directory").put("kind", "PREPARED").put("preserveAll", true);
        store("external/" + configurationHash + "/technical.json", 1, lineage);
        ObjectNode transfer = scoped().put("artifactCount", 1); transfer.putArray("entries").addObject().put("key", "retired-metadata").put("length", 17).put("sha256", configurationHash);
        store("_migration/database-transfer-receipt.json", 1, transfer);
        ObjectNode validation = scoped();
        for (String section : List.of("generation", "registry", "runtime", "sourceContract", "transport", "validation", "redaction")) validation.putObject(section).put("technicalCounter", 1);
        store("golden-source-evidence.json", 1, validation);
        ObjectNode stage = scoped(); stage.putObject("redaction").put("obsolete", false);
        stage.putObject("stageSummary").putObject("SOURCE").put("status", "COMPLETED").put("completedCount", 1).put("requiredCount", 1).putNull("reasonCode").putNull("evidenceHash");
        store("operator-evidence.json", 1, stage); stage.put("generatedAt", "2026-09-13T12:00:00.1234567Z"); store("operator-evidence.json", 2, stage);
        ObjectNode transport = JSON.createObjectNode().put("schemaVersion", "technical-v1"); transport.putArray("entries").addObject()
            .put("goldenDatasetId", dataset.toString()).put("evaluatorCode", CODE).put("artifactSha256", artifactHash).put("filename", "retired.csv");
        store("golden-source-transport-manifest.json", 1, transport);
        var referenceEntries = JSON.createArrayNode().addObject().put("value", UUID.randomUUID().toString());
        byte[] entriesBytes = JSON.writeValueAsBytes(JSON.createArrayNode().add(referenceEntries));
        JsonNode expectedEntries = JSON.readTree(entriesBytes); String referenceDigest = hash(entriesBytes);
        String aad = "push-project-dictionary-artifact-v1|" + project + "|EDITORIAL_LEXICON|VERSION|" + referenceId + "|1|" + referenceDigest;
        byte[] envelope = ByteBuffer.allocate(73 + entriesBytes.length).put(new byte[]{'P','Q','D','A',2}).put(digest(aad.getBytes(StandardCharsets.UTF_8)))
            .put(digest(entriesBytes)).putInt(entriesBytes.length).put(entriesBytes).array();
        try (var insert = db.prepareStatement("INSERT INTO push_project_dictionary_versions VALUES (?,?,?,1,?,?,?,?)")) {
            insert.setObject(1, referenceId); insert.setObject(2, project); insert.setString(3, "EDITORIAL_LEXICON"); insert.setString(4, referenceDigest);
            insert.setBytes(5, envelope); insert.setString(6, hash(entriesBytes)); insert.setLong(7, entriesBytes.length); insert.executeUpdate();
        }
        ObjectNode reference = JSON.createObjectNode().put("id", referenceId.toString()).put("projectId", project.toString()).put("type", "EDITORIAL_LEXICON").put("version", 1).put("contentDigest", referenceDigest);
        reference.set("entries", wrongReference ? JSON.createArrayNode().add(UUID.randomUUID().toString()) : expectedEntries);
        String referenceHash = store("references/EDITORIAL_LEXICON--" + referenceId + ".json", 1, reference);
        ObjectNode referenceSet = JSON.createObjectNode().put("projectId", project.toString()).put("referenceCount", 1);
        referenceSet.putArray("references").addObject().put("versionId", referenceId.toString()).put("type", "EDITORIAL_LEXICON").put("artifactSha256", referenceHash)
            .put("contentDigest", referenceDigest).put("entryCount", expectedEntries.size()).put("filename", "retired.json");
        store("reference-export-manifest.json", 1, referenceSet);
    }

    private void canonicalArtifact(String kind, UUID id, byte[] bytes) throws Exception {
        try (var insert = db.prepareStatement("INSERT INTO push_quality_dataset_artifacts VALUES (?,?,?,?,?,?,?)")) {
            insert.setObject(1, project); insert.setString(2, kind); insert.setObject(3, dataset); insert.setObject(4, id);
            insert.setBytes(5, bytes); insert.setString(6, hash(bytes)); insert.setLong(7, bytes.length); insert.executeUpdate();
        }
    }
    private ObjectNode scoped() { return JSON.createObjectNode().put("schemaVersion", "technical-v1").put("projectId", project.toString()).put("programId", program.toString()); }
    private ObjectNode datasetRoot() { return scoped().put("goldenDatasetId", dataset.toString()).put("evaluatorCode", CODE); }
    private static ObjectNode content(NormalizedContent value) { return JSON.createObjectNode().put("push_title", value.title()).put("push_text", value.description()).put("insight_title", value.insightTitle()).put("insight_description", value.insightDescription()); }
    private String store(String key, int revision, JsonNode value) throws Exception {
        originals.put(key, value.deepCopy()); return storeBytes(key, revision, JSON.writeValueAsBytes(value), "application/json");
    }
    private String storeBytes(String key, int revision, byte[] bytes, String type) throws Exception {
        String hash = hash(bytes);
        try (var insert = db.prepareStatement("INSERT INTO push_quality_golden_operator_artifact_versions(project_id,program_id,artifact_key,revision,payload,payload_sha256,content_type) VALUES (?,?,?,?,?,?,?)")) {
            insert.setObject(1, project); insert.setObject(2, program); insert.setString(3, key); insert.setInt(4, revision); insert.setBytes(5, bytes); insert.setString(6, hash); insert.setString(7, type); insert.executeUpdate();
        }
        try (var insert = db.prepareStatement("INSERT INTO push_quality_golden_operator_artifact_heads VALUES (?,?,?,?) ON CONFLICT(project_id,program_id,artifact_key) DO UPDATE SET revision=excluded.revision")) {
            insert.setObject(1, project); insert.setObject(2, program); insert.setString(3, key); insert.setInt(4, revision); insert.executeUpdate();
        }
        return hash;
    }
    private void replaceUncommitted(String key, JsonNode value) throws Exception {
        byte[] bytes = JSON.writeValueAsBytes(value);
        try (var sql = db.createStatement()) { sql.execute("ALTER TABLE push_quality_golden_operator_artifact_versions DISABLE TRIGGER trg_golden_operator_artifact_immutable_v819"); }
        try (var update = db.prepareStatement("UPDATE push_quality_golden_operator_artifact_versions SET payload=?,payload_sha256=? WHERE artifact_key=?")) {
            update.setBytes(1, bytes); update.setString(2, hash(bytes)); update.setString(3, key); update.executeUpdate();
        }
        try (var sql = db.createStatement()) { sql.execute("ALTER TABLE push_quality_golden_operator_artifact_versions ENABLE TRIGGER trg_golden_operator_artifact_immutable_v819"); }
    }
    private void assertRollback(String code) throws Exception {
        long oldCount = count("SELECT count(*) FROM push_quality_golden_operator_artifact_versions"); db.commit();
        assertThatThrownBy(this::migrate).hasMessage("GOLDEN_SOURCE_V854_" + code); db.rollback();
        assertThat(count("SELECT count(*) FROM push_quality_golden_operator_artifact_versions")).isEqualTo(oldCount);
        assertThat(count("SELECT count(*) FROM pg_class WHERE relname LIKE 'push_quality_golden_provenance_%'")).isZero();
    }
    private void compareOriginal(String key, String query, String discarded) throws Exception {
        ObjectNode expected = ((ObjectNode) originals.get(key)).deepCopy(); if (!discarded.isBlank()) expected.remove(discarded);
        try (var sql = db.createStatement(); var rows = sql.executeQuery(query)) {
            assertThat(rows.next()).isTrue(); assertThat(expected.equals(JSON.readTree(rows.getString(1)))).as("normalized graph parity").isTrue();
            assertThat(rows.next()).isFalse();
        }
    }
    private void migrate() throws Exception { Context context = mock(Context.class); when(context.getConnection()).thenReturn(db); new V854__Retire_golden_source_artifact_store().migrate(context); }
    private long count(String query) throws Exception { try (var sql = db.createStatement(); var rows = sql.executeQuery(query)) { rows.next(); return rows.getLong(1); } }
    private static byte[] digest(byte[] value) throws Exception { return MessageDigest.getInstance("SHA-256").digest(value); }
    private static String hash(byte[] value) throws Exception { return HexFormat.of().formatHex(digest(value)); }
}
