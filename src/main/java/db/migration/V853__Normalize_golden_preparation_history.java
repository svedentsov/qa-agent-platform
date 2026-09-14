package db.migration;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.flywaydb.core.api.migration.BaseJavaMigration;
import org.flywaydb.core.api.migration.Context;

import javax.sql.DataSource;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.time.temporal.ChronoUnit;
import java.util.*;
import java.util.concurrent.*;

/** Normalized, immutable preparation history. This migration cannot resume or dispatch a pipeline. */
public final class V853__Normalize_golden_preparation_history extends BaseJavaMigration {
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final String SELECTED = "artifact_key IN ('operator-checkpoint.json','operator-checkpoint.json.pre-authority-merge')";
    private static final Set<String> ROOT_KEYS = Set.of("schemaVersion", "projectId", "programId", "profilePublicationId",
        "authorityProfileSetHash", "preparedSourcePoolManifestSha256", "updatedAt", "redaction", "stages", "datasets", "lastFailure");
    private final Map<String, Cached> latestDatasets = new HashMap<>(), latestPlans = new HashMap<>(), latestStages = new HashMap<>();
    private final Set<UUID> datasets = new HashSet<>(), stages = new HashSet<>(), plans = new HashSet<>(), packets = new HashSet<>();
    private Map<UUID, DatasetScope> scopes;

    @Override public Integer getChecksum() { return 853001; }
    @Override public void migrate(Context context) throws Exception {
        try { normalize(context); }
        catch (Exception failure) {
            Throwable cause = failure;
            while (cause instanceof ExecutionException || cause instanceof CompletionException) cause = cause.getCause();
            String code = cause instanceof SQLException && cause.getMessage() != null
                && cause.getMessage().matches("GOLDEN_PREPARATION_V853_[A-Z_]+")
                ? cause.getMessage() : "GOLDEN_PREPARATION_V853_INVALID_SOURCE";
            throw new SQLException(code, "23514");
        }
    }

    private void normalize(Context context) throws Exception {
        Connection db = context.getConnection();
        require(!db.getAutoCommit(), "TRANSACTION_REQUIRED");
        List<Source> sources = new ArrayList<>();
        try (var sql = db.createStatement()) {
            sql.execute("SET LOCAL lock_timeout='5s'; SET LOCAL statement_timeout='180s'");
            // Deny writes while bounded read-only connections decode independent versions in parallel.
            sql.execute("LOCK TABLE push_quality_golden_operator_artifact_versions, "
                + "push_quality_golden_operator_artifact_heads IN SHARE MODE");
            sql.execute(SCHEMA);
            try (var rows = sql.executeQuery("SELECT project_id,program_id,artifact_key,revision,payload_sha256,"
                + "octet_length(payload) AS bytes,created_at,pipeline_run_id FROM push_quality_golden_operator_artifact_versions WHERE "
                + SELECTED + " ORDER BY project_id,program_id,artifact_key,revision")) {
                while (rows.next()) sources.add(new Source(rows.getObject("project_id", UUID.class), rows.getObject("program_id", UUID.class),
                    rows.getString("artifact_key"), rows.getLong("revision"), rows.getString("payload_sha256"), rows.getLong("bytes"),
                    rows.getObject("created_at", OffsetDateTime.class), rows.getObject("pipeline_run_id", UUID.class)));
            }
        }
        scopes = new HashMap<>();
        try (var sql = db.createStatement(); var rows = sql.executeQuery("SELECT id,project_id,program_id,evaluator_code FROM push_quality_golden_datasets")) {
            while (rows.next()) scopes.put(rows.getObject("id", UUID.class), new DatasetScope(rows.getObject("project_id", UUID.class),
                rows.getObject("program_id", UUID.class), rows.getString("evaluator_code")));
        }
        if (!sources.isEmpty()) {
            DataSource dataSource = context.getConfiguration().getDataSource();
            require(dataSource != null, "READ_DATASOURCE_REQUIRED");
            try (var decoder = new Decoder(dataSource)) {
                var pending = new ArrayDeque<Future<Decoded>>();
                int index = 0;
                while (index < sources.size() && pending.size() < Decoder.PARALLELISM) pending.add(decoder.submit(sources.get(index++)));
                while (!pending.isEmpty()) {
                    Decoded decoded = pending.removeFirst().get();
                    if (index < sources.size()) pending.add(decoder.submit(sources.get(index++)));
                    persist(db, decoded);
                    int completed = index - pending.size();
                    if (completed % 100 == 0 || completed == sources.size())
                        System.getLogger(V853__Normalize_golden_preparation_history.class.getName()).log(System.Logger.Level.INFO,
                            "Golden preparation normalization: verified snapshots={0}/{1}, dataset versions={2}, packets={3}, pending commit=true",
                            completed, sources.size(), datasets.size(), packets.size());
                }
            }
        }
        try (var sql = db.createStatement()) {
            require(count(db, "SELECT count(*) FROM push_quality_golden_preparation_snapshots") == sources.size(), "SNAPSHOT_COUNT_MISMATCH");
            require(count(db, "SELECT count(*) FROM push_quality_golden_preparation_migration_receipts") == sources.size(), "RECEIPT_COUNT_MISMATCH");
            sql.executeUpdate("DELETE FROM push_quality_golden_operator_artifact_heads WHERE " + SELECTED);
            sql.execute("ALTER TABLE push_quality_golden_operator_artifact_versions DISABLE TRIGGER trg_golden_operator_artifact_immutable_v819");
            require(sql.executeUpdate("DELETE FROM push_quality_golden_operator_artifact_versions WHERE " + SELECTED) == sources.size(), "DELETE_COUNT_MISMATCH");
            sql.execute("ALTER TABLE push_quality_golden_operator_artifact_versions ENABLE TRIGGER trg_golden_operator_artifact_immutable_v819");
            sql.execute(GUARDS);
        }
    }

