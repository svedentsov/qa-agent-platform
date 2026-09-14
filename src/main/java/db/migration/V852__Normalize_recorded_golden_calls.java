package db.migration;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.flywaydb.core.api.migration.BaseJavaMigration;
import org.flywaydb.core.api.migration.Context;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.util.HexFormat;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;

/** One-time, transactional normalization. Recorded calls are evidence, never dispatchable work. */
public final class V852__Normalize_recorded_golden_calls extends BaseJavaMigration {
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final String SELECTED = "(artifact_key LIKE 'private-inference/%' "
        + "OR artifact_key LIKE '.ai-operated-golden-source-inference-%')";
    private static final String REQUESTS = """
        SELECT q.project_id,q.program_id,q.artifact_key,q.revision,q.payload,q.payload_sha256,
            q.pipeline_run_id,q.created_at,r.payload AS result_payload,r.payload_sha256 AS result_sha256,
            d.id AS dataset_id,d.evaluator_code
        FROM push_quality_golden_operator_artifact_versions q
        LEFT JOIN push_quality_golden_operator_artifact_versions r
            ON r.project_id=q.project_id AND r.program_id=q.program_id
            AND r.artifact_key=regexp_replace(q.artifact_key,'request.json$','result.json') AND r.revision=1
        LEFT JOIN push_quality_golden_datasets d ON d.id=COALESCE(
            convert_from(q.payload,'UTF8')::jsonb#>>'{core,pins,identity,request,scope,datasetId}',
            convert_from(q.payload,'UTF8')::jsonb#>>'{core,pins,identity,request,datasetId}',
            convert_from(q.payload,'UTF8')::jsonb#>>'{core,pins,identity,goldenDatasetId}')::uuid
            AND d.project_id=q.project_id AND d.program_id=q.program_id
        WHERE (q.artifact_key LIKE 'private-inference/%/request.json'
            OR q.artifact_key LIKE '.ai-operated-golden-source-inference-%/request.json')
        ORDER BY q.project_id,q.program_id,q.artifact_key
        """;

    @Override public Integer getChecksum() { return 852001; }

    @Override public void migrate(Context context) throws Exception {
        try { normalize(context.getConnection()); }
        catch (Exception invalid) {
            // JDBC/parser diagnostics may contain values. Only a stable code may escape to migration logs.
            String code = invalid instanceof SQLException && invalid.getMessage() != null
                && invalid.getMessage().matches("GOLDEN_CALL_NORMALIZATION_V852_[A-Z_]+")
                ? invalid.getMessage() : "GOLDEN_CALL_NORMALIZATION_V852_INVALID_SOURCE";
            throw new SQLException(code, "23514");
        }
    }

