package com.svedentsov.qa.orchestration.retirement;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Set;

import static com.svedentsov.qa.orchestration.retirement.LegacyRetirementContracts.*;

/**
 * Reviewed architecture inventory of old orchestration surfaces.
 * Runtime probes are connected through the executable probe catalog. Catalog completeness does
 * not authorize retirement: the real 30-day window, zero consumers and closure remain separate.
 */
public final class LegacyEntrypointRegistry {

    public static final String VERSION = "orch-603-audit-v4";
    public static final Set<String> REQUIRED_SCAN_ROOTS = Set.of(
        "src/main/java",
        "src/test/java",
        "src/main/resources"
    );
    private static final Instant AUDITED_AT = Instant.parse("2026-07-12T00:00:00Z");
    private static final String OWNER = "orchestration-platform";
    private static final RegistrySnapshot CURRENT = buildCurrent();

    private LegacyEntrypointRegistry() {
    }

    public static RegistrySnapshot current() {
        return CURRENT;
    }

    private static RegistrySnapshot buildCurrent() {
        List<LegacyEntrypoint> entries = new ArrayList<>();

        entries.add(runtime(
            "legacy.http.universal.ask",
            EntrypointKind.HTTP_ROUTE,
            "UniversalController.ask",
            "POST /api/v1/orchestrator/ask",
            "Assistant turn command port",
            paths("src/main/java/com/svedentsov/qa/orchestration/api/UniversalController.java"),
            tokens("/api/v1/orchestrator/ask"),
            true));
        entries.add(runtime(
            "legacy.http.universal.stream",
            EntrypointKind.HTTP_ROUTE,
            "UniversalController.askStream legacy transport",
            "POST /api/v1/orchestrator/ask-stream with X-Assistant-Event-Version: legacy",
            "Durable versioned assistant event stream",
            paths("src/main/java/com/svedentsov/qa/orchestration/api/UniversalController.java"),
            tokens("/api/v1/orchestrator/ask-stream", "X-Assistant-Event-Version"),
            true));
        entries.add(staticOnly(
            "legacy.contract.universal-dto",
            EntrypointKind.JAVA_API,
            "UniversalRequest/UniversalResponse/UniversalSyncResponse",
            "legacy universal request and response model",
            "AssistantTurnCommand and typed assistant events",
            paths(
                "src/main/java/com/svedentsov/qa/orchestration/dto/UniversalRequest.java",
                "src/main/java/com/svedentsov/qa/orchestration/dto/UniversalResponse.java",
                "src/main/java/com/svedentsov/qa/orchestration/dto/UniversalSyncResponse.java"),
            tokens("UniversalRequest", "UniversalResponse", "UniversalSyncResponse")));

        entries.add(staticOnly(
            "legacy.compat.universal-contract-mapper",
            EntrypointKind.JAVA_API,
            "UniversalAssistantContractMapper",
            "Universal* to assistant contract mapping",
            "Native neutral assistant contracts",
            paths("src/main/java/com/svedentsov/qa/orchestration/compatibility/UniversalAssistantContractMapper.java"),
            tokens("UniversalAssistantContractMapper")));
        entries.add(runtime(
            "legacy.runtime.async-delegation-fallback",
            EntrypointKind.COMPATIBILITY_READER,
            "AgentRuntimeAsyncDelegationController legacy registry fallback",
            "legacy list/get/cancel fallback and pre-V349 constructor",
            "DurableDelegationStore only",
            paths(
                "src/main/java/com/svedentsov/qa/orchestration/runtime/api/AgentRuntimeAsyncDelegationController.java",
                "src/main/java/com/svedentsov/qa/orchestration/runtime/api/AgentRuntimeAsyncDelegationApiDtos.java"),
            tokens("AgentAsyncDelegationRegistry", "CancellationResult.legacy"),
            true));
        entries.add(runtime(
            "legacy.runtime.context-packet-readers",
            EntrypointKind.COMPATIBILITY_READER,
            "AgentContextPacketService v1-v3 compatibility",
            "legacy approval issuers, verifiers and ContextPacketCompatibilityMapper",
            "Approval-id-bound current context packet",
            paths(
                "src/main/java/com/svedentsov/qa/orchestration/runtime/contextpacket/AgentContextPacketService.java",
                "src/main/java/com/svedentsov/qa/orchestration/runtime/contextpacket/ContextPacketCompatibilityMapper.java"),
            tokens("issueForApproval", "verifyApproval", "ContextPacketCompatibilityMapper"),
            false));

        entries.add(staticOnly(
            "legacy.workspace.route-catalog",
            EntrypointKind.JAVA_API,
            "AgentTaskWorkspaceRouteCatalog",
            "deprecated route catalog",
            "Typed workspace route registry",
            paths("src/main/java/com/svedentsov/qa/orchestration/runtime/workspace/AgentTaskWorkspaceRouteCatalog.java"),
            tokens("AgentTaskWorkspaceRouteCatalog")));
        entries.add(new LegacyEntrypoint(
            "legacy.source-backfill-program",
            EntrypointKind.MIGRATION_PROGRAM,
            RetirementStage.ORCH_604,
            "LegacySourceBackfill*",
            "source migration controllers, records, workers and persistence",
            "Verified backfill closure and old schema retirement",
            EvidenceRequirement.MIGRATION_PROOF,
            ProbeStatus.NOT_REQUIRED,
            Set.of(),
            paths(
                "src/main/java/com/svedentsov/qa/orchestration/runtime/source/ingestion/backfill/",
                "src/main/java/com/svedentsov/qa/orchestration/runtime/source/ingestion/LegacySourceBackfillDiagnostics.java",
                "src/main/java/com/svedentsov/qa/orchestration/runtime/source/ingestion/LegacySourceBackfillExecution.java",
                "src/main/java/com/svedentsov/qa/orchestration/runtime/source/ingestion/LegacySourceBackfillOperations.java",
                "src/main/java/com/svedentsov/qa/orchestration/runtime/source/ingestion/LegacySourceBackfillQueueStats.java",
                "src/main/java/com/svedentsov/qa/orchestration/runtime/source/ingestion/LegacySourceBackfillSettings.java",
                "src/main/java/com/svedentsov/qa/orchestration/runtime/api/LegacySourceBackfillAdminController.java"),
            tokens("LegacySourceBackfill"),
            true,
            OWNER));

        entries.sort(Comparator.comparing(LegacyEntrypoint::id));
        LegacyRetirementHashing hashing = new LegacyRetirementHashing();
        RegistryCompleteness completeness = RegistryCompleteness.COMPLETE;
        Set<String> blockers = Set.of();
        String manifestHash = hashing.registryManifest(
            VERSION, completeness, blockers, REQUIRED_SCAN_ROOTS, entries);
        return new RegistrySnapshot(
            VERSION,
            manifestHash,
            completeness,
            blockers,
            REQUIRED_SCAN_ROOTS,
            entries,
            AUDITED_AT);
    }