    private void persist(Connection db, Decoded decoded) throws Exception {
        Source source = decoded.source(); ObjectNode root = decoded.root();
        require(ROOT_KEYS.containsAll(names(root)), "UNSUPPORTED_ROOT_FIELD");
        require(source.project().toString().equals(text(root, "projectId")) && source.program().toString().equals(text(root, "programId")), "SCOPE_MISMATCH");
        ObjectNode rootFields = without(root, Set.of("datasets", "stages", "redaction"));
        ObjectNode stageLinks = JSON.createObjectNode(), datasetLinks = JSON.createObjectNode();
        for (var stage : fields(object(root, "stages")))
            stageLinks.put(stage.getKey(), stage(db, source, stage.getKey(), stage.getValue()).toString());
        for (var dataset : fields(object(root, "datasets")))
            datasetLinks.put(dataset.getKey(), dataset(db, source, dataset.getKey(), dataset.getValue()).toString());
        UUID id = id("snapshot", source, source.key() + ":" + source.revision() + ":" + source.hash());
        String origin = source.key().endsWith(".pre-authority-merge") ? "BEFORE_AUTHORITY_MERGE" : "PROGRAM_PROGRESS";
        try (var insert = db.prepareStatement("""
            INSERT INTO push_quality_golden_preparation_snapshots(id,project_id,program_id,origin,source_revision,
                recorded_at,root_fields) VALUES (?,?,?,?,?,?,?::jsonb) RETURNING root_fields::text
            """)) {
            insert.setObject(1, id); insert.setObject(2, source.project()); insert.setObject(3, source.program());
            insert.setString(4, origin); insert.setLong(5, source.revision());
            insert.setObject(6, OffsetDateTime.parse(text(root, "updatedAt")).truncatedTo(ChronoUnit.MICROS));
            insert.setString(7, rootFields.toString());
            try (var actual = insert.executeQuery()) { require(actual.next() && rootFields.equals(JSON.readTree(actual.getString(1))), "ROOT_PARITY_FAILED"); }
        }
        links(db, "push_quality_golden_preparation_snapshot_stages", "stage_name", "stage_version_id", id, stageLinks);
        links(db, "push_quality_golden_preparation_snapshot_datasets", "dataset_key", "dataset_version_id", id, datasetLinks);
        // All distinct atoms have independent readback; now verify the exact graph for every historical snapshot.
        verifyLinks(db, "push_quality_golden_preparation_snapshot_stages", "stage_name", "stage_version_id", id, stageLinks);
        verifyLinks(db, "push_quality_golden_preparation_snapshot_datasets", "dataset_key", "dataset_version_id", id, datasetLinks);
        try (var receipt = db.prepareStatement("""
            INSERT INTO push_quality_golden_preparation_migration_receipts
                (snapshot_id,project_id,program_id,source_key_sha256,source_revision,source_payload_sha256,
                 source_byte_count,source_created_at,pipeline_run_id,discarded_metadata)
            VALUES (?,?,?,?,?,?,?,?,?,?::text[])
            """)) {
            receipt.setObject(1, id); receipt.setObject(2, source.project()); receipt.setObject(3, source.program());
            receipt.setString(4, hash(source.key())); receipt.setLong(5, source.revision()); receipt.setString(6, source.hash());
            receipt.setLong(7, source.bytes()); receipt.setObject(8, source.createdAt()); receipt.setObject(9, source.run());
            receipt.setString(10, root.has("redaction") ? "{redaction}" : "{}"); receipt.executeUpdate();
        }
    }

