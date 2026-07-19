package com.svedentsov.qa.orchestration.config;

import java.util.LinkedHashMap;
import java.util.Map;

/** Explicit ownership and retirement contract for non-permanent orchestration switches. */
public final class OrchestrationFeatureFlagLifecycle {

    private static final Map<String, Flag> FLAGS = flags();
    private static final Map<String, SwitchClassification> SWITCHES = switches();

    private OrchestrationFeatureFlagLifecycle() {
    }

    public static Map<String, Flag> catalog() {
        return FLAGS;
    }

    /** Complete classification of boolean switches in the validated orchestration property set. */
    public static Map<String, SwitchClassification> switchClassifications() {
        return SWITCHES;
    }

    private static Map<String, Flag> flags() {
        Map<String, Flag> values = new LinkedHashMap<>();
        String workflow = "src/main/java/com/svedentsov/qa/orchestration/config/AgentWorkflowProperties.java";
        add(values, "agentRuntimeV2Enabled", "app.agent-workflow.agent-runtime-v2-enabled",
            Phase.ROLLING, "runtime", "Mandatory RunTurnUseCase path", workflow,
            "Remove after ORCH-601 consumer migration", false);
        add(values, "sourceRegistryEnabled", "app.agent-workflow.source-registry-enabled",
            Phase.ROLLING, "grounding", "Canonical source registry without a switch", workflow,
            "Remove after ORCH-308 ingestion split", false);
        add(values, "groundedFinalGateEnabled", "app.agent-workflow.grounded-final-gate-enabled",
            Phase.ROLLING, "grounding", "Mandatory grounded completion gate", workflow,
            "Make mandatory after ORCH-307 GA", false);
        add(values, "signedContextPacketEnabled", "app.agent-workflow.signed-context-packet-enabled",
            Phase.ROLLING, "governance", "Mandatory signed context boundary", workflow,
            "Make mandatory after ORCH-309 rotation rehearsal", false);
        add(values, "nativeToolTranscriptEnabled", "app.agent-workflow.native-tool-transcript-enabled",
            Phase.ROLLING, "durable-execution", "Canonical durable journal", workflow,
            "Make mandatory after ORCH-303 journal cutover", false);
        add(values, "nativeToolTranscriptStartupRecoveryEnabled",
            "app.agent-workflow.native-tool-transcript-startup-recovery-enabled",
            Phase.EXPERIMENT, "durable-execution", "Versioned recovery policy", workflow,
            "Merge into recovery policy after ORCH-207", false);
        add(values, "runtimeModelPlannerEnabled", "app.agent-workflow.runtime-model-planner-enabled",
            Phase.ROLLING, "runtime", "Injected PlannerPort binding", workflow,
            "Remove legacy planner after ORCH-206", false);
        add(values, "progressiveDisclosureEnabled", "app.agent-workflow.progressive-disclosure-enabled",
            Phase.EXPERIMENT, "runtime", "Versioned ORCH-418 UX policy", workflow,
            "Decide at ORCH-418 UX gate", false);
        add(values, "runtimeModesCustomConfigEnabled",
            "app.agent-workflow.runtime-modes-custom-config-enabled",
            Phase.EXPERIMENT, "governance", "Versioned runtime-mode policy registry", workflow,
            "Replace by versioned policy registry in ORCH-309", false);
        add(values, "runtimeModesCustomConfigAllowScopeExpansion",
            "app.agent-workflow.runtime-modes-custom-config-allow-scope-expansion",
            Phase.EXPERIMENT, "governance", "Approved scope policy or deny-by-default", workflow,
            "Retire before GA unless approved policy exists", false);
        add(values, "taskWorkspacesMergeEnabled", "app.agent-workflow.task-workspaces-merge-enabled",
            Phase.EXPERIMENT, "qa-workspace", "ORCH-405 evidence-based merge gate", workflow,
            "Enable only after ORCH-405 merge readiness", false);
        add(values, "taskWorkspacesGitOperationsEnabled",
            "app.agent-workflow.task-workspaces-git-operations-enabled",
            Phase.ROLLING, "qa-workspace", "Hardened SCM port", workflow,
            "Remove after hardened SCM port ORCH-404", false);
        add(values, "taskWorkspacesCleanupEnabled",
            "app.agent-workflow.task-workspaces-cleanup-enabled",
            Phase.ROLLING, "qa-workspace", "Workspace retention service", workflow,
            "Replace by retention policy after ORCH-404", false);
        add(values, "postRunReview.enabled", "app.agent-runtime.post-run-review.enabled",
            Phase.ROLLING, "assistant-improvement", "Standard reviewed post-run worker",
            "src/main/java/com/svedentsov/qa/orchestration/runtime/postrun/PostRunReviewProperties.java",
            "Make standard after ORCH-501", false);
        add(values, "postRunReview.shadowMode", "app.agent-runtime.post-run-review.shadow-mode",
            Phase.EXPERIMENT, "assistant-improvement", "ORCH-503 reviewed canary policy",
            "src/main/java/com/svedentsov/qa/orchestration/runtime/postrun/PostRunReviewProperties.java",
            "Remove after reviewed promotion canary", false);
        add(values, "agentLearning.enabled", "app.agent-learning.enabled",
            Phase.EXPERIMENT, "assistant-improvement", "Reviewed improvement workflow",
            "src/main/java/com/svedentsov/qa/orchestration/runtime/learning/AgentLearningProperties.java",
            "Promote only after ORCH-502 benchmark", false);
        add(values, "agentLearning.canaryEnabled", "app.agent-learning.canary-enabled",
            Phase.EXPERIMENT, "assistant-improvement", "ORCH-503 canary rollout policy",
            "src/main/java/com/svedentsov/qa/orchestration/runtime/learning/AgentLearningProperties.java",
            "Replace by ORCH-503 rollout policy", false);
        add(values, "skillCurator.writerEnabled", "app.agent-skill-curator.writer-enabled",
            Phase.EXPERIMENT, "assistant-improvement", "Approval-gated skill mutation command",
            "src/main/java/com/svedentsov/qa/orchestration/skillcurator/AgentSkillCuratorProperties.java",
            "Enable after approval audit journey", false);
        add(values, "sourceWorker.enabled", "app.agent-workflow.source-ingestion-worker.enabled",
            Phase.ROLLING, "source-ingestion", "Explicit source-ingestion deployment role",
            "src/main/java/com/svedentsov/qa/orchestration/runtime/source/ingestion/worker/"
                + "SourceIngestionWorkerProperties.java",
            "Make deployment-role configuration after ORCH-308", false);
        add(values, "legacyBackfill.startupEnabled",
            "app.agent-workflow.legacy-source-backfill.startup-enabled",
            Phase.RETIRE, "source-ingestion", "Canonical source ingestion without startup backfill",
            "src/main/java/com/svedentsov/qa/orchestration/runtime/source/ingestion/backfill/"
                + "LegacySourceBackfillProperties.java",
            "Delete after verified backfill and rollback window", true);
        return Map.copyOf(values);
    }