    private static void normalize(Connection connection) throws Exception {
        require(!connection.getAutoCommit(), "TRANSACTION_REQUIRED");
        try (var sql = connection.createStatement()) {
            sql.execute("SET LOCAL lock_timeout='5s'; SET LOCAL statement_timeout='120s'");
            sql.execute("LOCK TABLE push_quality_golden_operator_artifact_versions, "
                + "push_quality_golden_operator_artifact_heads IN ACCESS EXCLUSIVE MODE");
            sql.execute(SCHEMA);
        }
        long selected = count(connection, "SELECT count(*) FROM push_quality_golden_operator_artifact_versions WHERE " + SELECTED);
        require(count(connection, "SELECT count(*) FROM push_quality_golden_operator_artifact_versions WHERE " + SELECTED
            + " AND (revision<>1 OR NOT (artifact_key LIKE '%/request.json' OR artifact_key LIKE '%/result.json'"
            + " OR (artifact_key LIKE '%/operation.lock' AND octet_length(payload)=0)))") == 0, "UNSUPPORTED_RECORD");
        long written = 0;
        try (var source = connection.createStatement();
             var insert = connection.prepareStatement("""
                 INSERT INTO push_quality_golden_recorded_calls
                    (id,project_id,program_id,golden_dataset_id,evaluator_code,operation_key,identity_sha256,
                     stage,workflow_role,attempt,outcome_code,request_created_at,result_completed_at,
                     prompt_sha256,invocation_metadata,operation_binding,request_binding,packet_metadata,
                     source_request,reconciliation,request_seal_sha256,result_seal_sha256)
                 VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?::jsonb,?::jsonb,?::jsonb,?::jsonb,?::jsonb,?::jsonb,?,?)
                 """);
             var input = connection.prepareStatement("""
                 INSERT INTO push_quality_golden_recorded_call_inputs(call_id,ordinal,input_value,input_sha256)
                 VALUES (?,?,?::jsonb,encode(digest(convert_to((?::jsonb)::text,'UTF8'),'sha256'),'hex'))
                 """);
             var response = connection.prepareStatement("""
                 INSERT INTO push_quality_golden_recorded_call_responses(call_id,body,body_sha256)
                 VALUES (?,?,?)
                 """)) {
            source.setFetchSize(32);
            try (ResultSet rows = source.executeQuery(REQUESTS)) {
                while (rows.next()) {
                    Call call = call(rows);
                    int i = 0;
                    insert.setObject(++i, call.id()); insert.setObject(++i, call.project());
                    insert.setObject(++i, call.program()); insert.setObject(++i, call.dataset());
                    insert.setString(++i, call.evaluator()); insert.setString(++i, call.key());
                    insert.setString(++i, call.identityHash()); insert.setString(++i, call.stage());
                    insert.setString(++i, call.role()); insert.setInt(++i, call.attempt());
                    insert.setString(++i, call.outcome()); insert.setObject(++i, call.started());
                    insert.setObject(++i, call.completed()); insert.setString(++i, call.promptHash());
                    insert.setString(++i, call.invocation().toString()); insert.setString(++i, call.operation().toString());
                    insert.setString(++i, call.binding().toString()); insert.setString(++i, call.packet().toString());
                    insert.setString(++i, call.source().toString()); insert.setString(++i, call.reconciliation().toString());
                    insert.setString(++i, call.requestSeal()); insert.setString(++i, call.resultSeal());
                    insert.addBatch();
                    int ordinal = 0;
                    for (JsonNode value : call.inputs()) {
                        input.setObject(1, call.id()); input.setInt(2, ++ordinal);
                        input.setString(3, value.toString()); input.setString(4, value.toString()); input.addBatch();
                    }
                    if (call.response() != null) {
                        response.setObject(1, call.id()); response.setBytes(2, call.response());
                        response.setString(3, hash(call.response())); response.addBatch();
                    }
                    written++;
                    if (written % 64 == 0) { insert.executeBatch(); input.executeBatch(); response.executeBatch(); }
                }
            }
            insert.executeBatch(); input.executeBatch(); response.executeBatch();
        }
        require(count(connection, "SELECT count(*) FROM push_quality_golden_recorded_calls") == written, "CALL_COUNT_MISMATCH");
        verify(connection);
        try (var sql = connection.createStatement()) {
            // Receipts retain identifiers, hashes, timestamps and disposition, not obsolete file envelopes.
            sql.executeUpdate("""
                INSERT INTO push_quality_golden_call_migration_receipts
                    (project_id,program_id,source_key_sha256,source_revision,source_payload_sha256,
                     source_byte_count,source_created_at,pipeline_run_id,record_kind,call_id)
                SELECT v.project_id,v.program_id,encode(digest(convert_to(v.artifact_key,'UTF8'),'sha256'),'hex'),
                    v.revision,v.payload_sha256,octet_length(v.payload),v.created_at,v.pipeline_run_id,
                    CASE WHEN v.artifact_key LIKE '%/request.json' THEN 'REQUEST'
                         WHEN v.artifact_key LIKE '%/result.json' THEN 'RESPONSE' ELSE 'EMPTY_MUTEX' END,
                    c.id
                FROM push_quality_golden_operator_artifact_versions v
                LEFT JOIN push_quality_golden_recorded_calls c ON c.project_id=v.project_id AND c.program_id=v.program_id
                    AND c.operation_key=split_part(v.artifact_key,'/',2)
                WHERE (v.artifact_key LIKE 'private-inference/%' OR v.artifact_key LIKE '.ai-operated-golden-source-inference-%')
                """);
            require(count(connection, "SELECT count(*) FROM push_quality_golden_call_migration_receipts") == selected,
                "RECEIPT_COUNT_MISMATCH");
            require(count(connection, "SELECT count(*) FROM push_quality_golden_call_migration_receipts "
                + "WHERE record_kind<>'EMPTY_MUTEX' AND call_id IS NULL") == 0, "UNMATCHED_SOURCE");
            require(count(connection, "SELECT count(*) FROM push_quality_golden_call_migration_receipts "
                + "WHERE record_kind='REQUEST'") == written, "REQUEST_COUNT_MISMATCH");
            sql.executeUpdate("DELETE FROM push_quality_golden_operator_artifact_heads WHERE " + SELECTED);
            sql.execute("ALTER TABLE push_quality_golden_operator_artifact_versions DISABLE TRIGGER trg_golden_operator_artifact_immutable_v819");
            require(sql.executeUpdate("DELETE FROM push_quality_golden_operator_artifact_versions WHERE " + SELECTED) == selected,
                "DELETE_COUNT_MISMATCH");
            sql.execute("ALTER TABLE push_quality_golden_operator_artifact_versions ENABLE TRIGGER trg_golden_operator_artifact_immutable_v819");
            sql.execute(GUARDS);
        }
    }

