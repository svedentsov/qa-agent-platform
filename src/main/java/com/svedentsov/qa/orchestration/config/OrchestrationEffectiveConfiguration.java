package com.svedentsov.qa.orchestration.config;

import com.svedentsov.qa.orchestration.doctor.AgentDoctorProperties;
import com.svedentsov.qa.orchestration.memory.AgentExperienceMemoryProperties;
import com.svedentsov.qa.orchestration.runtime.learning.AgentLearningProperties;
import com.svedentsov.qa.orchestration.runtime.postrun.PostRunReviewProperties;
import com.svedentsov.qa.orchestration.runtime.source.ingestion.LegacySourceBackfillSettings;
import com.svedentsov.qa.orchestration.runtime.source.ingestion.SourceIngestionWorkerSettings;
import com.svedentsov.qa.orchestration.skillcurator.AgentSkillCuratorProperties;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/** Validated immutable snapshot used as the startup safety gate and diagnostic fingerprint. */
@Component
public class OrchestrationEffectiveConfiguration {

    private final Map<String, Object> snapshot;
    private final String fingerprint;

    public OrchestrationEffectiveConfiguration(
            AgentWorkflowProperties workflow,
            AgentArtifactStoreProperties artifacts,
            AssistantEventStreamProperties eventStream,
            AgentDoctorProperties doctor,
            AgentExperienceMemoryProperties memory,
            AgentLearningProperties learning,
            PostRunReviewProperties postRun,
            AgentSkillCuratorProperties skillCurator,
            SourceIngestionWorkerSettings sourceWorker,
            LegacySourceBackfillSettings legacyBackfill
    ) {
        validateWorkflow(workflow);
        validateDoctor(doctor);
        validateMemory(memory);
        validateLearning(learning);
        validatePostRun(postRun);
        validateSkillCurator(skillCurator);
        sourceWorker.validate();
        legacyBackfill.validate();
        this.snapshot = Map.copyOf(snapshot(workflow, artifacts, eventStream, doctor, memory, learning,
                postRun, skillCurator, sourceWorker, legacyBackfill));
        this.fingerprint = sha256(new TreeMap<>(this.snapshot).toString());
    }

    public Map<String, Object> snapshot() {
        return snapshot;
    }

    public String fingerprint() {
        return fingerprint;
    }

