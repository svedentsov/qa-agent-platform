package com.svedentsov.qa.orchestration.retirement;

import com.svedentsov.qa.orchestration.config.OrchestrationFeatureFlagLifecycle;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Set;

import static com.svedentsov.qa.orchestration.retirement.Orch604RetirementContracts.*;

/** Reviewed inventory of everything ORCH-604 may eventually retire. It performs no deletion. */
public final class Orch604RetirementInventory {

    public static final String VERSION = "orch-604-preparation-v1";
    public static final String LEGACY_SOURCE_BACKFILL_SCOPE = "legacy-source-registry-v1";
    public static final Set<String> REQUIRED_SCAN_ROOTS = Set.of(
        "src/main/java", "src/test/java", "src/main/resources");
    private static final String SOURCE_OWNER = "source-ingestion";
    private static final Instant CREATED_AT = Instant.parse("2026-07-12T00:00:00Z");
    private static final RetirementCatalog CURRENT = build();

    private Orch604RetirementInventory() {
    }

    public static RetirementCatalog current() {
        return CURRENT;
    }

    private static RetirementCatalog build() {
        List<RetirementAsset> assets = new ArrayList<>();
        OrchestrationFeatureFlagLifecycle.catalog().values().stream()
            .sorted(Comparator.comparing(OrchestrationFeatureFlagLifecycle.Flag::key))
            .map(Orch604RetirementInventory::flag)
            .forEach(assets::add);

        addSchemas(assets);
        addLegacyHelpers(assets);
        addBackfillItems(assets);
        assets.sort(Comparator.comparing(RetirementAsset::id));

        Orch604RetirementHashing hashing = new Orch604RetirementHashing();
        String hash = hashing.catalogManifest(
            VERSION, CatalogCompleteness.COMPLETE, Set.of(), REQUIRED_SCAN_ROOTS, assets);
        return new RetirementCatalog(
            VERSION, hash, CatalogCompleteness.COMPLETE, Set.of(),
            REQUIRED_SCAN_ROOTS, assets, CREATED_AT);
    }

    private static RetirementAsset flag(OrchestrationFeatureFlagLifecycle.Flag flag) {
        return new RetirementAsset(
            "flag." + flag.key(),
            AssetKind.FEATURE_FLAG,
            flag.propertyPath(),
            flag.owner(),
            flag.replacement(),
            flag.exitCondition(),
            Set.of(flag.sourcePath()),
            Set.of(flag.key(), flag.propertyPath()),
            Set.of(),
            flag.backfillProofRequired() ? LEGACY_SOURCE_BACKFILL_SCOPE : "");
    }

    private static void addSchemas(List<RetirementAsset> assets) {
        assets.add(schema(
            "schema.file-metadata",
            "file_metadata",
            "agent_sources + agent_source_versions",
            "Remove only after every stable file id is present in the canonical registry",
            Set.of(
                "src/main/resources/db/migration/V28__Create_File_Metadata_Table.sql",
                "src/main/java/com/svedentsov/qa/orchestration/runtime/source/ingestion/backfill/"
                    + "DatabaseLegacySourceBackfillPersistence.java"),
            Set.of("file_metadata"),
            Set.of("public.file_metadata")));
        assets.add(schema(
            "schema.knowledge-pages-source-file",
            "knowledge_pages.source_file_id",
            "agent_source_legacy_origins canonical/derived relationship",
            "Remove the compatibility column only after page and attachment reconciliation is verified",
            Set.of(
                "src/main/resources/db/migration/V150__Link_knowledge_pages_to_imported_files.sql",
                "src/main/java/com/svedentsov/qa/orchestration/runtime/source/ingestion/backfill/"
                    + "DatabaseLegacySourceBackfillPersistence.java"),
            Set.of("source_file_id", "knowledge_pages"),
            Set.of("public.knowledge_pages.source_file_id")));
        assets.add(schema(
            "schema.agent-source-legacy-origins",
            "agent_source_legacy_origins",
            "Canonical source ids and durable provenance retained by the source registry",
            "Remove the bridge only after all legacy readers and rollback paths are closed",
            Set.of(
                "src/main/resources/db/migration/V323__Create_agent_source_legacy_origin_lineage.sql",
                "src/main/java/com/svedentsov/qa/orchestration/runtime/source/SourceRegistryRepository.java"),
            Set.of("agent_source_legacy_origins"),
            Set.of("public.agent_source_legacy_origins")));
        assets.add(schema(
            "schema.agent-source-legacy-version-lineage",
            "agent_source_legacy_version_lineage",
            "Canonical source-version provenance receipt",
            "Retain or replace with audited canonical provenance before bridge retirement",
            Set.of(
                "src/main/resources/db/migration/V323__Create_agent_source_legacy_origin_lineage.sql",
                "src/main/java/com/svedentsov/qa/orchestration/runtime/source/SourceRegistryRepository.java"),
            Set.of("agent_source_legacy_version_lineage"),
            Set.of("public.agent_source_legacy_version_lineage")));
        assets.add(schema(
            "schema.agent-source-backfill-runs",
            "agent_source_backfill_runs",
            "Immutable ORCH-604 migration receipt",
            "Archive only after the approved evidence-retention period; never drop as part of preparation",
            Set.of(
                "src/main/resources/db/migration/V322__Create_agent_source_ingestion_outbox.sql",
                "src/main/java/com/svedentsov/qa/orchestration/runtime/source/ingestion/"
                    + "DatabaseSourceIngestionRepository.java"),
            Set.of("agent_source_backfill_runs"),
            Set.of("public.agent_source_backfill_runs")));
    }