    private static Map<String, SwitchClassification> switches() {
        Map<String, SwitchClassification> values = new LinkedHashMap<>();
        FLAGS.values().forEach(flag -> values.put(flag.propertyPath(), new SwitchClassification(
            fieldName(flag.key()), flag.propertyPath(), SwitchDisposition.TRANSITIONAL,
            flag.owner(), flag.exitCondition(), flag.sourcePath())));

        permanent(values, "app.agent-workflow", "runtime",
            "src/main/java/com/svedentsov/qa/orchestration/config/AgentWorkflowProperties.java",
            "Stable runtime/safety policy; not an ORCH-604 removal candidate",
            "enabled", "emitTrace", "routeAgentModeFirst", "runtimeLoopEnabled",
            "trajectoryEnabled", "controlPlaneEnabled", "strictSideEffectPreflight",
            "rolloutWarningsEnabled", "runtimeModesEnabled", "runtimeModesStrictEnforcement",
            "taskWorkspacesEnabled", "runtimePlannerProviderToolsEnabled",
            "runtimePlannerProviderStatefulContinuationEnabled");
        permanent(values, "app.agent-runtime.post-run-review", "assistant-improvement",
            "src/main/java/com/svedentsov/qa/orchestration/runtime/postrun/PostRunReviewProperties.java",
            "Stable reviewed-improvement policy; not an ORCH-604 removal candidate",
            "asyncEnabled", "createCandidatesInShadow", "runForSuccessfulTrajectories",
            "runForFailedTrajectories", "runForNoOpSignals", "recordNoOp",
            "allowPolicyRecommendations", "autoPromote", "aiReviewerEnabled",
            "circuitBreakerEnabled");
        permanent(values, "app.agent-learning", "assistant-improvement",
            "src/main/java/com/svedentsov/qa/orchestration/runtime/learning/AgentLearningProperties.java",
            "Stable learning safety policy; not an ORCH-604 removal candidate",
            "candidatesEnabled", "evaluationRequiredForPromotion", "autoPromotionEnabled");
        permanent(values, "app.agent-doctor", "runtime-health",
            "src/main/java/com/svedentsov/qa/orchestration/doctor/AgentDoctorProperties.java",
            "Stable diagnostics policy; not an ORCH-604 removal candidate",
            "enabled", "scheduledScansEnabled", "repairProposalsEnabled", "autoVerifyEnabled");
        permanent(values, "app.agent-experience-memory", "assistant-improvement",
            "src/main/java/com/svedentsov/qa/orchestration/memory/AgentExperienceMemoryProperties.java",
            "Stable memory governance policy; not an ORCH-604 removal candidate",
            "enabled", "extractionEnabled", "retrievalEnabled", "reviewRequiredForGlobal",
            "curatorEnabled");
        permanent(values, "app.agent-skill-curator", "assistant-improvement",
            "src/main/java/com/svedentsov/qa/orchestration/skillcurator/AgentSkillCuratorProperties.java",
            "Stable curator governance policy; not an ORCH-604 removal candidate",
            "enabled", "backgroundEnabled", "autoProposalEnabled", "globalScopeApprovalRequired");
        permanent(values, "app.agent-workflow.legacy-source-backfill", "source-ingestion",
            "src/main/java/com/svedentsov/qa/orchestration/runtime/source/ingestion/backfill/"
                + "LegacySourceBackfillProperties.java",
            "Manual break-glass migration control retained through rollback closure",
            "manualEnabled");
        return Map.copyOf(values);
    }