    private UUID stage(Connection db, Source source, String name, JsonNode value) throws Exception {
        require(name.matches("[A-Z][A-Z0-9_]{0,127}") && value.isObject(), "STAGE_SHAPE_INVALID");
        String cacheKey = source.project() + ":" + source.program() + ":" + name;
        Cached cached = latestStages.get(cacheKey);
        if (cached != null && cached.value().equals(value)) return cached.id();
        UUID id = id("stage", source, name + ":" + hash(value.toString()));
        if (stages.add(id)) {
            try (var insert = db.prepareStatement("""
                INSERT INTO push_quality_golden_preparation_stage_versions
                    (id,project_id,program_id,stage_name,status,stage_values) VALUES (?,?,?,?,?,?::jsonb) RETURNING stage_values::text
                """)) {
                insert.setObject(1, id); insert.setObject(2, source.project()); insert.setObject(3, source.program());
                insert.setString(4, name); insert.setString(5, text(value, "status")); insert.setString(6, value.toString());
                try (var actual = insert.executeQuery()) { require(actual.next() && value.equals(JSON.readTree(actual.getString(1))), "STAGE_PARITY_FAILED"); }
            }
        }
        latestStages.put(cacheKey, new Cached(id, value)); return id;
    }

    private UUID dataset(Connection db, Source source, String key, JsonNode value) throws Exception {
        require(value.isObject(), "DATASET_SHAPE_INVALID");
        UUID dataset = UUID.fromString(text(value, "goldenDatasetId"));
        DatasetScope scope = scopes.get(dataset);
        require(scope != null && scope.project().equals(source.project()) && scope.program().equals(source.program())
            && scope.evaluator().equals(text(value, "evaluatorCode")), "DATASET_SCOPE_MISMATCH");
        String cacheKey = source.project() + ":" + source.program() + ":" + key;
        Cached cached = latestDatasets.get(cacheKey);
        if (cached != null && cached.value().equals(value)) return cached.id();
        ObjectNode state = without(value, Set.of("reviewPacketPlans"));
        ObjectNode planLinks = JSON.createObjectNode();
        if (value.has("reviewPacketPlans")) for (var plan : fields(object(value, "reviewPacketPlans")))
            planLinks.put(plan.getKey(), plan(db, source, dataset, plan.getKey(), plan.getValue()).toString());
        UUID id = id("dataset", source, dataset + ":" + hash(state.toString() + "|" + value.has("reviewPacketPlans") + "|" + planLinks));
        if (datasets.add(id)) {
            try (var insert = db.prepareStatement("""
                INSERT INTO push_quality_golden_preparation_dataset_versions
                    (id,project_id,program_id,golden_dataset_id,evaluator_code,state_values,review_plans_recorded)
                VALUES (?,?,?,?,?,?::jsonb,?) RETURNING state_values::text
                """)) {
                insert.setObject(1, id); insert.setObject(2, source.project()); insert.setObject(3, source.program());
                insert.setObject(4, dataset); insert.setString(5, scope.evaluator()); insert.setString(6, state.toString());
                insert.setBoolean(7, value.has("reviewPacketPlans"));
                try (var actual = insert.executeQuery()) { require(actual.next() && state.equals(JSON.readTree(actual.getString(1))), "DATASET_PARITY_FAILED"); }
            }
            links(db, "push_quality_golden_preparation_dataset_plans", "plan_name", "plan_version_id", id, planLinks);
            verifyLinks(db, "push_quality_golden_preparation_dataset_plans", "plan_name", "plan_version_id", id, planLinks);
        }
        latestDatasets.put(cacheKey, new Cached(id, value)); return id;
    }