    private static RetirementAsset schema(
        String id,
        String symbol,
        String replacement,
        String exit,
        Set<String> paths,
        Set<String> tokens,
        Set<String> schemaObjects
    ) {
        return new RetirementAsset(
            id, AssetKind.LEGACY_SCHEMA, symbol, SOURCE_OWNER, replacement, exit,
            paths, tokens, schemaObjects, LEGACY_SOURCE_BACKFILL_SCOPE);
    }

    private static void addLegacyHelpers(List<RetirementAsset> assets) {
        assets.add(helper(
            "helper.file-source-identity", "FileSourceIdentity",
            "Persisted canonical source id",
            "Remove deterministic legacy id calculation after all origins are materialized",
            "src/main/java/com/svedentsov/qa/orchestration/runtime/source/ingestion/FileSourceIdentity.java"));
        assets.add(helper(
            "helper.accepted-turn-legacy-context", "AcceptedTurnSourceContext legacy ids",
            "Canonical AssistantSourceHandle collection",
            "Remove compatibility ids after all callers use canonical handles",
            "src/main/java/com/svedentsov/qa/orchestration/runtime/source/AcceptedTurnSourceContext.java"));
        assets.add(helper(
            "helper.accepted-turn-legacy-binding", "AcceptedTurnSourceBindingService.findLegacyOrigin",
            "Canonical source-handle binding",
            "Remove legacy origin fallback after zero references and verified migration",
            "src/main/java/com/svedentsov/qa/orchestration/runtime/source/AcceptedTurnSourceBindingService.java"));
        assets.add(helper(
            "helper.source-file-legacy-status", "SourceFileStatusService.findLegacyOrigin",
            "Canonical source status lookup",
            "Remove legacy file-id fallback after verified migration",
            "src/main/java/com/svedentsov/qa/orchestration/runtime/source/SourceFileStatusService.java"));
        assets.add(helper(
            "helper.source-registry-legacy-reader", "SourceRegistryRepository legacy origin readers",
            "Canonical source and version queries",
            "Remove compatibility SQL after all legacy callers and rollback paths close",
            "src/main/java/com/svedentsov/qa/orchestration/runtime/source/SourceRegistryRepository.java"));
        assets.add(helper(
            "helper.file-source-dual-write", "DatabaseFileSourceUploadWriter legacy-origin dual write",
            "Canonical file source upload writer",
            "Stop dual write only after backfill, compatibility and rollback closure",
            "src/main/java/com/svedentsov/qa/orchestration/runtime/source/ingestion/upload/"
                + "DatabaseFileSourceUploadWriter.java"));
        assets.add(new RetirementAsset(
            "helper.legacy-backfill-checkpoint-codec",
            AssetKind.LEGACY_HELPER,
            "Duplicated legacy backfill checkpoint JSON mapping",
            SOURCE_OWNER,
            "Single typed SourceBackfillCheckpoint codec",
            "Replace both ad-hoc readers/writers before retiring the migration program",
            Set.of(
                "src/main/java/com/svedentsov/qa/orchestration/runtime/source/ingestion/backfill/"
                    + "LegacySourceBackfillCoordinator.java",
                "src/main/java/com/svedentsov/qa/orchestration/runtime/source/ingestion/backfill/"
                    + "LegacySourceBackfillOperationsService.java"),
            Set.of("checkpointJson", "lastFileId"),
            Set.of(),
            LEGACY_SOURCE_BACKFILL_SCOPE));
    }

    private static RetirementAsset helper(
        String id,
        String symbol,
        String replacement,
        String exit,
        String path
    ) {
        String simple = path.substring(path.lastIndexOf('/') + 1).replace(".java", "");
        Set<String> tokens = simple.equals(symbol) ? Set.of(simple) : Set.of(simple, symbol);
        return new RetirementAsset(
            id, AssetKind.LEGACY_HELPER, symbol, SOURCE_OWNER, replacement, exit,
            Set.of(path), tokens, Set.of(), LEGACY_SOURCE_BACKFILL_SCOPE);
    }

