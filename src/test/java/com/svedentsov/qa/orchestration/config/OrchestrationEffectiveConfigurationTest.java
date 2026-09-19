package com.svedentsov.qa.orchestration.config;

import com.svedentsov.qa.orchestration.doctor.AgentDoctorProperties;
import com.svedentsov.qa.orchestration.memory.AgentExperienceMemoryProperties;
import com.svedentsov.qa.orchestration.runtime.learning.AgentLearningProperties;
import com.svedentsov.qa.orchestration.runtime.postrun.PostRunReviewProperties;
import com.svedentsov.qa.orchestration.runtime.source.ingestion.backfill.LegacySourceBackfillProperties;
import com.svedentsov.qa.orchestration.runtime.source.ingestion.worker.SourceIngestionWorkerProperties;
import com.svedentsov.qa.orchestration.skillcurator.AgentSkillCuratorProperties;
import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import java.util.Map;

class OrchestrationEffectiveConfigurationTest {

    private final ApplicationContextRunner contextRunner = new ApplicationContextRunner()
            .withUserConfiguration(BindingConfiguration.class)
            .withPropertyValues(
                    "app.agent-workflow.artifact-store.database-timeout-seconds=45"
            );

    @Test
    void createsStableSecretFreeFingerprintFromValidatedSnapshot() {
        AgentWorkflowProperties workflow = new AgentWorkflowProperties();
        workflow.setSignedContextPacketSecret("TOP-SECRET-MUST-NOT-LEAK");

        OrchestrationEffectiveConfiguration first = configuration(workflow);
        OrchestrationEffectiveConfiguration second = configuration(workflow);

        assertThat(first.fingerprint()).hasSize(64).isEqualTo(second.fingerprint());
        assertThat(first.snapshot().toString()).doesNotContain("TOP-SECRET-MUST-NOT-LEAK");
        assertThatThrownBy(() -> first.snapshot().put("unsafe", true))
                .isInstanceOf(UnsupportedOperationException.class);

        workflow.setRuntimeMaxIterations(6);
        assertThat(configuration(workflow).fingerprint()).isNotEqualTo(first.fingerprint());
    }

    @Test
    void rejectsUnsafeSignedContextAndRecoveryCombinationsAtStartup() {
        AgentWorkflowProperties workflow = new AgentWorkflowProperties();
        workflow.setSignedContextPacketEnabled(true);
        assertThatThrownBy(() -> configuration(workflow))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("key id");

        workflow.setSignedContextPacketEnabled(false);
        workflow.setNativeToolTranscriptEnabled(true);
        assertThatThrownBy(() -> configuration(workflow))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("persistence requires signed context packets");

        workflow.setNativeToolTranscriptEnabled(false);
        workflow.setNativeToolTranscriptStartupRecoveryEnabled(true);
        assertThatThrownBy(() -> configuration(workflow))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("recovery requires");
    }

    @Test
    void validatesActiveAndRetiredContextPacketKeyRing() {
        AgentWorkflowProperties workflow = new AgentWorkflowProperties();
        workflow.setSignedContextPacketEnabled(true);
        workflow.setSignedContextPacketKeyId("active-key");
        workflow.setSignedContextPacketSecret("too-short");
        assertThatThrownBy(() -> configuration(workflow))
                .hasMessageContaining("at least 32 bytes");

        workflow.setSignedContextPacketSecret("active-context-packet-secret-00000001");
        workflow.setSignedContextPacketVerificationKeys(Map.of(
                "active-key", "different-context-packet-secret-0002"));
        assertThatThrownBy(() -> configuration(workflow))
                .hasMessageContaining("must not be duplicated");

        workflow.setSignedContextPacketVerificationKeys(Map.of("old-key", "short"));
        assertThatThrownBy(() -> configuration(workflow))
                .hasMessageContaining("verification secret");

        workflow.setSignedContextPacketVerificationKeys(Map.of("   ",
                "old-context-packet-secret-000000002"));
        assertThatThrownBy(() -> configuration(workflow))
                .hasMessageContaining("invalid format");

        Map<String, String> duplicateAfterTrim = new java.util.LinkedHashMap<>();
        duplicateAfterTrim.put("old-key", "old-context-packet-secret-000000002");
        duplicateAfterTrim.put(" old-key ", "older-context-packet-secret-00000003");
        workflow.setSignedContextPacketVerificationKeys(duplicateAfterTrim);
        assertThatThrownBy(() -> configuration(workflow))
                .hasMessageContaining("unique after trimming");
    }

