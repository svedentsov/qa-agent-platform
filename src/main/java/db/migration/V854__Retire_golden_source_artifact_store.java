package db.migration;

import com.fasterxml.jackson.core.JsonFactory;
import com.fasterxml.jackson.core.StreamReadFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.svedentsov.qa.pushquality.domain.PushIngestionContracts.NormalizedContent;
import com.svedentsov.qa.pushquality.domain.PushContentFingerprints;
import com.svedentsov.qa.pushquality.infrastructure.PushNormalizedContentCodec;
import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.DuplicateHeaderMode;
import org.flywaydb.core.api.migration.BaseJavaMigration;
import org.flywaydb.core.api.migration.Context;

import java.io.ByteArrayInputStream;
import java.io.StringReader;
import java.nio.ByteBuffer;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.time.temporal.ChronoUnit;
import java.util.*;

/**
 * One-time provenance normalization, never an execution/recovery adapter.
 * Source values and reference entries remain in their canonical PostgreSQL records.
 * Ordered, typed relations replace document arrays; no filename or opaque document payload is retained.
 */
public final class V854__Retire_golden_source_artifact_store extends BaseJavaMigration {
    private static final ObjectMapper JSON = new ObjectMapper(JsonFactory.builder()
        .enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION).build())
        .enable(com.fasterxml.jackson.databind.DeserializationFeature.FAIL_ON_TRAILING_TOKENS);
    private static final String P = "push_quality_golden_provenance_";
    private static final Set<String> KINDS = Set.of("SOURCE_CAMPAIGN", "SOURCE_DATASET", "SOURCE_INTENTS",
        "SOURCE_PACKET", "GENERATION_CONTRACT", "AUTHORITY_SNAPSHOT", "SOURCE_LINEAGE", "TRANSFER_VERIFICATION",
        "SOURCE_VALIDATION", "STAGE_PROGRESS", "SOURCE_TRANSPORT", "REFERENCE_SET", "REFERENCE_VERSION");
    private final Map<String, List<Source>> index = new LinkedHashMap<>();
    private final Set<Source> processed = new HashSet<>();
    private final Map<UUID, Scope> scopes = new HashMap<>();
    private final Map<UUID, UUID> sourceDatasetEvents = new HashMap<>(), referenceEvents = new HashMap<>();

    @Override public Integer getChecksum() { return 854001; }
    @Override public void migrate(Context context) throws Exception {
        try { normalize(context.getConnection()); }
        catch (Exception failure) {
            String message = failure.getMessage();
            String code = failure instanceof SQLException && message != null && message.matches("GOLDEN_SOURCE_V854_[A-Z_]+")
                ? message : "GOLDEN_SOURCE_V854_INVALID_SOURCE";
            // Do not let JDBC/Jackson/CSV exceptions expose source values in startup logs.
            throw new SQLException(code, "23514");
        }
    }

    private void normalize(Connection db) throws Exception {
        require(!db.getAutoCommit(), "TRANSACTION_REQUIRED");
        List<Source> sources = new ArrayList<>();
        try (var sql = db.createStatement()) {
            sql.execute("SET LOCAL lock_timeout='5s'; SET LOCAL statement_timeout='180s'");
            sql.execute("LOCK TABLE push_quality_golden_operator_artifact_versions, push_quality_golden_operator_artifact_heads IN SHARE MODE");
            // Keep the exact canonical records used by the parity proof stable until commit.
            sql.execute("LOCK TABLE push_quality_golden_dataset_source_items, push_quality_golden_dataset_imports, "
                + "push_quality_dataset_artifacts, push_project_dictionary_versions IN SHARE MODE");
            sql.execute(SCHEMA);
            try (var rows = sql.executeQuery("SELECT project_id,program_id,artifact_key,revision,payload_sha256,"
                + "octet_length(payload) AS bytes,created_at,pipeline_run_id FROM push_quality_golden_operator_artifact_versions "
                + "ORDER BY project_id,program_id,artifact_key,revision")) {
                while (rows.next()) {
                    Source source = new Source(rows.getObject(1, UUID.class), rows.getObject(2, UUID.class), rows.getString(3),
                        rows.getLong(4), rows.getString(5), rows.getLong(6), rows.getObject(7, OffsetDateTime.class), rows.getObject(8, UUID.class));
                    sources.add(source); index.computeIfAbsent(key(source.project(), source.program(), source.key()), ignored -> new ArrayList<>()).add(source);
                }
            }
            try (var rows = sql.executeQuery("SELECT id,project_id,program_id,evaluator_code FROM push_quality_golden_datasets")) {
                while (rows.next()) scopes.put(rows.getObject(1, UUID.class), new Scope(rows.getObject(2, UUID.class),
                    rows.getObject(3, UUID.class), rows.getString(4)));
            }
        }
        // Source campaigns own dataset metadata, exact import copies, intents and accepted packet membership.
        for (Source source : sources) if (source.key().matches("\\.ai-operated-golden-source-spool-[a-f0-9]+/checkpoint\\.json")) campaign(db, source);
        // References must be verified against their immutable canonical versions before linking reference sets.
        for (Source source : sources) if (source.key().startsWith("references/")) reference(db, source);
        for (Source source : sources) {
            if (processed.contains(source)) continue;
            switch (source.key()) {
                case "generation-contract.json" -> contract(db, source);
                case "authority-evidence.json" -> authority(db, source);
                case "golden-source-evidence.json" -> validation(db, source);
                case "operator-evidence.json" -> stageProgress(db, source);
                case "golden-source-transport-manifest.json" -> transport(db, source);
                case "reference-export-manifest.json" -> referenceSet(db, source);
                case "_migration/database-transfer-receipt.json" -> transfer(db, source);
                default -> {
                    if (source.key().matches("external/[a-f0-9]{64}/[^/]+\\.json")) lineage(db, source);
                    else throw invalid("UNRECOGNIZED_ARTIFACT");
                }
            }
        }
        require(processed.size() == sources.size(), "SOURCE_COUNT_MISMATCH");
        require(count(db, "SELECT count(*) FROM " + P + "receipts") == sources.size(), "RECEIPT_COUNT_MISMATCH");
        try (var sql = db.createStatement()) {
            // No CASCADE: any unaccounted dependency aborts the entire migration, preserving the old store.
            sql.execute("DROP TABLE push_quality_golden_operator_artifact_heads");
            sql.execute("DROP TABLE push_quality_golden_operator_artifact_versions");
            sql.execute("DROP FUNCTION push_quality_golden_operator_artifact_immutable_v819()");
            sql.execute(GUARDS);
        }
    }

    private void campaign(Connection db, Source source) throws Exception {
        ObjectNode root = json(db, source);
        shape(root, "schemaVersion projectId programId runId createdAt configuration configurationSha256 outputPathSha256");
        scope(source, root); ObjectNode config = object(root, "configuration");
        require(text(config, "projectId").equals(source.project().toString()) && text(config, "programId").equals(source.program().toString()), "CONFIG_SCOPE_MISMATCH");
        // Hashes are historical provenance only, never executable identity or filesystem instructions.
        UUID event = event(db, source, "SOURCE_CAMPAIGN", null, without(root, "configuration outputPathSha256"));
        put(db, "source_configurations", fields("event_id", event, "parameters", without(config, "adapterFileInputs outputPathSha256 evidencePathSha256 manifestPathSha256")));
        var configInputs = array(config, "adapterFileInputs");
        var inputRows = new ArrayList<Map<String, Object>>();
        for (int i = 0; i < configInputs.size(); i++) {
            JsonNode input = configInputs.get(i); shape(input, "argumentIndex sha256");
            inputRows.add(fields("event_id", event, "ordinal", i + 1, "argument_index", number(input, "argumentIndex"), "content_sha256", text(input, "sha256")));
        }
        batch(db, "configuration_inputs", event, inputRows);
        receipt(db, source, event, "outputPathSha256 configuration.outputPathSha256 configuration.evidencePathSha256 configuration.manifestPathSha256");
        String prefix = source.key().substring(0, source.key().length() - "checkpoint.json".length());
        var members = index.values().stream().flatMap(Collection::stream)
            .filter(s -> s.project().equals(source.project()) && s.program().equals(source.program()) && s.key().startsWith(prefix + "evaluators/") && s.key().endsWith("/metadata.json"))
            .toList();
        require(!members.isEmpty(), "EMPTY_CAMPAIGN");
        for (Source member : members) sourceDataset(db, source, event, prefix, member);
    }

    private void sourceDataset(Connection db, Source campaign, UUID campaignEvent, String prefix, Source source) throws Exception {
        ObjectNode root = json(db, source);
        shape(root, "schemaVersion projectId programId runId goldenDatasetId evaluatorCode expectedRevision anchorEvaluatorVersionId adapterCallCount artifactSha256 completedAt configurationSha256 intentContractSha256 intentMapFilename intentMapSha256 intentSummarySha256 partitionFilename rowCount");
        UUID dataset = dataset(source, root); ObjectNode parent = json(db, campaign);
        require(text(root, "runId").equals(text(parent, "runId")) && text(root, "configurationSha256").equals(text(parent, "configurationSha256")), "CAMPAIGN_BINDING_MISMATCH");
        String code = text(root, "evaluatorCode"), memberPrefix = prefix + "evaluators/" + code + "/";
        require(source.key().equals(memberPrefix + "metadata.json"), "DATASET_KEY_MISMATCH");
        Source csv = one(source, memberPrefix + "partition.csv");
        Source copy = one(source, "golden-source/" + code + ".csv");
        byte[] bytes = bytes(db, csv);
        require(hash(bytes).equals(text(root, "artifactSha256")) && Arrays.equals(bytes, bytes(db, copy)), "CSV_COPY_MISMATCH");
        UUID importId = importFor(db, source, dataset, bytes);
        List<Item> ordered = csvItems(db, source, dataset, importId, bytes);
        require(ordered.size() == number(root, "rowCount"), "DATASET_ROWS_MISMATCH");
        UUID event = event(db, source, "SOURCE_DATASET", dataset, without(root, "partitionFilename intentMapFilename"));
        put(db, "source_datasets", fields("event_id", event, "campaign_event_id", campaignEvent, "import_id", importId));
        require(sourceDatasetEvents.put(dataset, event) == null, "DUPLICATE_SOURCE_DATASET");
        receipt(db, source, event, "partitionFilename intentMapFilename");
        receipt(db, csv, event, "duplicate-canonical-import"); receipt(db, copy, event, "duplicate-canonical-import");
        Source intent = one(source, memberPrefix + "intent-map.json");
        require(intent.hash().equals(text(root, "intentMapSha256")), "INTENT_HASH_MISMATCH");
        intents(db, intent, dataset, event, ordered);
        String draftPrefix = prefix + "drafts/" + code + "/";
        List<Source> packets = index.values().stream().flatMap(Collection::stream)
            .filter(s -> s.project().equals(source.project()) && s.program().equals(source.program()) && s.key().startsWith(draftPrefix) && s.key().endsWith("/metadata.json"))
            .toList();
        var covered = new HashSet<UUID>();
        for (Source packet : packets) packet(db, packet, event, root, ordered, covered);
        require(covered.size() == ordered.size(), "PACKET_COVERAGE_MISMATCH");
    }

    private UUID importFor(Connection db, Source source, UUID dataset, byte[] bytes) throws Exception {
        try (var query = db.prepareStatement("""
            SELECT i.id,a.payload,a.content_sha256,a.content_length FROM push_quality_golden_dataset_imports i
            JOIN push_quality_dataset_artifacts a ON a.project_id=i.project_id AND a.scope_id=i.golden_dataset_id
                AND a.artifact_id=i.id AND a.artifact_kind='GOLDEN_DATASET_IMPORT'
            WHERE i.project_id=? AND i.golden_dataset_id=? AND i.artifact_sha256=? AND i.artifact_size_bytes=?
            """)) {
            query.setObject(1, source.project()); query.setObject(2, dataset); query.setString(3, hash(bytes)); query.setLong(4, bytes.length);
            try (var rows = query.executeQuery()) {
                require(rows.next(), "CANONICAL_IMPORT_MISSING"); UUID id = rows.getObject(1, UUID.class);
                require(Arrays.equals(bytes, rows.getBytes(2)) && hash(bytes).equals(rows.getString(3)) && bytes.length == rows.getLong(4), "CANONICAL_IMPORT_MISMATCH");
                require(!rows.next(), "CANONICAL_IMPORT_AMBIGUOUS"); return id;
            }
        }
    }

    private List<Item> csvItems(Connection db, Source source, UUID dataset, UUID importId, byte[] bytes) throws Exception {
        Map<String, Item> canonical = new HashMap<>();
        try (var query = db.prepareStatement("""
            SELECT s.id,s.source_key,s.content_sha256,a.payload,a.content_sha256,a.content_length
            FROM push_quality_golden_dataset_source_items s JOIN push_quality_dataset_artifacts a
                ON a.project_id=s.project_id AND a.scope_id=s.golden_dataset_id AND a.artifact_id=s.id AND a.artifact_kind='GOLDEN_DATASET_SOURCE'
            WHERE s.project_id=? AND s.golden_dataset_id=? AND s.import_id=?
            """)) {
            query.setObject(1, source.project()); query.setObject(2, dataset); query.setObject(3, importId);
            try (var rows = query.executeQuery()) { while (rows.next()) {
                byte[] payload = rows.getBytes(4);
                require(payload.length == rows.getLong(6) && hash(payload).equals(rows.getString(5)), "CANONICAL_SOURCE_HASH_MISMATCH");
                NormalizedContent content = PushNormalizedContentCodec.decode(new ByteArrayInputStream(payload));
                require(PushContentFingerprints.normalizedContentHash(content).equals(rows.getString(3)), "CANONICAL_CONTENT_MISMATCH");
                Item item = new Item(rows.getObject(1, UUID.class), rows.getString(2), content);
                require(canonical.put(item.key(), item) == null, "CANONICAL_SOURCE_AMBIGUOUS");
            } }
        }
        var ordered = new ArrayList<Item>(); var seen = new HashSet<UUID>();
        String csvText = utf8(bytes); if (csvText.startsWith("\ufeff")) csvText = csvText.substring(1);
        try (var csv = CSVFormat.DEFAULT.builder().setHeader().setSkipHeaderRecord(true).setIgnoreEmptyLines(false)
            .setAllowMissingColumnNames(false).setDuplicateHeaderMode(DuplicateHeaderMode.DISALLOW).setTrim(false).get().parse(new StringReader(csvText))) {
            require(csv.getHeaderNames().equals(List.of("id", "insight_title", "insight_description", "push_title", "push_text")), "CSV_HEADER_INVALID");
            for (var record : csv) {
                require(record.isConsistent(), "CSV_COLUMNS_INVALID"); Item item = canonical.get(record.get("id"));
                require(item != null && seen.add(item.id()), "CSV_SOURCE_ID_MISMATCH");
                NormalizedContent value = new NormalizedContent(record.get("push_title"), record.get("push_text"), record.get("insight_title"), record.get("insight_description"));
                require(value.equals(item.content()), "CSV_CONTENT_MISMATCH"); ordered.add(item);
            }
        }
        require(ordered.size() == canonical.size(), "CSV_COVERAGE_MISMATCH"); return ordered;
    }

    private void intents(Connection db, Source source, UUID dataset, UUID datasetEvent, List<Item> items) throws Exception {
        ObjectNode root = json(db, source); shape(root, "schemaVersion projectId programId runId goldenDatasetId evaluatorCode rowCount entries");
        require(dataset.equals(dataset(source, root)), "INTENT_SCOPE_MISMATCH");
        JsonNode entries = array(root, "entries"); require(entries.size() == items.size() && number(root, "rowCount") == items.size(), "INTENT_COUNT_MISMATCH");
        Map<String, Item> byKey = new HashMap<>(); items.forEach(item -> byKey.put(item.key(), item));
        UUID event = event(db, source, "SOURCE_INTENTS", dataset, without(root, "entries"));
        put(db, "intent_maps", fields("event_id", event, "dataset_event_id", datasetEvent));
        var values = new ArrayList<Map<String, Object>>(); var seen = new HashSet<UUID>();
        for (int i = 0; i < entries.size(); i++) {
            JsonNode entry = entries.get(i); shape(entry, "sourceId requestedIntent");
            Item item = byKey.get(text(entry, "sourceId")); require(item != null && seen.add(item.id()), "INTENT_SOURCE_MISMATCH");
            values.add(fields("event_id", event, "ordinal", i + 1, "source_item_id", item.id(), "requested_intent", text(entry, "requestedIntent")));
        }
        batch(db, "source_intents", event, values); receipt(db, source, event, "");
    }

    private void packet(Connection db, Source source, UUID datasetEvent, ObjectNode datasetRoot, List<Item> items, Set<UUID> covered) throws Exception {
        ObjectNode root = json(db, source);
        shape(root, "schemaVersion projectId programId runId goldenDatasetId evaluatorCode anchorEvaluatorVersionId expectedRevision packetOrdinal startOffset requestedRowCount rawCandidateCount acceptedRowCount rejectedRowCount acceptedOriginalOrdinals rejectedCollisionCounts attemptCount completedAt configurationSha256 intentPlanSha256 packetChainSha256 previousPacketChainSha256 rawResponseSha256 responseSha256 selectionPolicySha256 selectionPolicyVersion");
        UUID dataset = dataset(source, root);
        for (String name : List.of("runId", "goldenDatasetId", "evaluatorCode", "configurationSha256"))
            require(root.path(name).equals(datasetRoot.path(name)), "PACKET_BINDING_MISMATCH");
        String prefix = source.key().substring(0, source.key().length() - "metadata.json".length());
        Source rawSource = one(source, prefix + "adapter-response.json"), acceptedSource = one(source, prefix + "response.json");
        require(rawSource.hash().equals(text(root, "rawResponseSha256")) && acceptedSource.hash().equals(text(root, "responseSha256")), "PACKET_RESPONSE_HASH_MISMATCH");
        ObjectNode raw = json(db, rawSource), accepted = json(db, acceptedSource);
        shape(raw, "schemaVersion rows"); shape(accepted, "schemaVersion rows");
        JsonNode rawRows = array(raw, "rows"), acceptedRows = array(accepted, "rows"), ordinals = array(root, "acceptedOriginalOrdinals");
        int size = number(root, "acceptedRowCount"), offset = number(root, "startOffset");
        // Unrepresented rejected values must never be discarded. The retired source pool accepted every original row.
        require(number(root, "rejectedRowCount") == 0 && number(root, "rawCandidateCount") == size && rawRows.size() == size
            && acceptedRows.size() == size && ordinals.size() == size, "UNREPRESENTED_PACKET_VALUES");
        require(offset >= 0 && offset + size <= items.size(), "PACKET_RANGE_INVALID");
        // Final CSV ordering is independent of packet/startOffset ordering. Bind by exact content,
        // retaining both original and accepted ordinals; never reinterpret a packet offset as a source ordinal.
        Map<JsonNode, Item> byContent = new HashMap<>();
        for (Item item : items) require(byContent.put(contentJson(item.content()), item) == null, "CANONICAL_PACKET_SOURCE_AMBIGUOUS");
        int[] acceptedOrdinal = new int[size];
        for (int i = 0; i < size; i++) {
            require(ordinals.get(i).canConvertToInt(), "PACKET_ORDINAL_INVALID"); int original = ordinals.get(i).intValue();
            require(original >= 1 && original <= size && acceptedOrdinal[original - 1] == 0, "PACKET_ORDINAL_INVALID");
            acceptedOrdinal[original - 1] = i + 1;
        }
        UUID event = event(db, source, "SOURCE_PACKET", dataset, without(root, "acceptedOriginalOrdinals"));
        put(db, "source_packets", fields("event_id", event, "dataset_event_id", datasetEvent,
            "original_schema", raw.path("schemaVersion"), "accepted_schema", accepted.path("schemaVersion")));
        var values = new ArrayList<Map<String, Object>>();
        for (int i = 0; i < size; i++) {
            int selected = acceptedOrdinal[i]; Item item = byContent.get(rawRows.get(i));
            shape(rawRows.get(i), "push_title push_text insight_title insight_description");
            require(rawRows.get(i).equals(acceptedRows.get(selected - 1)), "PACKET_SELECTION_MISMATCH");
            // Exact JSON null/string shape is proved as well as the normalized content values.
            require(item != null && rawRows.get(i).equals(contentJson(item.content())), "PACKET_CANONICAL_CONTENT_MISMATCH");
            require(covered.add(item.id()), "DUPLICATE_PACKET_SOURCE");
            values.add(fields("event_id", event, "ordinal", i + 1, "accepted_ordinal", selected, "source_item_id", item.id()));
        }
        batch(db, "source_packet_members", event, values);
        receipt(db, source, event, ""); receipt(db, rawSource, event, "duplicate-canonical-source-values"); receipt(db, acceptedSource, event, "duplicate-canonical-source-values");
    }

    private void contract(Connection db, Source source) throws Exception {
        ObjectNode root = json(db, source); shape(root, "schemaVersion projectId programId profilePublicationId evaluators"); scope(source, root);
        UUID event = event(db, source, "GENERATION_CONTRACT", null, without(root, "evaluators"));
        JsonNode entries = array(root, "evaluators"); var rows = new ArrayList<Map<String, Object>>();
        for (int i = 0; i < entries.size(); i++) {
            JsonNode entry = entries.get(i);
            shape(entry, "aggregateRevision anchorEvaluatorVersionId contentDigest definition evaluatorCode evaluatorPlanId familyCode goldenDatasetId maximumTarget policy policyContentHash policyVersionId primaryMetric profileBinding profileBindingHash profileDecisionPolicy promptDigest requiredTarget riskMode taskType");
            UUID dataset = dataset(source, entry);
            rows.add(fields("event_id", event, "ordinal", i + 1, "golden_dataset_id", dataset,
                "definition", object(entry, "definition"), "policy", object(entry, "policy"), "profile_binding", object(entry, "profileBinding"),
                "decision_policy", object(entry, "profileDecisionPolicy"), "binding", without(entry, "definition policy profileBinding profileDecisionPolicy")));
        }
        batch(db, "contract_evaluators", event, rows); receipt(db, source, event, "");
    }

    private void authority(Connection db, Source source) throws Exception {
        ObjectNode root = json(db, source);
        shape(root, "schemaVersion projectId programId authorityModel containsInstructionPlaintext datasetCount datasets generatedAt immutableServerEvidence profileSetHash"); scope(source, root);
        UUID event = event(db, source, "AUTHORITY_SNAPSHOT", null, without(root, "datasets containsInstructionPlaintext"));
        JsonNode entries = array(root, "datasets"); require(entries.size() == number(root, "datasetCount"), "AUTHORITY_COUNT_MISMATCH");
        var rows = new ArrayList<Map<String, Object>>(); var roles = new ArrayList<Map<String, Object>>(); int roleOrdinal = 0;
        for (int i = 0; i < entries.size(); i++) {
            JsonNode entry = entries.get(i); shape(entry, "authorityManifestHash evaluatorCode goldenDatasetId profileSetHash roles"); UUID dataset = dataset(source, entry);
            rows.add(fields("event_id", event, "ordinal", i + 1, "golden_dataset_id", dataset, "binding", without(entry, "roles")));
            for (JsonNode role : array(entry, "roles")) {
                shape(role, "agentProfileHash instructionHash role");
                roles.add(fields("event_id", event, "ordinal", ++roleOrdinal, "dataset_ordinal", i + 1,
                    "role", text(role, "role"), "agent_profile_hash", text(role, "agentProfileHash"), "instruction_hash", text(role, "instructionHash")));
            }
        }
        batch(db, "authority_datasets", event, rows); batch(db, "authority_roles", event, roles); receipt(db, source, event, "containsInstructionPlaintext");
    }

    private void lineage(Connection db, Source source) throws Exception {
        ObjectNode root = json(db, source); shape(root, "schemaVersion projectId programId parents"); scope(source, root);
        UUID event = event(db, source, "SOURCE_LINEAGE", null, without(root, "parents"));
        JsonNode entries = array(root, "parents"); var rows = new ArrayList<Map<String, Object>>();
        for (int i = 0; i < entries.size(); i++) {
            JsonNode entry = entries.get(i); shape(entry, "artifactSha256 configurationSha256 evaluatorCode intentMapSha256 kind preserveAll workDirectory");
            UUID dataset = datasetByCode(source, text(entry, "evaluatorCode"));
            rows.add(fields("event_id", event, "ordinal", i + 1, "golden_dataset_id", dataset, "binding", without(entry, "workDirectory")));
        }
        batch(db, "source_parents", event, rows); receipt(db, source, event, "parents.workDirectory");
    }

    private void transfer(Connection db, Source source) throws Exception {
        ObjectNode root = json(db, source);
        shape(root, "schemaVersion projectId programId artifactCount byteCount checkpointSha256 entries modelCalls regeneratedInputs sourceFilesDeleted treeSha256 verifiedAt"); scope(source, root);
        UUID event = event(db, source, "TRANSFER_VERIFICATION", null, without(root, "entries"));
        JsonNode entries = array(root, "entries"); require(number(root, "artifactCount") == entries.size(), "TRANSFER_COUNT_MISMATCH");
        var rows = new ArrayList<Map<String, Object>>();
        for (int i = 0; i < entries.size(); i++) {
            JsonNode entry = entries.get(i); shape(entry, "key length sha256");
            rows.add(fields("event_id", event, "ordinal", i + 1, "source_key_sha256", hash(text(entry, "key")),
                "byte_count", entry.path("length").longValue(), "content_sha256", text(entry, "sha256")));
        }
        batch(db, "transfer_entries", event, rows); receipt(db, source, event, "entries.key-replaced-by-sha256");
    }

    private void validation(Connection db, Source source) throws Exception {
        ObjectNode root = json(db, source);
        shape(root, "schemaVersion projectId programId runId generatedAt generation redaction registry runtime sourceContract transport validation"); scope(source, root);
        UUID event = event(db, source, "SOURCE_VALIDATION", null, without(root, "generation redaction registry runtime sourceContract transport validation"));
        var rows = new ArrayList<Map<String, Object>>(); int ordinal = 0;
        for (String section : List.of("generation", "registry", "runtime", "sourceContract", "transport", "validation"))
            rows.add(fields("event_id", event, "ordinal", ++ordinal, "section", section, "facts", object(root, section)));
        batch(db, "validation_sections", event, rows); receipt(db, source, event, "redaction");
    }

    private void stageProgress(Connection db, Source source) throws Exception {
        ObjectNode root = json(db, source);
        shape(root, "schemaVersion projectId programId assuranceModel authorityModel datasetSummaryHash generatedAt mode redaction stageSummary"); scope(source, root);
        UUID event = event(db, source, "STAGE_PROGRESS", null, without(root, "stageSummary redaction"));
        var rows = new ArrayList<Map<String, Object>>(); int ordinal = 0;
        for (var entry : entries(object(root, "stageSummary"))) {
            shape(entry.getValue(), "completedCount evidenceHash reasonCode requiredCount status");
            rows.add(fields("event_id", event, "ordinal", ++ordinal, "stage", entry.getKey(), "facts", entry.getValue()));
        }
        batch(db, "stage_states", event, rows); receipt(db, source, event, "redaction");
    }

    private void transport(Connection db, Source source) throws Exception {
        ObjectNode root = json(db, source); shape(root, "schemaVersion entries");
        UUID event = event(db, source, "SOURCE_TRANSPORT", null, without(root, "entries"));
        JsonNode entries = array(root, "entries"); var rows = new ArrayList<Map<String, Object>>();
        for (int i = 0; i < entries.size(); i++) {
            JsonNode entry = entries.get(i); shape(entry, "artifactSha256 evaluatorCode expectedRevision filename goldenDatasetId sourceCreatedAt");
            UUID dataset = dataset(source, entry), sourceEvent = sourceDatasetEvents.get(dataset); require(sourceEvent != null, "TRANSPORT_DATASET_MISSING");
            try (var query = db.prepareStatement("SELECT e.header->>'artifactSha256' FROM " + P + "events e WHERE e.id=?")) {
                query.setObject(1, sourceEvent); try (var result = query.executeQuery()) {
                    require(result.next() && text(entry, "artifactSha256").equals(result.getString(1)), "TRANSPORT_HASH_MISMATCH");
                }
            }
            rows.add(fields("event_id", event, "ordinal", i + 1, "dataset_event_id", sourceEvent, "binding", without(entry, "filename")));
        }
        batch(db, "transport_bindings", event, rows); receipt(db, source, event, "entries.filename");
    }

    private void reference(Connection db, Source source) throws Exception {
        ObjectNode root = json(db, source); shape(root, "contentDigest description displayName entries id projectId publishedAt publishedBy status type version");
        require(text(root, "projectId").equals(source.project().toString()), "REFERENCE_SCOPE_MISMATCH"); UUID version = UUID.fromString(text(root, "id"));
        try (var query = db.prepareStatement("""
            SELECT dictionary_type,version,content_digest,entries_payload,entries_plaintext_sha256,entries_plaintext_bytes
            FROM push_project_dictionary_versions WHERE id=? AND project_id=?
            """)) {
            query.setObject(1, version); query.setObject(2, source.project()); try (var rows = query.executeQuery()) {
                require(rows.next(), "CANONICAL_REFERENCE_MISSING");
                require(text(root, "type").equals(rows.getString(1)) && number(root, "version") == rows.getInt(2)
                    && text(root, "contentDigest").equals(rows.getString(3)), "CANONICAL_REFERENCE_BINDING_MISMATCH");
                byte[] payload = rows.getBytes(4); require(payload != null && payload.length >= 73, "REFERENCE_PLAINTEXT_REQUIRED");
                var buffer = ByteBuffer.wrap(payload); byte[] magic = new byte[5], binding = new byte[32], digest = new byte[32];
                buffer.get(magic).get(binding).get(digest); int length = buffer.getInt();
                require(Arrays.equals(magic, new byte[]{'P','Q','D','A',2}) && length == buffer.remaining() && length == rows.getLong(6), "REFERENCE_PLAINTEXT_REQUIRED");
                String aad = "push-project-dictionary-artifact-v1|" + source.project() + "|" + rows.getString(1) + "|VERSION|" + version + "|" + rows.getInt(2) + "|" + rows.getString(3);
                byte[] value = new byte[length]; buffer.get(value);
                require(hash(aad).equals(HexFormat.of().formatHex(binding)) && hash(value).equals(HexFormat.of().formatHex(digest))
                    && hash(value).equals(rows.getString(5)), "REFERENCE_HASH_MISMATCH");
                require(array(root, "entries").equals(JSON.readTree(value)), "REFERENCE_VALUES_MISMATCH");
            }
        }
        UUID event = event(db, source, "REFERENCE_VERSION", null, without(root, "entries"));
        put(db, "reference_versions", fields("event_id", event, "dictionary_version_id", version, "entry_count", root.path("entries").size()));
        require(referenceEvents.put(version, event) == null, "REFERENCE_VERSION_AMBIGUOUS");
        receipt(db, source, event, "duplicate-canonical-reference-entries");
    }

    private void referenceSet(Connection db, Source source) throws Exception {
        ObjectNode root = json(db, source);
        shape(root, "schemaVersion projectId profilePublicationId containsReferencePlaintext exportedAt publicationExecutionPlanDigest referenceCount references");
        require(text(root, "projectId").equals(source.project().toString()), "REFERENCE_SCOPE_MISMATCH");
        UUID event = event(db, source, "REFERENCE_SET", null, without(root, "references containsReferencePlaintext"));
        JsonNode entries = array(root, "references"); require(entries.size() == number(root, "referenceCount"), "REFERENCE_COUNT_MISMATCH");
        var rows = new ArrayList<Map<String, Object>>();
        for (int i = 0; i < entries.size(); i++) {
            JsonNode entry = entries.get(i); shape(entry, "artifactSha256 contentDigest entryCount filename type versionId");
            UUID version = UUID.fromString(text(entry, "versionId")), capture = referenceEvents.get(version); require(capture != null, "REFERENCE_CAPTURE_MISSING");
            Source reference = one(source, "references/" + text(entry, "type") + "--" + version + ".json");
            require(reference.hash().equals(text(entry, "artifactSha256")), "REFERENCE_SET_HASH_MISMATCH");
            ObjectNode definition = json(db, reference);
            require(text(entry, "contentDigest").equals(text(definition, "contentDigest")) && number(entry, "entryCount") == array(definition, "entries").size(), "REFERENCE_SET_BINDING_MISMATCH");
            rows.add(fields("event_id", event, "ordinal", i + 1, "reference_event_id", capture, "binding", without(entry, "filename")));
        }
        batch(db, "reference_bindings", event, rows); receipt(db, source, event, "references.filename containsReferencePlaintext");
    }

    private UUID event(Connection db, Source source, String kind, UUID dataset, ObjectNode header) throws Exception {
        require(KINDS.contains(kind), "EVENT_KIND_INVALID"); UUID id = id(source, kind);
        put(db, "events", fields("id", id, "project_id", source.project(), "program_id", source.program(),
            "golden_dataset_id", dataset, "kind", kind, "source_revision", source.revision(), "recorded_at", source.createdAt(), "header", header));
        return id;
    }
    private void receipt(Connection db, Source source, UUID event, String discarded) throws Exception {
        require(processed.add(source), "DUPLICATE_RECEIPT");
        var dropped = JSON.createArrayNode(); if (!discarded.isBlank()) for (String field : discarded.split(" ")) dropped.add(field);
        put(db, "receipts", fields("event_id", event, "project_id", source.project(), "program_id", source.program(),
            "source_key_sha256", hash(source.key()), "source_revision", source.revision(), "source_payload_sha256", source.hash(),
            "source_byte_count", source.bytes(), "source_created_at", source.createdAt(), "pipeline_run_id", source.run(), "discarded_metadata", dropped));
    }
    private Source one(Source owner, String path) throws SQLException {
        List<Source> values = index.get(key(owner.project(), owner.program(), path));
        require(values != null && values.size() == 1, "RELATED_SOURCE_MISSING_OR_AMBIGUOUS"); return values.getFirst();
    }
    private byte[] bytes(Connection db, Source source) throws Exception {
        try (var read = db.prepareStatement("SELECT payload FROM push_quality_golden_operator_artifact_versions WHERE project_id=? AND program_id=? AND artifact_key=? AND revision=?")) {
            read.setObject(1, source.project()); read.setObject(2, source.program()); read.setString(3, source.key()); read.setLong(4, source.revision());
            try (var result = read.executeQuery()) {
                require(result.next(), "SOURCE_MISSING"); byte[] value = result.getBytes(1);
                require(value.length == source.bytes() && hash(value).equals(source.hash()), "SOURCE_HASH_MISMATCH"); return value;
            }
        }
    }
    private ObjectNode json(Connection db, Source source) throws Exception {
        JsonNode node = JSON.readTree(bytes(db, source)); require(node.isObject(), "ROOT_OBJECT_REQUIRED"); return (ObjectNode) node;
    }
    private UUID dataset(Source source, JsonNode root) throws Exception {
        UUID id = UUID.fromString(text(root, "goldenDatasetId")); Scope scope = scopes.get(id);
        require(scope != null && scope.project().equals(source.project()) && scope.program().equals(source.program())
            && scope.code().equals(text(root, "evaluatorCode")), "DATASET_SCOPE_MISMATCH");
        if (root.has("projectId") || root.has("programId")) scope(source, root); return id;
    }
    private UUID datasetByCode(Source source, String code) throws SQLException {
        List<UUID> matches = scopes.entrySet().stream().filter(e -> e.getValue().project().equals(source.project())
            && e.getValue().program().equals(source.program()) && e.getValue().code().equals(code)).map(Map.Entry::getKey).toList();
        require(matches.size() == 1, "DATASET_CODE_AMBIGUOUS"); return matches.getFirst();
    }
    private static void scope(Source source, JsonNode root) throws SQLException {
        require(text(root, "projectId").equals(source.project().toString()) && text(root, "programId").equals(source.program().toString()), "SCOPE_MISMATCH");
    }
    private static ObjectNode contentJson(NormalizedContent content) {
        var value = JSON.createObjectNode().put("push_title", content.title()).put("push_text", content.description());
        value.put("insight_title", content.insightTitle()); value.put("insight_description", content.insightDescription()); return value;
    }
    private static void shape(JsonNode node, String allowed) throws SQLException {
        require(node.isObject(), "OBJECT_REQUIRED"); var fields = new HashSet<String>(); node.fieldNames().forEachRemaining(fields::add);
        require(keys(allowed).containsAll(fields), "UNSUPPORTED_FIELD");
    }
    private static ObjectNode without(JsonNode node, String excluded) {
        var result = JSON.createObjectNode(); Set<String> omitted = keys(excluded);
        for (var field : entries(node)) if (!omitted.contains(field.getKey())) result.set(field.getKey(), field.getValue()); return result;
    }
    private static Iterable<Map.Entry<String, JsonNode>> entries(JsonNode node) { return node::fields; }
    private static ObjectNode object(JsonNode node, String name) throws SQLException { require(node.path(name).isObject(), "OBJECT_REQUIRED"); return (ObjectNode) node.path(name); }
    private static JsonNode array(JsonNode node, String name) throws SQLException { require(node.path(name).isArray(), "ARRAY_REQUIRED"); return node.path(name); }
    private static String text(JsonNode node, String name) throws SQLException { require(node.path(name).isTextual(), "TEXT_REQUIRED"); return node.path(name).textValue(); }
    private static int number(JsonNode node, String name) throws SQLException { require(node.path(name).isIntegralNumber() && node.path(name).canConvertToInt(), "INTEGER_REQUIRED"); return node.path(name).intValue(); }
    private static Set<String> keys(String value) { return value.isBlank() ? Set.of() : Set.of(value.split(" ")); }
    private static String key(UUID project, UUID program, String name) { return project + ":" + program + ":" + name; }
    private static String utf8(byte[] value) throws Exception { return StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT).onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(value)).toString(); }
    private static String hash(String value) throws Exception { return hash(value.getBytes(StandardCharsets.UTF_8)); }
    private static String hash(byte[] value) throws Exception { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value)); }
    private static UUID id(Source source, String kind) { return UUID.nameUUIDFromBytes(("golden-provenance-v1:" + key(source.project(), source.program(), source.key()) + ":" + source.revision() + ":" + source.hash() + ":" + kind).getBytes(StandardCharsets.UTF_8)); }
    private static long count(Connection db, String query) throws Exception { try (var sql = db.createStatement(); var rows = sql.executeQuery(query)) { rows.next(); return rows.getLong(1); } }
    private static SQLException invalid(String code) { return new SQLException("GOLDEN_SOURCE_V854_" + code, "23514"); }
    private static void require(boolean valid, String code) throws SQLException { if (!valid) throw invalid(code); }
    private record Source(UUID project, UUID program, String key, long revision, String hash, long bytes, OffsetDateTime createdAt, UUID run) { }
    private record Scope(UUID project, UUID program, String code) { }
    private record Item(UUID id, String key, NormalizedContent content) { }

    private static Map<String, Object> fields(Object... pairs) {
        var values = new LinkedHashMap<String, Object>(); for (int i = 0; i < pairs.length; i += 2) values.put((String) pairs[i], pairs[i + 1]); return values;
    }
    private static String insert(String table, Map<String, Object> values) {
        return "INSERT INTO " + P + table + "(" + String.join(",", values.keySet()) + ") VALUES ("
            + String.join(",", values.values().stream().map(v -> v instanceof JsonNode ? "?::jsonb" : "?").toList()) + ")";
    }
    private static void bind(java.sql.PreparedStatement sql, Map<String, Object> values) throws Exception {
        int i = 0; for (Object value : values.values()) {
            if (value instanceof JsonNode json) sql.setString(++i, json.toString());
            else if (value instanceof OffsetDateTime time) sql.setObject(++i, time.truncatedTo(ChronoUnit.MICROS));
            else sql.setObject(++i, value);
        }
    }
    private static void parity(Map<String, Object> expected, JsonNode actual) throws Exception {
        for (var entry : expected.entrySet()) {
            Object value = entry.getValue(); JsonNode found = actual.path(entry.getKey());
            if (value instanceof OffsetDateTime time) require(OffsetDateTime.parse(found.asText()).toInstant().equals(time.truncatedTo(ChronoUnit.MICROS).toInstant()), "TIME_PARITY_FAILED");
            else {
                JsonNode normalized = JSON.readTree(JSON.writeValueAsBytes(value));
                require(normalized.equals(found), "ROW_PARITY_FAILED");
            }
        }
    }
    private static void put(Connection db, String table, Map<String, Object> values) throws Exception {
        try (var sql = db.prepareStatement(insert(table, values) + " RETURNING to_jsonb(" + P + table + ")::text")) {
            bind(sql, values); try (var result = sql.executeQuery()) { require(result.next(), "ROW_MISSING"); parity(values, JSON.readTree(result.getString(1))); }
        }
    }
    private static void batch(Connection db, String table, UUID event, List<Map<String, Object>> values) throws Exception {
        if (!values.isEmpty()) try (var sql = db.prepareStatement(insert(table, values.getFirst()))) {
            for (int i = 0; i < values.size(); i++) { bind(sql, values.get(i)); sql.addBatch(); if ((i + 1) % 500 == 0) sql.executeBatch(); }
            if (values.size() % 500 != 0) sql.executeBatch();
        }
        try (var read = db.prepareStatement("SELECT to_jsonb(r)::text FROM " + P + table + " r WHERE event_id=? ORDER BY ordinal")) {
            read.setObject(1, event); try (var rows = read.executeQuery()) {
                for (Map<String, Object> value : values) { require(rows.next(), "CHILD_ROW_MISSING"); parity(value, JSON.readTree(rows.getString(1))); }
                require(!rows.next(), "CHILD_COUNT_MISMATCH");
            }
        }
    }

    private static final String SCHEMA = """
        CREATE TABLE push_quality_golden_provenance_events(
            id UUID PRIMARY KEY, project_id UUID NOT NULL, program_id UUID NOT NULL,
            golden_dataset_id UUID REFERENCES push_quality_golden_datasets(id) ON DELETE RESTRICT,
            kind TEXT NOT NULL CHECK(kind IN ('SOURCE_CAMPAIGN','SOURCE_DATASET','SOURCE_INTENTS','SOURCE_PACKET',
                'GENERATION_CONTRACT','AUTHORITY_SNAPSHOT','SOURCE_LINEAGE','TRANSFER_VERIFICATION','SOURCE_VALIDATION',
                'STAGE_PROGRESS','SOURCE_TRANSPORT','REFERENCE_SET','REFERENCE_VERSION')),
            source_revision BIGINT NOT NULL CHECK(source_revision>0),recorded_at TIMESTAMPTZ NOT NULL,
            header JSONB NOT NULL CHECK(jsonb_typeof(header)='object'),
            FOREIGN KEY(program_id,project_id) REFERENCES push_quality_golden_programs(id,project_id) ON DELETE RESTRICT);
        CREATE INDEX ix_golden_provenance_program ON push_quality_golden_provenance_events(project_id,program_id,kind,recorded_at);
        CREATE INDEX ix_golden_provenance_dataset ON push_quality_golden_provenance_events(project_id,golden_dataset_id,recorded_at);
        CREATE TABLE push_quality_golden_provenance_source_configurations(
            event_id UUID PRIMARY KEY REFERENCES push_quality_golden_provenance_events(id),parameters JSONB NOT NULL CHECK(jsonb_typeof(parameters)='object'));
        CREATE TABLE push_quality_golden_provenance_configuration_inputs(
            event_id UUID NOT NULL REFERENCES push_quality_golden_provenance_events(id),ordinal INT NOT NULL CHECK(ordinal>0),
            argument_index INT NOT NULL CHECK(argument_index>=0),content_sha256 CHAR(64) NOT NULL CHECK(content_sha256 ~ '^[0-9a-f]{64}$'),PRIMARY KEY(event_id,ordinal));
        CREATE TABLE push_quality_golden_provenance_source_datasets(
            event_id UUID PRIMARY KEY REFERENCES push_quality_golden_provenance_events(id),
            campaign_event_id UUID NOT NULL REFERENCES push_quality_golden_provenance_events(id),
            import_id UUID NOT NULL REFERENCES push_quality_golden_dataset_imports(id));
        CREATE TABLE push_quality_golden_provenance_intent_maps(
            event_id UUID PRIMARY KEY REFERENCES push_quality_golden_provenance_events(id),
            dataset_event_id UUID NOT NULL REFERENCES push_quality_golden_provenance_source_datasets(event_id));
        CREATE TABLE push_quality_golden_provenance_source_intents(
            event_id UUID NOT NULL REFERENCES push_quality_golden_provenance_intent_maps(event_id),ordinal INT NOT NULL CHECK(ordinal>0),
            source_item_id UUID NOT NULL REFERENCES push_quality_golden_dataset_source_items(id),requested_intent TEXT NOT NULL,
            PRIMARY KEY(event_id,ordinal),UNIQUE(event_id,source_item_id));
        CREATE TABLE push_quality_golden_provenance_source_packets(
            event_id UUID PRIMARY KEY REFERENCES push_quality_golden_provenance_events(id),
            dataset_event_id UUID NOT NULL REFERENCES push_quality_golden_provenance_source_datasets(event_id),
            original_schema JSONB NOT NULL,accepted_schema JSONB NOT NULL);
        CREATE TABLE push_quality_golden_provenance_source_packet_members(
            event_id UUID NOT NULL REFERENCES push_quality_golden_provenance_source_packets(event_id),ordinal INT NOT NULL CHECK(ordinal>0),
            source_item_id UUID NOT NULL REFERENCES push_quality_golden_dataset_source_items(id),accepted_ordinal INT NOT NULL CHECK(accepted_ordinal>0),
            PRIMARY KEY(event_id,ordinal),UNIQUE(event_id,accepted_ordinal),UNIQUE(event_id,source_item_id));
        CREATE TABLE push_quality_golden_provenance_contract_evaluators(
            event_id UUID NOT NULL REFERENCES push_quality_golden_provenance_events(id),ordinal INT NOT NULL CHECK(ordinal>0),
            golden_dataset_id UUID NOT NULL REFERENCES push_quality_golden_datasets(id),definition JSONB NOT NULL,policy JSONB NOT NULL,
            profile_binding JSONB NOT NULL,decision_policy JSONB NOT NULL,binding JSONB NOT NULL,PRIMARY KEY(event_id,ordinal),UNIQUE(event_id,golden_dataset_id));
        CREATE TABLE push_quality_golden_provenance_authority_datasets(
            event_id UUID NOT NULL REFERENCES push_quality_golden_provenance_events(id),ordinal INT NOT NULL CHECK(ordinal>0),
            golden_dataset_id UUID NOT NULL REFERENCES push_quality_golden_datasets(id),binding JSONB NOT NULL,PRIMARY KEY(event_id,ordinal),UNIQUE(event_id,golden_dataset_id));
        CREATE TABLE push_quality_golden_provenance_authority_roles(
            event_id UUID NOT NULL,ordinal INT NOT NULL CHECK(ordinal>0),dataset_ordinal INT NOT NULL,role TEXT NOT NULL,
            agent_profile_hash CHAR(64) NOT NULL,instruction_hash CHAR(64) NOT NULL,PRIMARY KEY(event_id,ordinal),UNIQUE(event_id,dataset_ordinal,role),
            FOREIGN KEY(event_id,dataset_ordinal) REFERENCES push_quality_golden_provenance_authority_datasets(event_id,ordinal));
        CREATE TABLE push_quality_golden_provenance_source_parents(
            event_id UUID NOT NULL REFERENCES push_quality_golden_provenance_events(id),ordinal INT NOT NULL CHECK(ordinal>0),
            golden_dataset_id UUID NOT NULL REFERENCES push_quality_golden_datasets(id),binding JSONB NOT NULL,PRIMARY KEY(event_id,ordinal));
        CREATE TABLE push_quality_golden_provenance_transfer_entries(
            event_id UUID NOT NULL REFERENCES push_quality_golden_provenance_events(id),ordinal INT NOT NULL CHECK(ordinal>0),
            source_key_sha256 CHAR(64) NOT NULL CHECK(source_key_sha256 ~ '^[0-9a-f]{64}$'),byte_count BIGINT NOT NULL CHECK(byte_count>=0),
            content_sha256 CHAR(64) NOT NULL CHECK(content_sha256 ~ '^[0-9a-f]{64}$'),PRIMARY KEY(event_id,ordinal),UNIQUE(event_id,source_key_sha256));
        CREATE TABLE push_quality_golden_provenance_validation_sections(
            event_id UUID NOT NULL REFERENCES push_quality_golden_provenance_events(id),ordinal INT NOT NULL CHECK(ordinal>0),
            section TEXT NOT NULL CHECK(section IN ('generation','registry','runtime','sourceContract','transport','validation')),
            facts JSONB NOT NULL,PRIMARY KEY(event_id,ordinal),UNIQUE(event_id,section));
        CREATE TABLE push_quality_golden_provenance_stage_states(
            event_id UUID NOT NULL REFERENCES push_quality_golden_provenance_events(id),ordinal INT NOT NULL CHECK(ordinal>0),
            stage TEXT NOT NULL CHECK(stage ~ '^[A-Z_]+$'),facts JSONB NOT NULL,PRIMARY KEY(event_id,ordinal),UNIQUE(event_id,stage));
        CREATE TABLE push_quality_golden_provenance_transport_bindings(
            event_id UUID NOT NULL REFERENCES push_quality_golden_provenance_events(id),ordinal INT NOT NULL CHECK(ordinal>0),
            dataset_event_id UUID NOT NULL REFERENCES push_quality_golden_provenance_source_datasets(event_id),binding JSONB NOT NULL,
            PRIMARY KEY(event_id,ordinal),UNIQUE(event_id,dataset_event_id));
        CREATE TABLE push_quality_golden_provenance_reference_versions(
            event_id UUID PRIMARY KEY REFERENCES push_quality_golden_provenance_events(id),
            dictionary_version_id UUID NOT NULL REFERENCES push_project_dictionary_versions(id),entry_count INT NOT NULL CHECK(entry_count>=0));
        CREATE TABLE push_quality_golden_provenance_reference_bindings(
            event_id UUID NOT NULL REFERENCES push_quality_golden_provenance_events(id),ordinal INT NOT NULL CHECK(ordinal>0),
            reference_event_id UUID NOT NULL REFERENCES push_quality_golden_provenance_reference_versions(event_id),binding JSONB NOT NULL,
            PRIMARY KEY(event_id,ordinal),UNIQUE(event_id,reference_event_id));
        CREATE TABLE push_quality_golden_provenance_receipts(
            event_id UUID NOT NULL REFERENCES push_quality_golden_provenance_events(id),project_id UUID NOT NULL,program_id UUID NOT NULL,
            source_key_sha256 CHAR(64) NOT NULL CHECK(source_key_sha256 ~ '^[0-9a-f]{64}$'),source_revision BIGINT NOT NULL CHECK(source_revision>0),
            source_payload_sha256 CHAR(64) NOT NULL CHECK(source_payload_sha256 ~ '^[0-9a-f]{64}$'),source_byte_count BIGINT NOT NULL CHECK(source_byte_count>=0),
            source_created_at TIMESTAMPTZ NOT NULL,pipeline_run_id UUID REFERENCES push_quality_golden_pipeline_runs(id),
            discarded_metadata JSONB NOT NULL CHECK(jsonb_typeof(discarded_metadata)='array'),normalized_at TIMESTAMPTZ NOT NULL DEFAULT clock_timestamp(),
            PRIMARY KEY(project_id,program_id,source_key_sha256,source_revision));
        COMMENT ON TABLE push_quality_golden_provenance_events IS
            'Immutable historical domain evidence only. No execution, filesystem keys, opaque artifact payload, or quality approval.';
        COMMENT ON TABLE push_quality_golden_provenance_source_intents IS
            'Recorded generation intent, not an oracle label or a passed quality gate.';
        """;
    private static final String GUARDS = """
        CREATE FUNCTION immutable_golden_provenance_v854() RETURNS TRIGGER LANGUAGE plpgsql AS $$
        BEGIN RAISE EXCEPTION 'Recorded Golden provenance is immutable' USING ERRCODE='23514'; END $$;
        DO $$ DECLARE relation TEXT; protected_role TEXT; BEGIN
            FOR relation IN SELECT tablename FROM pg_tables WHERE schemaname='public' AND tablename LIKE 'push_quality_golden_provenance_%' LOOP
                EXECUTE format('CREATE TRIGGER immutable_provenance BEFORE UPDATE OR DELETE ON %I FOR EACH ROW EXECUTE FUNCTION immutable_golden_provenance_v854()',relation);
                EXECUTE format('CREATE TRIGGER no_truncate_provenance BEFORE TRUNCATE ON %I FOR EACH STATEMENT EXECUTE FUNCTION immutable_golden_provenance_v854()',relation);
                EXECUTE format('REVOKE ALL ON %I FROM PUBLIC',relation);
                FOREACH protected_role IN ARRAY ARRAY['qa_runtime','qa_audit_query','qa_audit_retention','qa_audit_retention_operator'] LOOP
                    IF EXISTS(SELECT 1 FROM pg_roles WHERE rolname=protected_role) THEN EXECUTE format('REVOKE ALL ON %I FROM %I',relation,protected_role); END IF;
                END LOOP;
                IF EXISTS(SELECT 1 FROM pg_roles WHERE rolname='qa_runtime') THEN EXECUTE format('GRANT SELECT ON %I TO qa_runtime',relation); END IF;
            END LOOP;
        END $$;
        """;
}