    private static void addBackfillItems(List<RetirementAsset> assets) {
        addBackfill(assets, "LegacySourceBackfillDiagnostics",
            "Read-only canonical migration receipt");
        addBackfill(assets, "LegacySourceBackfillExecution",
            "Approved one-shot migration command receipt");
        addBackfill(assets, "LegacySourceBackfillOperations",
            "No runtime backfill operation after closure");
        addBackfill(assets, "LegacySourceBackfillQueueStats",
            "Canonical ingestion queue diagnostics");
        addBackfill(assets, "LegacySourceBackfillSettings",
            "No legacy backfill settings after closure");
        addBackfill(assets, "SourceBackfillCounters",
            "Archived immutable migration count proof");
        addBackfill(assets, "SourceBackfillRun",
            "Archived immutable migration run proof");
        addBackfill(assets, "SourceBackfillService",
            "No legacy migration service after closure");
        addBackfill(assets, "SourceBackfillStatus",
            "Archived immutable migration status");

        addBackfillImplementation(assets, "DatabaseLegacySourceBackfillPersistence",
            "Canonical source ingestion repositories");
        addBackfillImplementation(assets, "LegacyAttachmentBindingReconciler",
            "Canonical accepted-turn source bindings");
        addBackfillImplementation(assets, "LegacyFileBackfillOutcome",
            "Immutable migration receipt");
        addBackfillImplementation(assets, "LegacyFileRecord",
            "Canonical source record");
        addBackfillImplementation(assets, "LegacyKnowledgePageRecord",
            "Canonical source-origin link");
        addBackfillImplementation(assets, "LegacyOriginSnapshot",
            "Canonical source provenance snapshot");
        addBackfillImplementation(assets, "LegacyOriginState",
            "Canonical source lifecycle status");
        addBackfillImplementation(assets, "LegacyRawArtifact",
            "Canonical source version payload");
        addBackfillImplementation(assets, "LegacySourceBackfillAdvisoryLock",
            "No migration lock after closure");
        addBackfillImplementation(assets, "LegacySourceBackfillCoordinator",
            "No legacy migration coordinator after closure");
        addBackfillImplementation(assets, "LegacySourceBackfillDiagnosticsRepository",
            "Canonical ingestion diagnostics");
        addBackfillImplementation(assets, "LegacySourceBackfillItemService",
            "Canonical source ingestion lifecycle");
        addBackfillImplementation(assets, "LegacySourceBackfillOperationsService",
            "No runtime backfill operation after closure");
        addBackfillImplementation(assets, "LegacySourceBackfillPersistence",
            "Canonical source ingestion repositories");
        addBackfillImplementation(assets, "LegacySourceBackfillProperties",
            "No legacy backfill configuration after closure");
        addBackfillImplementation(assets, "LegacySourceBackfillStartupRunner",
            "No startup migration hook after verified backfill");

        assets.add(backfillAsset(
            "LegacySourceBackfillAdminController",
            "src/main/java/com/svedentsov/qa/orchestration/runtime/api/LegacySourceBackfillAdminController.java",
            "Read-only retained migration evidence endpoint"));
    }

    private static void addBackfill(
        List<RetirementAsset> assets,
        String simpleName,
        String replacement
    ) {
        assets.add(backfillAsset(
            simpleName,
            "src/main/java/com/svedentsov/qa/orchestration/runtime/source/ingestion/" + simpleName + ".java",
            replacement));
    }

    private static void addBackfillImplementation(
        List<RetirementAsset> assets,
        String simpleName,
        String replacement
    ) {
        assets.add(backfillAsset(
            simpleName,
            "src/main/java/com/svedentsov/qa/orchestration/runtime/source/ingestion/backfill/"
                + simpleName + ".java",
            replacement));
    }

    private static RetirementAsset backfillAsset(
        String simpleName,
        String sourcePath,
        String replacement
    ) {
        return new RetirementAsset(
            "backfill." + kebab(simpleName),
            AssetKind.SOURCE_BACKFILL_ITEM,
            simpleName,
            SOURCE_OWNER,
            replacement,
            "Remove only after verified count/hash proof and closed compatibility/rollback windows",
            Set.of(sourcePath),
            Set.of(simpleName),
            Set.of(),
            LEGACY_SOURCE_BACKFILL_SCOPE);
    }

    private static String kebab(String value) {
        return value.replaceAll("([a-z0-9])([A-Z])", "$1-$2").toLowerCase(java.util.Locale.ROOT);
    }
}