    private UUID plan(Connection db, Source source, UUID dataset, String key, JsonNode value) throws Exception {
        require(value.isObject(), "PLAN_SHAPE_INVALID");
        String cacheKey = source.project() + ":" + source.program() + ":" + dataset + ":" + key;
        Cached cached = latestPlans.get(cacheKey);
        if (cached != null && cached.value().equals(value)) return cached.id();
        ObjectNode metadata = without(value, Set.of("packets"));
        require(value.path("packets").isArray(), "PACKET_ARRAY_REQUIRED");
        var packetLinks = JSON.createArrayNode();
        for (JsonNode packet : value.path("packets")) packetLinks.add(packet(db, source, dataset, packet).toString());
        UUID id = id("plan", source, dataset + ":" + hash(metadata.toString() + "|" + packetLinks));
        if (plans.add(id)) {
            try (var insert = db.prepareStatement("""
                INSERT INTO push_quality_golden_preparation_plan_versions
                    (id,project_id,program_id,golden_dataset_id,identity_hash,plan_metadata)
                VALUES (?,?,?,?,?,?::jsonb) RETURNING plan_metadata::text
                """)) {
                insert.setObject(1, id); insert.setObject(2, source.project()); insert.setObject(3, source.program());
                insert.setObject(4, dataset); insert.setString(5, text(value, "identityHash")); insert.setString(6, metadata.toString());
                try (var actual = insert.executeQuery()) { require(actual.next() && metadata.equals(JSON.readTree(actual.getString(1))), "PLAN_PARITY_FAILED"); }
            }
            try (var insert = db.prepareStatement("INSERT INTO push_quality_golden_preparation_plan_packets VALUES (?,?,?)")) {
                for (int i = 0; i < packetLinks.size(); i++) {
                    insert.setObject(1, id); insert.setInt(2, i + 1); insert.setObject(3, UUID.fromString(packetLinks.get(i).asText())); insert.addBatch();
                }
                insert.executeBatch();
            }
            try (var read = db.prepareStatement("SELECT COALESCE(jsonb_agg(packet_id ORDER BY ordinal),'[]'::jsonb)::text FROM push_quality_golden_preparation_plan_packets WHERE plan_version_id=?")) {
                read.setObject(1, id); try (var actual = read.executeQuery()) {
                    require(actual.next() && packetLinks.equals(JSON.readTree(actual.getString(1))), "PLAN_LINK_PARITY_FAILED");
                }
            }
        }
        latestPlans.put(cacheKey, new Cached(id, value)); return id;
    }