    private static LegacyEntrypoint constructor(
        String id,
        String symbol,
        String relativeClass,
        String replacement
    ) {
        String simpleName = relativeClass.substring(relativeClass.lastIndexOf('/') + 1);
        return staticOnly(
            id,
            EntrypointKind.CONSTRUCTOR_FAMILY,
            symbol,
            "compatibility-only construction path",
            replacement,
            paths("src/main/java/com/svedentsov/qa/orchestration/" + relativeClass + ".java"),
            tokens("new " + simpleName + "("));
    }

    private static LegacyEntrypoint runtime(
        String id,
        EntrypointKind kind,
        String symbol,
        String signature,
        String replacement,
        Set<String> declarationPaths,
        Set<String> consumerTokens,
        boolean frameworkWired
    ) {
        Set<String> requiredProbeIds = LegacyRuntimeProbeCatalog.current().requiredProbeIds(id);
        return new LegacyEntrypoint(
            id,
            kind,
            RetirementStage.ORCH_603,
            symbol,
            signature,
            replacement,
            EvidenceRequirement.TRAFFIC_AND_CONSUMERS,
            ProbeStatus.CONNECTED,
            requiredProbeIds,
            declarationPaths,
            consumerTokens,
            frameworkWired,
            OWNER);
    }

    private static LegacyEntrypoint staticOnly(
        String id,
        EntrypointKind kind,
        String symbol,
        String signature,
        String replacement,
        Set<String> declarationPaths,
        Set<String> consumerTokens
    ) {
        return new LegacyEntrypoint(
            id,
            kind,
            RetirementStage.ORCH_603,
            symbol,
            signature,
            replacement,
            EvidenceRequirement.CONSUMERS_ONLY,
            ProbeStatus.NOT_REQUIRED,
            Set.of(),
            declarationPaths,
            consumerTokens,
            false,
            OWNER);
    }

    private static Set<String> paths(String... values) {
        return java.util.Arrays.stream(values)
            .map(LegacyRetirementContracts::normalizePath)
            .collect(java.util.stream.Collectors.toUnmodifiableSet());
    }

    private static Set<String> tokens(String... values) {
        return Set.of(values);
    }
}