    @Test
    void rejectsCrossFeatureExpansionAndUnreviewedAutoPromotion() {
        AgentWorkflowProperties workflow = new AgentWorkflowProperties();
        workflow.setRuntimeModesCustomConfigAllowScopeExpansion(true);
        assertThatThrownBy(() -> configuration(workflow))
                .hasMessageContaining("scope expansion");

        workflow.setRuntimeModesCustomConfigAllowScopeExpansion(false);
        PostRunReviewProperties postRun = new PostRunReviewProperties();
        postRun.setEnabled(true);
        postRun.setAutoPromote(true);
        assertThatThrownBy(() -> configuration(workflow, postRun))
                .hasMessageContaining("auto promotion is unsafe");
    }

    @Test
    void rejectsEveryDoctorMemoryAndLearningSafetyViolation() {
        AgentWorkflowProperties workflow = new AgentWorkflowProperties();

        AgentDoctorProperties doctor = new AgentDoctorProperties();
        doctor.setEnabled(false);
        doctor.setScheduledScansEnabled(true);
        invalid(() -> configuration(workflow, doctor, new AgentExperienceMemoryProperties(),
                new AgentLearningProperties(), new PostRunReviewProperties(),
                new AgentSkillCuratorProperties()), "scheduled doctor");
        doctor.setScheduledScansEnabled(false);
        doctor.setAutoVerifyEnabled(true);
        invalid(() -> configuration(workflow, doctor, new AgentExperienceMemoryProperties(),
                new AgentLearningProperties(), new PostRunReviewProperties(),
                new AgentSkillCuratorProperties()), "auto verify");
        doctor.setEnabled(true);
        doctor.setAutoVerifyEnabled(false);
        doctor.setDefaultLookbackHours(0);
        invalid(() -> configuration(workflow, doctor, new AgentExperienceMemoryProperties(),
                new AgentLearningProperties(), new PostRunReviewProperties(),
                new AgentSkillCuratorProperties()), "defaultLookbackHours");
        doctor.setDefaultLookbackHours(24);
        doctor.setMaxTrajectoriesPerScan(0);
        invalid(() -> configuration(workflow, doctor, new AgentExperienceMemoryProperties(),
                new AgentLearningProperties(), new PostRunReviewProperties(),
                new AgentSkillCuratorProperties()), "maxTrajectoriesPerScan");
        doctor.setMaxTrajectoriesPerScan(100);
        doctor.setLoopSignalThreshold(1);
        invalid(() -> configuration(workflow, doctor, new AgentExperienceMemoryProperties(),
                new AgentLearningProperties(), new PostRunReviewProperties(),
                new AgentSkillCuratorProperties()), "loopSignalThreshold");
        doctor.setLoopSignalThreshold(4);
        doctor.setTokenBloatEventThreshold(0);
        invalid(() -> configuration(workflow, doctor, new AgentExperienceMemoryProperties(),
                new AgentLearningProperties(), new PostRunReviewProperties(),
                new AgentSkillCuratorProperties()), "tokenBloatEventThreshold");

        AgentExperienceMemoryProperties memory = new AgentExperienceMemoryProperties();
        memory.setExtractionEnabled(true);
        invalid(() -> configuration(workflow, new AgentDoctorProperties(), memory,
                new AgentLearningProperties(), new PostRunReviewProperties(),
                new AgentSkillCuratorProperties()), "memory subfeatures");
        memory.setEnabled(true);
        memory.setDefaultTtlDays(0);
        invalid(() -> configuration(workflow, new AgentDoctorProperties(), memory,
                new AgentLearningProperties(), new PostRunReviewProperties(),
                new AgentSkillCuratorProperties()), "defaultTtlDays");
        memory.setDefaultTtlDays(90);
        memory.setMaxRetrievalRecords(0);
        invalid(() -> configuration(workflow, new AgentDoctorProperties(), memory,
                new AgentLearningProperties(), new PostRunReviewProperties(),
                new AgentSkillCuratorProperties()), "maxRetrievalRecords");
        memory.setMaxRetrievalRecords(6);
        memory.setActiveConfidenceThreshold(Double.NaN);
        invalid(() -> configuration(workflow, new AgentDoctorProperties(), memory,
                new AgentLearningProperties(), new PostRunReviewProperties(),
                new AgentSkillCuratorProperties()), "activeConfidenceThreshold");

        AgentLearningProperties learning = new AgentLearningProperties();
        learning.setCandidatesEnabled(true);
        invalid(() -> configuration(workflow, new AgentDoctorProperties(),
                new AgentExperienceMemoryProperties(), learning, new PostRunReviewProperties(),
                new AgentSkillCuratorProperties()), "learning subfeatures");
        learning.setEnabled(true);
        learning.setCandidatesEnabled(false);
        learning.setCanaryEnabled(true);
        invalid(() -> configuration(workflow, new AgentDoctorProperties(),
                new AgentExperienceMemoryProperties(), learning, new PostRunReviewProperties(),
                new AgentSkillCuratorProperties()), "canary requires candidates");
        learning.setCandidatesEnabled(true);
        learning.setCanaryEnabled(false);
        learning.setAutoPromotionEnabled(true);
        invalid(() -> configuration(workflow, new AgentDoctorProperties(),
                new AgentExperienceMemoryProperties(), learning, new PostRunReviewProperties(),
                new AgentSkillCuratorProperties()), "auto promotion requires");
        learning.setAutoPromotionEnabled(false);
        learning.setMinimumEvidenceTrajectories(0);
        invalid(() -> configuration(workflow, new AgentDoctorProperties(),
                new AgentExperienceMemoryProperties(), learning, new PostRunReviewProperties(),
                new AgentSkillCuratorProperties()), "minimumEvidenceTrajectories");
        learning.setMinimumEvidenceTrajectories(1);
        learning.setMaxEvaluationTrajectories(100_001);
        invalid(() -> configuration(workflow, new AgentDoctorProperties(),
                new AgentExperienceMemoryProperties(), learning, new PostRunReviewProperties(),
                new AgentSkillCuratorProperties()), "maxEvaluationTrajectories");
        learning.setMaxEvaluationTrajectories(50);
        learning.setMinimumScoreDelta(Double.POSITIVE_INFINITY);
        invalid(() -> configuration(workflow, new AgentDoctorProperties(),
                new AgentExperienceMemoryProperties(), learning, new PostRunReviewProperties(),
                new AgentSkillCuratorProperties()), "minimumScoreDelta");
    }