    private UUID packet(Connection db, Source source, UUID dataset, JsonNode value) throws Exception {
        require(value.isObject() && value.path("inputs").isArray(), "PACKET_SHAPE_INVALID");
        UUID id = id("packet", source, dataset + ":" + hash(value.toString()));
        if (packets.add(id)) {
            ObjectNode metadata = without(value, Set.of("inputs"));
            try (var insert = db.prepareStatement("""
                INSERT INTO push_quality_golden_preparation_packets(id,project_id,program_id,golden_dataset_id,packet_metadata)
                VALUES (?,?,?,?,?::jsonb) RETURNING packet_metadata::text
                """)) {
                insert.setObject(1, id); insert.setObject(2, source.project()); insert.setObject(3, source.program());
                insert.setObject(4, dataset); insert.setString(5, metadata.toString());
                try (var actual = insert.executeQuery()) { require(actual.next() && metadata.equals(JSON.readTree(actual.getString(1))), "PACKET_PARITY_FAILED"); }
            }
            try (var insert = db.prepareStatement("""
                INSERT INTO push_quality_golden_preparation_packet_inputs(packet_id,ordinal,input_value,input_sha256)
                VALUES (?,?,?::jsonb,encode(digest(convert_to((?::jsonb)::text,'UTF8'),'sha256'),'hex'))
                """)) {
                int ordinal = 0;
                for (JsonNode input : value.path("inputs")) {
                    insert.setObject(1, id); insert.setInt(2, ++ordinal); insert.setString(3, input.toString()); insert.setString(4, input.toString()); insert.addBatch();
                }
                insert.executeBatch();
            }
            try (var read = db.prepareStatement("SELECT COALESCE(jsonb_agg(input_value ORDER BY ordinal),'[]'::jsonb)::text FROM push_quality_golden_preparation_packet_inputs WHERE packet_id=?")) {
                read.setObject(1, id); try (var actual = read.executeQuery()) {
                    require(actual.next() && value.path("inputs").equals(JSON.readTree(actual.getString(1))), "INPUT_PARITY_FAILED");
                }
            }
        }
        return id;
    }