    private static Call call(ResultSet row) throws Exception {
        byte[] bytes = row.getBytes("payload");
        require(hash(bytes).equals(row.getString("payload_sha256")), "REQUEST_HASH_MISMATCH");
        JsonNode doc = JSON.readTree(bytes), core = doc.path("core"), pins = core.path("pins"), identity = pins.path("identity");
        keys(doc, Set.of("core", "sha256"));
        keys(core, Set.of("state", "operationKey", "identitySha256", "pins", "createdAt"));
        keys(pins, Set.of("identity", "operationKey", "promptSha256", "schemaVersion", "executablePath",
            "timeoutSeconds", "argumentsSha256", "executableSha256", "adapterFileInputs"));
        require("IN_FLIGHT".equals(core.path("state").asText()), "UNSUPPORTED_REQUEST_STATE");
        String key = text(core, "operationKey"), identityHash = text(core, "identitySha256");
        require(key.equals(text(pins, "operationKey")) && row.getString("artifact_key").split("/")[1].equals(key), "KEY_MISMATCH");
        require(row.getObject("dataset_id") != null, "DATASET_SCOPE_MISMATCH");
        UUID project = row.getObject("project_id", UUID.class), program = row.getObject("program_id", UUID.class);
        UUID dataset = row.getObject("dataset_id", UUID.class);
        boolean sourceCall = identity.has("goldenDatasetId");
        JsonNode scope = sourceCall ? identity : identity.path("scope");
        if (scope.isTextual()) scope = JSON.readTree(scope.textValue());
        if (!sourceCall) {
            keys(identity, Set.of("authorityProfileSetHash", "profilePublicationId", "request", "runtimeSha256", "scope"));
            keys(scope, Set.of("schemaVersion", "projectId", "programId", "operation"));
        }
        require(project.toString().equals(text(scope, "projectId")) && program.toString().equals(text(scope, "programId")),
            "IDENTITY_SCOPE_MISMATCH");
        JsonNode request = identity.path("request"), operation = sourceCall ? JSON.createObjectNode() : scope.path("operation");
        JsonNode binding = sourceCall ? JSON.createObjectNode() : request.has("scope") ? request.path("scope") : request;
        JsonNode packet = request.path("packet");
        if (!sourceCall && request.has("packet")) keys(request, Set.of("scope", "packet"));
        JsonNode inputs = packet.has("inputs") ? packet.path("inputs") : JSON.createArrayNode();
        require(inputs.isArray(), "INPUT_ARRAY_REQUIRED");
        ObjectNode packetMetadata = JSON.createObjectNode();
        if (!packet.isMissingNode()) {
            keys(packet, Set.of("createdAt", "number", "inputs"));
            packetMetadata.set("createdAt", packet.path("createdAt")); packetMetadata.set("number", packet.path("number"));
        }
        String kind = sourceCall ? "SOURCE" : text(operation, "kind");
        String stage = switch (kind) { case "SOURCE" -> "SOURCE"; case "REVIEW" -> "ANNOTATION";
            case "ADJUDICATION" -> "ADJUDICATION"; default -> throw failure("UNSUPPORTED_OPERATION"); };
        if (!sourceCall) require(dataset.toString().equals(text(binding, "datasetId")), "BINDING_SCOPE_MISMATCH");
        ObjectNode invocation = JSON.createObjectNode();
        invocation.put("recordedRequestTime", text(core, "createdAt"));
        for (String field : List.of("schemaVersion", "timeoutSeconds", "argumentsSha256", "executableSha256", "adapterFileInputs"))
            if (pins.has(field)) invocation.set(field.equals("adapterFileInputs") ? "adapterInputDigests" : field, pins.path(field));
        // No executable path or filesystem location survives as operational configuration.
        for (String field : List.of("authorityProfileSetHash", "profilePublicationId", "runtimeSha256"))
            if (identity.has(field)) invocation.set(field, identity.path(field));
        if (scope.has("schemaVersion")) invocation.set("operationSchemaVersion", scope.path("schemaVersion"));
        byte[] resultBytes = row.getBytes("result_payload"), response = null;
        OffsetDateTime completed = null;
        String outcome = "OUTCOME_UNKNOWN", resultSeal = null;
        JsonNode reconciliation = JSON.createObjectNode();
        if (resultBytes != null) {
            require(hash(resultBytes).equals(row.getString("result_sha256")), "RESPONSE_HASH_MISMATCH");
            JsonNode resultDoc = JSON.readTree(resultBytes), result = resultDoc.path("core");
            keys(resultDoc, Set.of("core", "sha256"));
            keys(result, Set.of("operationKey", "identitySha256", "code", "completedAt", "rawResponse", "reconciliation"));
            require(key.equals(text(result, "operationKey")) && identityHash.equals(text(result, "identitySha256")), "RESULT_IDENTITY_MISMATCH");
            outcome = text(result, "code");
            invocation.put("recordedResultTime", text(result, "completedAt"));
            completed = OffsetDateTime.parse(text(result, "completedAt")).truncatedTo(java.time.temporal.ChronoUnit.MICROS);
            if (result.has("rawResponse")) response = text(result, "rawResponse").getBytes(StandardCharsets.UTF_8);
            if (result.has("reconciliation")) reconciliation = result.path("reconciliation");
            resultSeal = text(resultDoc, "sha256");
        }
        require(!"RESULT".equals(outcome) || response != null, "RESPONSE_BODY_MISSING");
        return new Call(UUID.nameUUIDFromBytes(("golden-recorded-call-v1:" + project + ":" + program + ":" + key)
            .getBytes(StandardCharsets.UTF_8)), project, program, dataset, row.getString("evaluator_code"), key, identityHash,
            stage, sourceCall ? null : text(binding, "role"), sourceCall ? identity.path("attempt").asInt() : operation.path("attempt").asInt(),
            outcome, OffsetDateTime.parse(text(core, "createdAt")).truncatedTo(java.time.temporal.ChronoUnit.MICROS),
            completed, text(pins, "promptSha256"), invocation,
            operation, binding, packetMetadata, sourceCall ? identity : JSON.createObjectNode(), reconciliation,
            text(doc, "sha256"), resultSeal, inputs, response);
    }