    private void validateWorkflow(AgentWorkflowProperties p) {
        require(p != null, "agent workflow properties are required");
        range(p.getRuntimeMaxIterations(), 1, 100, "runtimeMaxIterations");
        range(p.getRuntimeMaxAgentCalls(), 1, p.getRuntimeMaxIterations(), "runtimeMaxAgentCalls");
        range(p.getRuntimeMaxDurationSeconds(), 1, 3_600, "runtimeMaxDurationSeconds");
        range(p.getRuntimeTerminalPersistenceGraceMillis(), 100, 60_000, "runtimeTerminalPersistenceGraceMillis");
        range(p.getRuntimeMaxEstimatedTokens(), 1, 10_000_000, "runtimeMaxEstimatedTokens");
        range(p.getAvailabilityCacheTtlSeconds(), 1, 3_600, "availabilityCacheTtlSeconds");
        range(p.getNativeToolTranscriptRecoveryBatchSize(), 1, 10_000, "nativeToolTranscriptRecoveryBatchSize");
        range(p.getNativeToolTranscriptRecoveryLeaseSeconds(), 10, 3_600, "nativeToolTranscriptRecoveryLeaseSeconds");
        range(p.getNativeToolTranscriptRetentionDays(), 1, 3_650, "nativeToolTranscriptRetentionDays");
        range(p.getNativeToolTranscriptCleanupBatchSize(), 1, 100_000, "nativeToolTranscriptCleanupBatchSize");
        range(p.getSignedContextPacketTtlSeconds(), 60, 86_400, "signedContextPacketTtlSeconds");
        range(p.getSignedContextPacketRecoveryTtlSeconds(), 60, 604_800,
                "signedContextPacketRecoveryTtlSeconds");
        range(p.getSignedContextPacketMaxEvidence(), 1, 100, "signedContextPacketMaxEvidence");
        range(p.getSignedContextPacketMaxExcerptChars(), 128, 100_000, "signedContextPacketMaxExcerptChars");
        nonNegativeFinite(p.getRuntimeInputCostPer1kTokens(), "runtimeInputCostPer1kTokens");
        nonNegativeFinite(p.getRuntimeOutputCostPer1kTokens(), "runtimeOutputCostPer1kTokens");
        nonNegativeFinite(p.getRuntimeMaxEstimatedCost(), "runtimeMaxEstimatedCost");
        require(!p.isNativeToolTranscriptStartupRecoveryEnabled() || p.isNativeToolTranscriptEnabled(),
                "native transcript recovery requires native transcript persistence");
        require(!p.isNativeToolTranscriptEnabled() || p.isSignedContextPacketEnabled(),
                "native transcript persistence requires signed context packets");
        require(!p.isNativeToolTranscriptStartupRecoveryEnabled() || p.isSignedContextPacketEnabled(),
                "native transcript recovery requires signed context packets");
        require(!p.isAgentRuntimeV2Enabled() || p.isSignedContextPacketEnabled(),
                "agent runtime v2 process boundaries require signed context packets");
        require(!p.isGroundedFinalGateEnabled() || p.isSourceRegistryEnabled(),
                "grounded final gate requires source registry");
        require(!p.isTaskWorkspacesMergeEnabled()
                        || (p.isTaskWorkspacesEnabled() && p.isTaskWorkspacesGitOperationsEnabled()),
                "workspace merge requires workspace and Git operations");
        require(!p.isRuntimeModesCustomConfigAllowScopeExpansion()
                        || (p.isRuntimeModesCustomConfigEnabled() && hasText(p.getRuntimeModesConfigLocation())),
                "runtime mode scope expansion requires explicit custom config location");
        if (p.isSignedContextPacketEnabled()) {
            require(hasText(p.getSignedContextPacketKeyId()), "signed context packet key id is required");
            require(hasText(p.getSignedContextPacketSecret()), "signed context packet secret is required");
            require(validContextKeyId(p.getSignedContextPacketKeyId()),
                    "signed context packet key id has an invalid format");
            require(p.getSignedContextPacketSecret().getBytes(StandardCharsets.UTF_8).length >= 32,
                    "signed context packet secret must contain at least 32 bytes");
            require(p.getSignedContextPacketVerificationKeys() != null,
                    "signed context packet verification key map is required");
            Set<String> normalizedVerificationKeyIds = new LinkedHashSet<>();
            p.getSignedContextPacketVerificationKeys().forEach((keyId, secret) -> {
                String normalizedKeyId = keyId == null ? null : keyId.trim();
                require(validContextKeyId(normalizedKeyId),
                        "signed context packet verification key id has an invalid format");
                require(normalizedVerificationKeyIds.add(normalizedKeyId),
                        "signed context packet verification key ids must be unique after trimming");
                require(!p.getSignedContextPacketKeyId().trim().equals(normalizedKeyId),
                        "active signed context packet key must not be duplicated in verification keys");
                require(secret != null && secret.getBytes(StandardCharsets.UTF_8).length >= 32,
                        "signed context packet verification secret must contain at least 32 bytes");
            });
        }
        p.getRuntimeModelPricing().forEach((model, pricing) -> {
            require(hasText(model), "runtime model pricing key is required");
            require(pricing != null, "runtime model pricing value is required");
            boundedOptionalCost(pricing.getInputCostPer1kTokens(), "model input cost");
            boundedOptionalCost(pricing.getOutputCostPer1kTokens(), "model output cost");
            boundedOptionalCost(pricing.getMaxEstimatedCost(), "model maximum cost");
        });
    }

    private void validateDoctor(AgentDoctorProperties p) {
        require(!p.isScheduledScansEnabled() || p.isEnabled(), "scheduled doctor scans require doctor feature");
        require(!p.isAutoVerifyEnabled() || p.isEnabled(), "doctor auto verify requires doctor feature");
        range(p.getDefaultLookbackHours(), 1, 24 * 365, "doctor defaultLookbackHours");
        range(p.getMaxTrajectoriesPerScan(), 1, 100_000, "doctor maxTrajectoriesPerScan");
        range(p.getLoopSignalThreshold(), 2, 1_000, "doctor loopSignalThreshold");
        range(p.getTokenBloatEventThreshold(), 1, 100_000, "doctor tokenBloatEventThreshold");
    }