    private static void permanent(
        Map<String, SwitchClassification> values,
        String prefix,
        String owner,
        String sourcePath,
        String rationale,
        String... fieldNames
    ) {
        for (String fieldName : fieldNames) {
            String propertyPath = prefix + "." + kebab(fieldName);
            SwitchClassification previous = values.put(propertyPath, new SwitchClassification(
                fieldName, propertyPath, SwitchDisposition.PERMANENT_POLICY,
                owner, rationale, sourcePath));
            if (previous != null) {
                throw new IllegalArgumentException("duplicate switch classification: " + propertyPath);
            }
        }
    }

    private static String fieldName(String key) {
        return key.substring(key.lastIndexOf('.') + 1);
    }

    private static String kebab(String value) {
        return value.replaceAll("([a-z0-9])([A-Z])", "$1-$2")
            .toLowerCase(java.util.Locale.ROOT);
    }

    private static void add(
        Map<String, Flag> values,
        String key,
        String propertyPath,
        Phase phase,
        String owner,
        String replacement,
        String sourcePath,
        String exit,
        boolean backfillProofRequired
    ) {
        values.put(key, new Flag(
            key, propertyPath, phase, owner, replacement, sourcePath, exit,
            backfillProofRequired));
    }

    public enum Phase { EXPERIMENT, ROLLING, GA, RETIRE }

    public enum SwitchDisposition { TRANSITIONAL, PERMANENT_POLICY }

    public record SwitchClassification(
        String fieldName,
        String propertyPath,
        SwitchDisposition disposition,
        String owner,
        String rationale,
        String sourcePath
    ) {
        public SwitchClassification {
            if (fieldName == null || fieldName.isBlank()
                    || propertyPath == null || propertyPath.isBlank()
                    || disposition == null || owner == null || owner.isBlank()
                    || rationale == null || rationale.isBlank()
                    || sourcePath == null || sourcePath.isBlank()) {
                throw new IllegalArgumentException("switch classification metadata is incomplete");
            }
        }
    }

    public record Flag(
        String key,
        String propertyPath,
        Phase phase,
        String owner,
        String replacement,
        String sourcePath,
        String exitCondition,
        boolean backfillProofRequired
    ) {
        public Flag {
            if (key == null || key.isBlank() || propertyPath == null || propertyPath.isBlank()
                    || phase == null || owner == null || owner.isBlank()
                    || replacement == null || replacement.isBlank()
                    || sourcePath == null || sourcePath.isBlank()
                    || exitCondition == null || exitCondition.isBlank()) {
                throw new IllegalArgumentException("feature flag lifecycle metadata is incomplete");
            }
            if (!propertyPath.startsWith("app.")) {
                throw new IllegalArgumentException("feature flag propertyPath must be an app.* key");
            }
            if (!sourcePath.replace('\\', '/').startsWith("src/main/java/")) {
                throw new IllegalArgumentException("feature flag sourcePath must be a Java source path");
            }
        }
    }
}