    private static void verify(Connection connection) throws Exception {
        try (var source = connection.createStatement(); var read = connection.prepareStatement("""
            SELECT c.*,COALESCE((SELECT jsonb_agg(i.input_value ORDER BY i.ordinal)
                FROM push_quality_golden_recorded_call_inputs i WHERE i.call_id=c.id),'[]'::jsonb)::text AS inputs,
                r.body AS response_body FROM push_quality_golden_recorded_calls c
                LEFT JOIN push_quality_golden_recorded_call_responses r ON r.call_id=c.id WHERE c.id=?
            """)) {
            source.setFetchSize(32);
            try (var originals = source.executeQuery(REQUESTS)) {
                while (originals.next()) {
                    Call call = call(originals); read.setObject(1, call.id());
                    try (var actual = read.executeQuery()) {
                        require(actual.next(), "READBACK_MISSING");
                        require(call.project().equals(actual.getObject("project_id", UUID.class))
                            && call.program().equals(actual.getObject("program_id", UUID.class))
                            && call.dataset().equals(actual.getObject("golden_dataset_id", UUID.class))
                            && call.evaluator().equals(actual.getString("evaluator_code"))
                            && call.key().equals(actual.getString("operation_key"))
                            && call.identityHash().equals(actual.getString("identity_sha256"))
                            && call.stage().equals(actual.getString("stage"))
                            && java.util.Objects.equals(call.role(), actual.getString("workflow_role"))
                            && call.attempt() == actual.getInt("attempt")
                            && call.outcome().equals(actual.getString("outcome_code"))
                            && call.started().toInstant().equals(actual.getObject("request_created_at", OffsetDateTime.class).toInstant())
                            && java.util.Objects.equals(call.completed() == null ? null : call.completed().toInstant(),
                                actual.getObject("result_completed_at", OffsetDateTime.class) == null ? null
                                    : actual.getObject("result_completed_at", OffsetDateTime.class).toInstant())
                            && call.promptHash().equals(actual.getString("prompt_sha256"))
                            && call.requestSeal().equals(actual.getString("request_seal_sha256"))
                            && java.util.Objects.equals(call.resultSeal(), actual.getString("result_seal_sha256")), "METADATA_PARITY_FAILED");
                        for (var field : List.of(new Field("invocation_metadata", call.invocation()),
                            new Field("operation_binding", call.operation()), new Field("request_binding", call.binding()),
                            new Field("packet_metadata", call.packet()), new Field("source_request", call.source()),
                            new Field("reconciliation", call.reconciliation()), new Field("inputs", call.inputs())))
                            require(field.value().equals(JSON.readTree(actual.getString(field.column()))), "JSON_PARITY_FAILED");
                        require(java.util.Arrays.equals(call.response(), actual.getBytes("response_body")), "RESPONSE_PARITY_FAILED");
                    }
                }
            }
        }
    }