    @Test
    void rejectsEveryPostRunAndSkillCuratorSafetyViolation() {
        AgentWorkflowProperties workflow = new AgentWorkflowProperties();
        PostRunReviewProperties postRun = new PostRunReviewProperties();
        postRun.setCreateCandidatesInShadow(true);
        invalid(() -> configuration(workflow, new AgentDoctorProperties(),
                new AgentExperienceMemoryProperties(), new AgentLearningProperties(), postRun,
                new AgentSkillCuratorProperties()), "post-run active subfeatures");
        postRun.setEnabled(true);
        invalid(() -> configuration(workflow, new AgentDoctorProperties(),
                new AgentExperienceMemoryProperties(), new AgentLearningProperties(), postRun,
                new AgentSkillCuratorProperties()), "requires shadow mode");
        postRun.setShadowMode(true);
        postRun.setMaxCandidatesPerReview(0);
        invalid(() -> configuration(workflow, new AgentDoctorProperties(),
                new AgentExperienceMemoryProperties(), new AgentLearningProperties(), postRun,
                new AgentSkillCuratorProperties()), "maxCandidatesPerReview");
        postRun.setMaxCandidatesPerReview(3);
        postRun.setMaxEvidenceChars(100);
        invalid(() -> configuration(workflow, new AgentDoctorProperties(),
                new AgentExperienceMemoryProperties(), new AgentLearningProperties(), postRun,
                new AgentSkillCuratorProperties()), "maxEvidenceChars");
        postRun.setMaxEvidenceChars(12_000);
        postRun.setReviewerTimeout(Duration.ZERO);
        invalid(() -> configuration(workflow, new AgentDoctorProperties(),
                new AgentExperienceMemoryProperties(), new AgentLearningProperties(), postRun,
                new AgentSkillCuratorProperties()), "reviewerTimeout");
        postRun.setReviewerTimeout(Duration.ofSeconds(1));
        postRun.setRetryLimit(-1);
        invalid(() -> configuration(workflow, new AgentDoctorProperties(),
                new AgentExperienceMemoryProperties(), new AgentLearningProperties(), postRun,
                new AgentSkillCuratorProperties()), "retryLimit");
        postRun.setRetryLimit(1);
        postRun.setRetryDelay(Duration.ofSeconds(-1));
        invalid(() -> configuration(workflow, new AgentDoctorProperties(),
                new AgentExperienceMemoryProperties(), new AgentLearningProperties(), postRun,
                new AgentSkillCuratorProperties()), "retryDelay");
        postRun.setRetryDelay(Duration.ofSeconds(1));
        postRun.setMaxQueuedReviews(0);
        invalid(() -> configuration(workflow, new AgentDoctorProperties(),
                new AgentExperienceMemoryProperties(), new AgentLearningProperties(), postRun,
                new AgentSkillCuratorProperties()), "maxQueuedReviews");
        postRun.setMaxQueuedReviews(10);
        postRun.setMaxFailedRetryableReviews(11);
        invalid(() -> configuration(workflow, new AgentDoctorProperties(),
                new AgentExperienceMemoryProperties(), new AgentLearningProperties(), postRun,
                new AgentSkillCuratorProperties()), "maxFailedRetryableReviews");

        AgentSkillCuratorProperties curator = new AgentSkillCuratorProperties();
        curator.setEnabled(false);
        curator.setBackgroundEnabled(true);
        invalid(() -> configuration(workflow, new AgentDoctorProperties(),
                new AgentExperienceMemoryProperties(), new AgentLearningProperties(),
                new PostRunReviewProperties(), curator), "curator active subfeatures");
        curator.setEnabled(true);
        curator.setBackgroundEnabled(false);
        curator.setWriterEnabled(true);
        curator.setGlobalScopeApprovalRequired(false);
        invalid(() -> configuration(workflow, new AgentDoctorProperties(),
                new AgentExperienceMemoryProperties(), new AgentLearningProperties(),
                new PostRunReviewProperties(), curator), "writer requires global approval");
        curator.setWriterEnabled(false);
        curator.setProposalLimitPerRun(0);
        invalid(() -> configuration(workflow, new AgentDoctorProperties(),
                new AgentExperienceMemoryProperties(), new AgentLearningProperties(),
                new PostRunReviewProperties(), curator), "proposalLimitPerRun");
        curator.setProposalLimitPerRun(10);
        curator.setStaleAfterDays(0);
        invalid(() -> configuration(workflow, new AgentDoctorProperties(),
                new AgentExperienceMemoryProperties(), new AgentLearningProperties(),
                new PostRunReviewProperties(), curator), "staleAfterDays");
        curator.setStaleAfterDays(45);
        curator.setReadyOverallThreshold(Double.NaN);
        invalid(() -> configuration(workflow, new AgentDoctorProperties(),
                new AgentExperienceMemoryProperties(), new AgentLearningProperties(),
                new PostRunReviewProperties(), curator), "readyOverallThreshold");
        curator.setReadyOverallThreshold(0.65);
        curator.setNearDuplicateThreshold(0.9);
        curator.setExactDuplicateThreshold(0.8);
        invalid(() -> configuration(workflow, new AgentDoctorProperties(),
                new AgentExperienceMemoryProperties(), new AgentLearningProperties(),
                new PostRunReviewProperties(), curator), "near duplicate threshold");
    }