    private void validateMemory(AgentExperienceMemoryProperties p) {
        require(p.isEnabled() || (!p.isExtractionEnabled() && !p.isRetrievalEnabled() && !p.isCuratorEnabled()),
                "memory subfeatures require agent experience memory");
        range(p.getDefaultTtlDays(), 1, 3_650, "memory defaultTtlDays");
        range(p.getMaxRetrievalRecords(), 1, 1_000, "memory maxRetrievalRecords");
        unit(p.getActiveConfidenceThreshold(), "memory activeConfidenceThreshold");
    }

    private void validateLearning(AgentLearningProperties p) {
        require(p.isEnabled() || (!p.isCandidatesEnabled() && !p.isCanaryEnabled() && !p.isAutoPromotionEnabled()),
                "learning subfeatures require agent learning");
        require(!p.isCanaryEnabled() || p.isCandidatesEnabled(), "learning canary requires candidates");
        require(!p.isAutoPromotionEnabled() || (p.isCandidatesEnabled() && p.isCanaryEnabled()),
                "learning auto promotion requires candidate canary");
        range(p.getMinimumEvidenceTrajectories(), 1, p.getMaxEvaluationTrajectories(), "minimumEvidenceTrajectories");
        range(p.getMaxEvaluationTrajectories(), 1, 100_000, "maxEvaluationTrajectories");
        unit(p.getMinimumScoreDelta(), "minimumScoreDelta");
    }

    private void validatePostRun(PostRunReviewProperties p) {
        require(p.isEnabled() || (!p.isCreateCandidatesInShadow() && !p.isAutoPromote() && !p.isAiReviewerEnabled()),
                "post-run active subfeatures require post-run review");
        require(!p.isCreateCandidatesInShadow() || p.isShadowMode(),
                "candidate creation in shadow requires shadow mode");
        require(!p.isAutoPromote(), "post-run auto promotion is unsafe; reviewed promotion is required");
        range(p.getMaxCandidatesPerReview(), 1, 100, "postRun maxCandidatesPerReview");
        range(p.getMaxEvidenceChars(), 256, 1_000_000, "postRun maxEvidenceChars");
        positive(p.getReviewerTimeout(), "postRun reviewerTimeout");
        range(p.getRetryLimit(), 0, 100, "postRun retryLimit");
        positive(p.getRetryDelay(), "postRun retryDelay");
        range(p.getMaxQueuedReviews(), 1, 1_000_000, "postRun maxQueuedReviews");
        range(p.getMaxFailedRetryableReviews(), 1, p.getMaxQueuedReviews(), "postRun maxFailedRetryableReviews");
    }

    private void validateSkillCurator(AgentSkillCuratorProperties p) {
        require(p.isEnabled() || (!p.isBackgroundEnabled() && !p.isWriterEnabled()),
                "skill curator active subfeatures require curator");
        require(!p.isWriterEnabled() || p.isGlobalScopeApprovalRequired(),
                "skill writer requires global approval");
        range(p.getProposalLimitPerRun(), 1, 10_000, "skill proposalLimitPerRun");
        range(p.getStaleAfterDays(), 1, 3_650, "skill staleAfterDays");
        unit(p.getReadyOverallThreshold(), "skill readyOverallThreshold");
        unit(p.getReadyEvidenceThreshold(), "skill readyEvidenceThreshold");
        unit(p.getMandatoryReviewSafetyThreshold(), "skill mandatoryReviewSafetyThreshold");
        unit(p.getNearDuplicateThreshold(), "skill nearDuplicateThreshold");
        unit(p.getExactDuplicateThreshold(), "skill exactDuplicateThreshold");
        require(p.getNearDuplicateThreshold() < p.getExactDuplicateThreshold(),
                "near duplicate threshold must be lower than exact duplicate threshold");
    }