    private static long count(Connection connection, String query) throws SQLException {
        try (var sql = connection.createStatement(); var rows = sql.executeQuery(query)) { rows.next(); return rows.getLong(1); }
    }
    private static String text(JsonNode node, String field) throws SQLException {
        require(node.path(field).isTextual(), "TEXT_REQUIRED"); return node.path(field).textValue();
    }
    private static void keys(JsonNode node, Set<String> allowed) throws SQLException {
        require(node.isObject(), "OBJECT_REQUIRED");
        var actual = new TreeSet<String>(); node.fieldNames().forEachRemaining(actual::add);
        require(allowed.containsAll(actual), "UNSUPPORTED_FIELD");
    }
    private static String hash(byte[] value) throws Exception { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value)); }
    private static void require(boolean valid, String code) throws SQLException { if (!valid) throw failure(code); }
    private static SQLException failure(String code) { return new SQLException("GOLDEN_CALL_NORMALIZATION_V852_" + code, "23514"); }
    private record Field(String column, JsonNode value) { }
    private record Call(UUID id, UUID project, UUID program, UUID dataset, String evaluator, String key, String identityHash,
        String stage, String role, int attempt, String outcome, OffsetDateTime started, OffsetDateTime completed,
        String promptHash, JsonNode invocation, JsonNode operation, JsonNode binding, JsonNode packet, JsonNode source,
        JsonNode reconciliation, String requestSeal, String resultSeal, JsonNode inputs, byte[] response) { }

    private static final String SCHEMA = """
        CREATE TABLE push_quality_golden_recorded_calls (
            id UUID PRIMARY KEY, project_id UUID NOT NULL, program_id UUID NOT NULL, golden_dataset_id UUID NOT NULL,
            evaluator_code VARCHAR(120) NOT NULL, operation_key CHAR(64) NOT NULL CHECK(operation_key ~ '^[0-9a-f]{64}$'),
            identity_sha256 CHAR(64) NOT NULL CHECK(identity_sha256 ~ '^[0-9a-f]{64}$'),
            stage TEXT NOT NULL CHECK(stage IN ('SOURCE','ANNOTATION','ADJUDICATION')),
            workflow_role TEXT, attempt INTEGER NOT NULL CHECK(attempt BETWEEN 1 AND 100),
            outcome_code TEXT NOT NULL CHECK(outcome_code ~ '^[A-Z][A-Z0-9_]+$'),
            request_created_at TIMESTAMPTZ NOT NULL, result_completed_at TIMESTAMPTZ,
            prompt_sha256 CHAR(64) NOT NULL CHECK(prompt_sha256 ~ '^[0-9a-f]{64}$'),
            invocation_metadata JSONB NOT NULL CHECK(jsonb_typeof(invocation_metadata)='object'),
            operation_binding JSONB NOT NULL CHECK(jsonb_typeof(operation_binding)='object'),
            request_binding JSONB NOT NULL CHECK(jsonb_typeof(request_binding)='object'),
            packet_metadata JSONB NOT NULL CHECK(jsonb_typeof(packet_metadata)='object'),
            source_request JSONB NOT NULL CHECK(jsonb_typeof(source_request)='object'),
            reconciliation JSONB NOT NULL CHECK(jsonb_typeof(reconciliation)='object'),
            request_seal_sha256 CHAR(64) NOT NULL CHECK(request_seal_sha256 ~ '^[0-9a-f]{64}$'),
            result_seal_sha256 CHAR(64) CHECK(result_seal_sha256 ~ '^[0-9a-f]{64}$'),
            UNIQUE(project_id,program_id,operation_key),
            FOREIGN KEY(program_id,project_id) REFERENCES push_quality_golden_programs(id,project_id) ON DELETE RESTRICT,
            FOREIGN KEY(golden_dataset_id,project_id,evaluator_code)
                REFERENCES push_quality_golden_datasets(id,project_id,evaluator_code) ON DELETE RESTRICT,
            CHECK((outcome_code='OUTCOME_UNKNOWN' AND result_completed_at IS NULL AND result_seal_sha256 IS NULL)
                OR (outcome_code<>'OUTCOME_UNKNOWN' AND result_completed_at IS NOT NULL AND result_seal_sha256 IS NOT NULL))
        );
        CREATE INDEX ix_golden_recorded_calls_history ON push_quality_golden_recorded_calls
            (project_id,golden_dataset_id,request_created_at DESC,id);
        CREATE TABLE push_quality_golden_recorded_call_inputs (
            call_id UUID NOT NULL REFERENCES push_quality_golden_recorded_calls(id) ON DELETE RESTRICT,
            ordinal INTEGER NOT NULL CHECK(ordinal>0), input_value JSONB NOT NULL,
            input_sha256 CHAR(64) NOT NULL CHECK(input_sha256=encode(digest(convert_to(input_value::text,'UTF8'),'sha256'),'hex')),
            PRIMARY KEY(call_id,ordinal)
        );
        CREATE TABLE push_quality_golden_recorded_call_responses (
            call_id UUID PRIMARY KEY REFERENCES push_quality_golden_recorded_calls(id) ON DELETE RESTRICT,
            body BYTEA NOT NULL, body_sha256 CHAR(64) NOT NULL CHECK(body_sha256=encode(digest(body,'sha256'),'hex'))
        );
        CREATE TABLE push_quality_golden_call_migration_receipts (
            project_id UUID NOT NULL, program_id UUID NOT NULL,
            source_key_sha256 CHAR(64) NOT NULL CHECK(source_key_sha256 ~ '^[0-9a-f]{64}$'),
            source_revision BIGINT NOT NULL CHECK(source_revision>0), source_payload_sha256 CHAR(64) NOT NULL,
            source_byte_count BIGINT NOT NULL CHECK(source_byte_count>=0), source_created_at TIMESTAMPTZ NOT NULL,
            pipeline_run_id UUID, record_kind TEXT NOT NULL CHECK(record_kind IN ('REQUEST','RESPONSE','EMPTY_MUTEX')),
            call_id UUID REFERENCES push_quality_golden_recorded_calls(id) ON DELETE RESTRICT,
            normalized_at TIMESTAMPTZ NOT NULL DEFAULT clock_timestamp(),
            PRIMARY KEY(project_id,program_id,source_key_sha256,source_revision),
            CHECK(record_kind='EMPTY_MUTEX' OR call_id IS NOT NULL),
            CHECK(record_kind<>'EMPTY_MUTEX' OR source_byte_count=0)
        );
        COMMENT ON TABLE push_quality_golden_recorded_calls IS
            'Immutable recorded inference facts. RESULT means a response was recorded, not validated quality. Never dispatchable.';
        """;

    private static final String GUARDS = """
        CREATE FUNCTION immutable_golden_recorded_call_v852() RETURNS TRIGGER LANGUAGE plpgsql AS $$
        BEGIN RAISE EXCEPTION 'Recorded Golden inference is immutable' USING ERRCODE='23514'; END $$;
        DO $$ DECLARE relation TEXT; protected_role TEXT; BEGIN
            FOREACH relation IN ARRAY ARRAY['push_quality_golden_recorded_calls','push_quality_golden_recorded_call_inputs',
                'push_quality_golden_recorded_call_responses','push_quality_golden_call_migration_receipts'] LOOP
                EXECUTE format('CREATE TRIGGER immutable_recorded_call BEFORE UPDATE OR DELETE ON %I FOR EACH ROW EXECUTE FUNCTION immutable_golden_recorded_call_v852()',relation);
                EXECUTE format('CREATE TRIGGER no_truncate_recorded_call BEFORE TRUNCATE ON %I FOR EACH STATEMENT EXECUTE FUNCTION immutable_golden_recorded_call_v852()',relation);
                EXECUTE format('REVOKE ALL ON %I FROM PUBLIC',relation);
                FOREACH protected_role IN ARRAY ARRAY['qa_runtime','qa_audit_query','qa_audit_retention','qa_audit_retention_operator'] LOOP
                    IF EXISTS(SELECT 1 FROM pg_roles WHERE rolname=protected_role) THEN
                        EXECUTE format('REVOKE ALL ON %I FROM %I',relation,protected_role);
                    END IF;
                END LOOP;
                IF EXISTS(SELECT 1 FROM pg_roles WHERE rolname='qa_runtime') THEN
                    EXECUTE format('GRANT SELECT ON %I TO qa_runtime',relation);
                END IF;
            END LOOP;
        END $$;
        """;
}