    @Test
    void rejectsRemainingWorkflowFeatureDependencies() {
        AgentWorkflowProperties workflow = new AgentWorkflowProperties();
        workflow.setAgentRuntimeV2Enabled(true);
        invalid(() -> configuration(workflow), "runtime v2");
        workflow.setAgentRuntimeV2Enabled(false);
        workflow.setGroundedFinalGateEnabled(true);
        workflow.setSourceRegistryEnabled(false);
        invalid(() -> configuration(workflow), "grounded final gate");
        workflow.setGroundedFinalGateEnabled(false);
        workflow.setTaskWorkspacesMergeEnabled(true);
        workflow.setTaskWorkspacesEnabled(false);
        invalid(() -> configuration(workflow), "workspace merge");
        workflow.setTaskWorkspacesMergeEnabled(false);
        workflow.setSignedContextPacketEnabled(true);
        workflow.setSignedContextPacketKeyId("bad key");
        workflow.setSignedContextPacketSecret("active-context-packet-secret-00000001");
        invalid(() -> configuration(workflow), "invalid format");
        workflow.setSignedContextPacketKeyId("active-key");
        workflow.setSignedContextPacketVerificationKeys(null);
        invalid(() -> configuration(workflow), "verification key map");
    }

    @Test
    void immutableBoundedPropertyRecordsRejectInvalidRanges() {
        assertThatThrownBy(() -> new AssistantEventStreamProperties(30, 1_000, 30, 100))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new AssistantEventStreamProperties(600, 600_000, 30, 100))
                .hasMessageContaining("shorter than stale age");
        assertThatThrownBy(() -> new AssistantEventStreamProperties(600, 60_000, 0, 100))
                .hasMessageContaining("retentionDays");
        assertThatThrownBy(() -> new AssistantEventStreamProperties(600, 60_000, 30, 1_001))
                .hasMessageContaining("retentionBatchSize");
        assertThatThrownBy(() -> new AgentArtifactStoreProperties(0, "cron", 30))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new AgentArtifactStoreProperties(
                30,
                "0 23 4 * * *",
                0
        )).hasMessageContaining("databaseTimeoutSeconds");
    }

    @Test
    void everyTransitionalFlagHasOwnerPhaseAndExitCondition() {
        assertThat(OrchestrationFeatureFlagLifecycle.catalog()).hasSizeGreaterThanOrEqualTo(20);
        assertThat(OrchestrationFeatureFlagLifecycle.catalog().values()).allSatisfy(flag -> {
            assertThat(flag.owner()).isNotBlank();
            assertThat(flag.phase()).isNotNull();
            assertThat(flag.exitCondition()).isNotBlank();
        });
        assertThat(OrchestrationFeatureFlagLifecycle.catalog())
                .containsKeys("agentRuntimeV2Enabled", "signedContextPacketEnabled",
                        "taskWorkspacesMergeEnabled", "agentLearning.enabled", "legacyBackfill.startupEnabled");
    }

    @Test
    void unsafeExternalConfigurationStopsApplicationContext() {
        contextRunner.withPropertyValues(
                        "app.agent-workflow.signed-context-packet-enabled=true",
                        "app.agent-workflow.signed-context-packet-key-id=",
                        "app.agent-workflow.signed-context-packet-secret="
                )
                .run(context -> {
                    assertThat(context).hasFailed();
                    assertThat(context.getStartupFailure()).hasRootCauseMessage(
                            "signed context packet key id is required"
                    );
                });
    }

    @Test
    void validExternalConfigurationPublishesEffectiveFingerprint() {
        contextRunner.run(context -> {
            assertThat(context).hasNotFailed();
            assertThat(context).hasSingleBean(OrchestrationEffectiveConfiguration.class);
            OrchestrationEffectiveConfiguration configuration =
                    context.getBean(OrchestrationEffectiveConfiguration.class);
            assertThat(configuration.fingerprint()).hasSize(64);
            assertThat(configuration.snapshot())
                    .containsEntry("artifacts.databaseTimeoutSeconds", 45L)
                    .doesNotContainKey("artifacts.path");
        });
    }

    private OrchestrationEffectiveConfiguration configuration(AgentWorkflowProperties workflow) {
        return configuration(workflow, new PostRunReviewProperties());
    }

    private OrchestrationEffectiveConfiguration configuration(
            AgentWorkflowProperties workflow,
            PostRunReviewProperties postRun
    ) {
        return new OrchestrationEffectiveConfiguration(
                workflow,
                new AgentArtifactStoreProperties(30, "0 23 4 * * *", 30),
                new AssistantEventStreamProperties(600, 60_000, 30, 100),
                new AgentDoctorProperties(),
                new AgentExperienceMemoryProperties(),
                new AgentLearningProperties(),
                postRun,
                new AgentSkillCuratorProperties(),
                new SourceIngestionWorkerProperties(),
                new LegacySourceBackfillProperties()
        );
    }

    private OrchestrationEffectiveConfiguration configuration(
            AgentWorkflowProperties workflow,
            AgentDoctorProperties doctor,
            AgentExperienceMemoryProperties memory,
            AgentLearningProperties learning,
            PostRunReviewProperties postRun,
            AgentSkillCuratorProperties curator
    ) {
        return new OrchestrationEffectiveConfiguration(
                workflow,
                new AgentArtifactStoreProperties(30, "0 23 4 * * *", 30),
                new AssistantEventStreamProperties(600, 60_000, 30, 100),
                doctor, memory, learning, postRun, curator,
                new SourceIngestionWorkerProperties(), new LegacySourceBackfillProperties());
    }

    private void invalid(Runnable action, String message) {
        assertThatThrownBy(action::run).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining(message);
    }

    @Configuration(proxyBeanMethods = false)
    @EnableConfigurationProperties({
            AgentWorkflowProperties.class,
            AgentArtifactStoreProperties.class,
            AssistantEventStreamProperties.class,
            AgentDoctorProperties.class,
            AgentExperienceMemoryProperties.class,
            AgentLearningProperties.class,
            PostRunReviewProperties.class,
            AgentSkillCuratorProperties.class,
            SourceIngestionWorkerProperties.class,
            LegacySourceBackfillProperties.class
    })
    static class BindingConfiguration {
        @Bean
        OrchestrationEffectiveConfiguration effectiveConfiguration(
                AgentWorkflowProperties workflow,
                AgentArtifactStoreProperties artifacts,
                AssistantEventStreamProperties events,
                AgentDoctorProperties doctor,
                AgentExperienceMemoryProperties memory,
                AgentLearningProperties learning,
                PostRunReviewProperties postRun,
                AgentSkillCuratorProperties skillCurator,
                SourceIngestionWorkerProperties worker,
                LegacySourceBackfillProperties backfill
        ) {
            return new OrchestrationEffectiveConfiguration(
                    workflow, artifacts, events, doctor, memory, learning, postRun, skillCurator, worker, backfill
            );
        }
    }
}