    private static void links(Connection db, String table, String key, String target, UUID owner, ObjectNode links) throws Exception {
        try (var insert = db.prepareStatement("INSERT INTO " + table + "(owner_id," + key + "," + target + ") VALUES (?,?,?)")) {
            for (var entry : fields(links)) {
                insert.setObject(1, owner); insert.setString(2, entry.getKey()); insert.setObject(3, UUID.fromString(entry.getValue().asText())); insert.addBatch();
            }
            insert.executeBatch();
        }
    }
    private static void verifyLinks(Connection db, String table, String key, String target, UUID owner, ObjectNode expected) throws Exception {
        try (var read = db.prepareStatement("SELECT COALESCE(jsonb_object_agg(" + key + "," + target + "),'{}'::jsonb)::text FROM " + table + " WHERE owner_id=?")) {
            read.setObject(1, owner); try (var actual = read.executeQuery()) {
                require(actual.next() && expected.equals(JSON.readTree(actual.getString(1))), "GRAPH_PARITY_FAILED");
            }
        }
    }
    private static Iterable<Map.Entry<String, JsonNode>> fields(JsonNode value) { return value::fields; }
    private static ObjectNode without(JsonNode value, Set<String> excluded) {
        ObjectNode result = JSON.createObjectNode();
        for (var entry : fields(value)) if (!excluded.contains(entry.getKey())) result.set(entry.getKey(), entry.getValue());
        return result;
    }
    private static Set<String> names(JsonNode value) { var names = new HashSet<String>(); value.fieldNames().forEachRemaining(names::add); return names; }
    private static ObjectNode object(JsonNode node, String field) throws SQLException { require(node.path(field).isObject(), "OBJECT_REQUIRED"); return (ObjectNode) node.path(field); }
    private static String text(JsonNode node, String field) throws SQLException { require(node.path(field).isTextual(), "TEXT_REQUIRED"); return node.path(field).textValue(); }
    private static String hash(String text) throws Exception { return hash(text.getBytes(StandardCharsets.UTF_8)); }
    private static String hash(byte[] bytes) throws Exception { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes)); }
    private static UUID id(String type, Source source, String value) { return UUID.nameUUIDFromBytes(("golden-preparation-v1:" + type + ":" + source.project() + ":" + source.program() + ":" + value).getBytes(StandardCharsets.UTF_8)); }
    private static long count(Connection db, String query) throws Exception { try (var sql = db.createStatement(); var rows = sql.executeQuery(query)) { rows.next(); return rows.getLong(1); } }
    private static void require(boolean valid, String code) throws SQLException { if (!valid) throw new SQLException("GOLDEN_PREPARATION_V853_" + code, "23514"); }
    private record Source(UUID project, UUID program, String key, long revision, String hash, long bytes, OffsetDateTime createdAt, UUID run) { }
    private record Decoded(Source source, ObjectNode root) { }
    private record DatasetScope(UUID project, UUID program, String evaluator) { }
    private record Cached(UUID id, JsonNode value) { }

    private static final class Decoder implements AutoCloseable {
        private static final int PARALLELISM = 4;
        private final ExecutorService pool = Executors.newFixedThreadPool(PARALLELISM);
        private final Queue<Connection> connections = new ConcurrentLinkedQueue<>();
        private final java.util.concurrent.atomic.AtomicBoolean closing = new java.util.concurrent.atomic.AtomicBoolean();
        private final ThreadLocal<Connection> local;
        Decoder(DataSource source) {
            local = ThreadLocal.withInitial(() -> {
                try {
                    Connection db = source.getConnection(); connections.add(db);
                    if (closing.get()) { db.close(); throw new SQLException("GOLDEN_PREPARATION_V853_READER_CLOSED"); }
                    db.setReadOnly(true); return db;
                }
                catch (SQLException error) { throw new CompletionException(error); }
            });
        }
        Future<Decoded> submit(Source source) {
            return pool.submit(() -> {
                try (var read = local.get().prepareStatement("SELECT payload FROM push_quality_golden_operator_artifact_versions WHERE project_id=? AND program_id=? AND artifact_key=? AND revision=?")) {
                    read.setQueryTimeout(120); read.setObject(1, source.project()); read.setObject(2, source.program());
                    read.setString(3, source.key()); read.setLong(4, source.revision());
                    try (var rows = read.executeQuery()) {
                        require(rows.next(), "SOURCE_MISSING"); byte[] bytes = rows.getBytes(1);
                        require(bytes.length == source.bytes() && source.hash().equals(hash(bytes)), "SOURCE_HASH_MISMATCH");
                        JsonNode root = JSON.readTree(bytes); require(root.isObject(), "ROOT_OBJECT_REQUIRED");
                        return new Decoded(source, (ObjectNode) root);
                    }
                }
            });
        }
        @Override public void close() {
            closing.set(true);
            pool.shutdownNow();
            for (Connection db : connections) try { db.close(); } catch (SQLException ignored) { /* Parent transaction decides commit/rollback. */ }
        }
    }

    private static final String SCHEMA = """
        CREATE TABLE push_quality_golden_preparation_snapshots (
            id UUID PRIMARY KEY,project_id UUID NOT NULL,program_id UUID NOT NULL,
            origin TEXT NOT NULL CHECK(origin IN ('PROGRAM_PROGRESS','BEFORE_AUTHORITY_MERGE')),
            source_revision BIGINT NOT NULL CHECK(source_revision>0),recorded_at TIMESTAMPTZ NOT NULL,
            root_fields JSONB NOT NULL CHECK(jsonb_typeof(root_fields)='object'),
            UNIQUE(project_id,program_id,origin,source_revision),
            FOREIGN KEY(program_id,project_id) REFERENCES push_quality_golden_programs(id,project_id) ON DELETE RESTRICT
        );
        CREATE INDEX ix_golden_preparation_history ON push_quality_golden_preparation_snapshots(project_id,program_id,recorded_at DESC,id);
        CREATE TABLE push_quality_golden_preparation_stage_versions (
            id UUID PRIMARY KEY,project_id UUID NOT NULL,program_id UUID NOT NULL,stage_name TEXT NOT NULL,
            status TEXT NOT NULL,stage_values JSONB NOT NULL CHECK(jsonb_typeof(stage_values)='object'),
            FOREIGN KEY(program_id,project_id) REFERENCES push_quality_golden_programs(id,project_id) ON DELETE RESTRICT
        );
        CREATE TABLE push_quality_golden_preparation_dataset_versions (
            id UUID PRIMARY KEY,project_id UUID NOT NULL,program_id UUID NOT NULL,golden_dataset_id UUID NOT NULL,
            evaluator_code TEXT NOT NULL,state_values JSONB NOT NULL CHECK(jsonb_typeof(state_values)='object'),
            review_plans_recorded BOOLEAN NOT NULL,
            FOREIGN KEY(program_id,project_id) REFERENCES push_quality_golden_programs(id,project_id) ON DELETE RESTRICT,
            FOREIGN KEY(golden_dataset_id,project_id,evaluator_code) REFERENCES push_quality_golden_datasets(id,project_id,evaluator_code) ON DELETE RESTRICT
        );
        CREATE INDEX ix_golden_preparation_dataset ON push_quality_golden_preparation_dataset_versions(project_id,golden_dataset_id,id);
        CREATE TABLE push_quality_golden_preparation_plan_versions (
            id UUID PRIMARY KEY,project_id UUID NOT NULL,program_id UUID NOT NULL,golden_dataset_id UUID NOT NULL,
            identity_hash CHAR(64) NOT NULL CHECK(identity_hash ~ '^[0-9a-f]{64}$'),
            plan_metadata JSONB NOT NULL CHECK(jsonb_typeof(plan_metadata)='object'),
            FOREIGN KEY(program_id,project_id) REFERENCES push_quality_golden_programs(id,project_id) ON DELETE RESTRICT
        );
        CREATE TABLE push_quality_golden_preparation_packets (
            id UUID PRIMARY KEY,project_id UUID NOT NULL,program_id UUID NOT NULL,golden_dataset_id UUID NOT NULL,
            packet_metadata JSONB NOT NULL CHECK(jsonb_typeof(packet_metadata)='object'),
            FOREIGN KEY(program_id,project_id) REFERENCES push_quality_golden_programs(id,project_id) ON DELETE RESTRICT
        );
        CREATE TABLE push_quality_golden_preparation_packet_inputs (
            packet_id UUID NOT NULL REFERENCES push_quality_golden_preparation_packets(id) ON DELETE RESTRICT,
            ordinal INTEGER NOT NULL CHECK(ordinal>0),input_value JSONB NOT NULL,
            input_sha256 CHAR(64) NOT NULL CHECK(input_sha256=encode(digest(convert_to(input_value::text,'UTF8'),'sha256'),'hex')),
            PRIMARY KEY(packet_id,ordinal)
        );
        CREATE TABLE push_quality_golden_preparation_plan_packets (
            plan_version_id UUID NOT NULL REFERENCES push_quality_golden_preparation_plan_versions(id) ON DELETE RESTRICT,
            ordinal INTEGER NOT NULL CHECK(ordinal>0),packet_id UUID NOT NULL REFERENCES push_quality_golden_preparation_packets(id) ON DELETE RESTRICT,
            PRIMARY KEY(plan_version_id,ordinal)
        );
        CREATE TABLE push_quality_golden_preparation_dataset_plans (
            owner_id UUID NOT NULL REFERENCES push_quality_golden_preparation_dataset_versions(id) ON DELETE RESTRICT,
            plan_name TEXT NOT NULL,plan_version_id UUID NOT NULL REFERENCES push_quality_golden_preparation_plan_versions(id) ON DELETE RESTRICT,
            PRIMARY KEY(owner_id,plan_name)
        );
        CREATE TABLE push_quality_golden_preparation_snapshot_stages (
            owner_id UUID NOT NULL REFERENCES push_quality_golden_preparation_snapshots(id) ON DELETE RESTRICT,
            stage_name TEXT NOT NULL,stage_version_id UUID NOT NULL REFERENCES push_quality_golden_preparation_stage_versions(id) ON DELETE RESTRICT,
            PRIMARY KEY(owner_id,stage_name)
        );
        CREATE TABLE push_quality_golden_preparation_snapshot_datasets (
            owner_id UUID NOT NULL REFERENCES push_quality_golden_preparation_snapshots(id) ON DELETE RESTRICT,
            dataset_key TEXT NOT NULL,dataset_version_id UUID NOT NULL REFERENCES push_quality_golden_preparation_dataset_versions(id) ON DELETE RESTRICT,
            PRIMARY KEY(owner_id,dataset_key)
        );
        CREATE TABLE push_quality_golden_preparation_migration_receipts (
            snapshot_id UUID PRIMARY KEY REFERENCES push_quality_golden_preparation_snapshots(id) ON DELETE RESTRICT,
            project_id UUID NOT NULL,program_id UUID NOT NULL,source_key_sha256 CHAR(64) NOT NULL,
            source_revision BIGINT NOT NULL,source_payload_sha256 CHAR(64) NOT NULL,source_byte_count BIGINT NOT NULL,
            source_created_at TIMESTAMPTZ NOT NULL,pipeline_run_id UUID,discarded_metadata TEXT[] NOT NULL,
            normalized_at TIMESTAMPTZ NOT NULL DEFAULT clock_timestamp(),
            UNIQUE(project_id,program_id,source_key_sha256,source_revision)
        );
        COMMENT ON TABLE push_quality_golden_preparation_snapshots IS
            'Recorded preparation history with normalized stage/dataset/plan/packet references. Never an executable checkpoint.';
        """;
    private static final String GUARDS = """
        CREATE FUNCTION immutable_golden_preparation_v853() RETURNS TRIGGER LANGUAGE plpgsql AS $$
        BEGIN RAISE EXCEPTION 'Recorded Golden preparation is immutable' USING ERRCODE='23514'; END $$;
        DO $$ DECLARE relation TEXT; protected_role TEXT; BEGIN
            FOREACH relation IN ARRAY ARRAY['push_quality_golden_preparation_snapshots','push_quality_golden_preparation_stage_versions',
                'push_quality_golden_preparation_dataset_versions','push_quality_golden_preparation_plan_versions',
                'push_quality_golden_preparation_packets','push_quality_golden_preparation_packet_inputs',
                'push_quality_golden_preparation_plan_packets','push_quality_golden_preparation_dataset_plans',
                'push_quality_golden_preparation_snapshot_stages','push_quality_golden_preparation_snapshot_datasets',
                'push_quality_golden_preparation_migration_receipts'] LOOP
                EXECUTE format('CREATE TRIGGER immutable_preparation BEFORE UPDATE OR DELETE ON %I FOR EACH ROW EXECUTE FUNCTION immutable_golden_preparation_v853()',relation);
                EXECUTE format('CREATE TRIGGER no_truncate_preparation BEFORE TRUNCATE ON %I FOR EACH STATEMENT EXECUTE FUNCTION immutable_golden_preparation_v853()',relation);
                EXECUTE format('REVOKE ALL ON %I FROM PUBLIC',relation);
                FOREACH protected_role IN ARRAY ARRAY['qa_runtime','qa_audit_query','qa_audit_retention','qa_audit_retention_operator'] LOOP
                    IF EXISTS(SELECT 1 FROM pg_roles WHERE rolname=protected_role) THEN EXECUTE format('REVOKE ALL ON %I FROM %I',relation,protected_role); END IF;
                END LOOP;
                IF EXISTS(SELECT 1 FROM pg_roles WHERE rolname='qa_runtime') THEN EXECUTE format('GRANT SELECT ON %I TO qa_runtime',relation); END IF;
            END LOOP;
        END $$;
        """;
}