    private Map<String, Object> snapshot(
            AgentWorkflowProperties w, AgentArtifactStoreProperties a, AssistantEventStreamProperties e,
            AgentDoctorProperties d, AgentExperienceMemoryProperties m, AgentLearningProperties l,
            PostRunReviewProperties p, AgentSkillCuratorProperties s,
            SourceIngestionWorkerSettings worker, LegacySourceBackfillSettings backfill
    ) {
        Map<String, Object> values = new LinkedHashMap<>();
        values.put("workflow.enabled", w.isEnabled());
        values.put("workflow.runtimeV2", w.isAgentRuntimeV2Enabled());
        values.put("workflow.sourceRegistry", w.isSourceRegistryEnabled());
        values.put("workflow.groundedGate", w.isGroundedFinalGateEnabled());
        values.put("workflow.signedContext", w.isSignedContextPacketEnabled());
        values.put("workflow.contextKeyId", text(w.getSignedContextPacketKeyId()));
        values.put("workflow.contextVerificationKeyIds", new TreeMap<>(
                w.getSignedContextPacketVerificationKeys() == null
                        ? Map.<String, String>of() : w.getSignedContextPacketVerificationKeys()
        ).keySet().toString());
        values.put("workflow.contextRecoveryTtlSeconds", w.getSignedContextPacketRecoveryTtlSeconds());
        values.put("workflow.nativeTranscript", w.isNativeToolTranscriptEnabled());
        values.put("workflow.maxIterations", w.getRuntimeMaxIterations());
        values.put("workflow.maxAgentCalls", w.getRuntimeMaxAgentCalls());
        values.put("workflow.maxDurationSeconds", w.getRuntimeMaxDurationSeconds());
        values.put("workflow.maxTokens", w.getRuntimeMaxEstimatedTokens());
        values.put("workflow.modeStrict", w.isRuntimeModesStrictEnforcement());
        values.put("workflow.workspaceMerge", w.isTaskWorkspacesMergeEnabled());
        values.put("artifacts.retentionDays", a.retentionDays());
        values.put("artifacts.databaseTimeoutSeconds", a.databaseTimeoutSeconds());
        values.put("events.staleAfterSeconds", e.staleAfterSeconds());
        values.put("events.reconcileDelayMs", e.reconcileDelayMs());
        values.put("events.retentionDays", e.retentionDays());
        values.put("events.retentionBatchSize", e.retentionBatchSize());
        values.put("doctor.enabled", d.isEnabled());
        values.put("memory.enabled", m.isEnabled());
        values.put("learning.enabled", l.isEnabled());
        values.put("learning.canary", l.isCanaryEnabled());
        values.put("postRun.enabled", p.isEnabled());
        values.put("postRun.shadow", p.isShadowMode());
        values.put("skillCurator.enabled", s.isEnabled());
        values.put("skillCurator.writer", s.isWriterEnabled());
        values.put("sourceWorker.enabled", worker.isEnabled());
        values.put("legacyBackfill.startup", backfill.isStartupEnabled());
        return values;
    }

    private static void range(long value, long min, long max, String name) {
        require(value >= min && value <= max, name + " must be between " + min + " and " + max);
    }

    private static void unit(double value, String name) {
        require(Double.isFinite(value) && value >= 0.0 && value <= 1.0, name + " must be between 0 and 1");
    }

    private static void nonNegativeFinite(double value, String name) {
        require(Double.isFinite(value) && value >= 0.0, name + " must be finite and non-negative");
    }

    private static void boundedOptionalCost(double value, String name) {
        require(Double.isFinite(value) && value >= -1.0, name + " must be -1 or non-negative");
    }

    private static void positive(Duration value, String name) {
        require(value != null && !value.isZero() && !value.isNegative(), name + " must be positive");
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new IllegalStateException(message);
    }

    private static boolean hasText(String value) {
        return value != null && !value.isBlank();
    }

    private static boolean validContextKeyId(String value) {
        return value != null
                && value.trim().matches("[A-Za-z0-9][A-Za-z0-9._:-]{0,159}");
    }

    private static String text(String value) {
        return value == null ? "" : value.trim();
    }

    private static String sha256(String value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception error) {
            throw new IllegalStateException("configuration fingerprint failed", error);
        }
    }
}
