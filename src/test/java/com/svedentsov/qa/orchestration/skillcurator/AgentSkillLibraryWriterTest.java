package com.svedentsov.qa.orchestration.skillcurator;

import com.svedentsov.qa.skills.api.dto.SkillDtos.SkillDetailResponse;
import com.svedentsov.qa.skills.api.dto.SkillDtos.SkillSummaryResponse;
import com.svedentsov.qa.skills.api.dto.SkillDtos.SkillVersionResponse;
import com.svedentsov.qa.skills.application.SkillService;
import com.svedentsov.qa.skills.application.SkillValidationService;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AgentSkillLibraryWriterTest {

    private final SkillService skillService = mock(SkillService.class);
    private final SkillValidationService validationService = new SkillValidationService();

    @Test
    void rejectsProposalWithoutApproval() {
        AgentSkillCuratorProperties properties = new AgentSkillCuratorProperties();
        properties.setWriterEnabled(true);
        AgentSkillLibraryWriter writer = new AgentSkillLibraryWriter(skillService, validationService, properties);

        StepVerifier.create(writer.apply(proposal(ProposalStatus.READY_FOR_REVIEW), true))
                .expectErrorMatches(error -> error.getMessage().contains("Only APPROVED proposal can be applied"))
                .verify();
    }

    @Test
    void rejectsRealApplyWhenWriterFlagDisabled() {
        AgentSkillCuratorProperties properties = new AgentSkillCuratorProperties();
        properties.setWriterEnabled(false);
        AgentSkillLibraryWriter writer = new AgentSkillLibraryWriter(skillService, validationService, properties);

        StepVerifier.create(writer.apply(proposal(ProposalStatus.APPROVED), false))
                .expectErrorMatches(error -> error.getMessage().contains("writer is disabled"))
                .verify();
    }

    @Test
    void allowsDryRunForApprovedProposalWhenWriterFlagDisabled() {
        AgentSkillCuratorProperties properties = new AgentSkillCuratorProperties();
        properties.setWriterEnabled(false);
        AgentSkillLibraryWriter writer = new AgentSkillLibraryWriter(skillService, validationService, properties);

        StepVerifier.create(writer.apply(proposal(ProposalStatus.APPROVED), true))
                .expectNextMatches(result -> result.dryRun() && "dry_run_ok".equals(result.action()))
                .verifyComplete();
    }

    @Test
    void versionConflictBlocksApply() {
        AgentSkillCuratorProperties properties = new AgentSkillCuratorProperties();
        properties.setWriterEnabled(true);
        AgentSkillLibraryWriter writer = new AgentSkillLibraryWriter(skillService, validationService, properties);
        UUID targetSkillId = UUID.randomUUID();
        UUID reviewedVersionId = UUID.randomUUID();
        UUID currentVersionId = UUID.randomUUID();
        AgentSkillProposal proposal = proposal(
                ProposalStatus.APPROVED,
                ProposalAction.UPDATE,
                targetSkillId,
                reviewedVersionId
        );

        when(skillService.getSkill(targetSkillId)).thenReturn(Mono.just(skillDetail(targetSkillId, currentVersionId)));

        StepVerifier.create(writer.apply(proposal, false))
                .expectErrorMatches(error -> error.getMessage().contains("Target skill version changed"))
                .verify();
        verify(skillService, never()).createVersion(any(), any());
    }

    private AgentSkillProposal proposal(ProposalStatus status) {
        return proposal(status, ProposalAction.CREATE, null, null);
    }

    private AgentSkillProposal proposal(
            ProposalStatus status,
            ProposalAction action,
            UUID targetSkillId,
            UUID targetSkillVersionId
    ) {
        Instant now = Instant.parse("2026-07-03T00:00:00Z");
        SkillSafetyAssessment safety = new SkillSafetyAssessment(
                true,
                false,
                false,
                false,
                false,
                false,
                false,
                "SAFE_TO_PROPOSE",
                List.of(),
                List.of(),
                now
        );
        return new AgentSkillProposal(
                java.util.UUID.randomUUID(),
                java.util.UUID.randomUUID(),
                action,
                targetSkillId,
                targetSkillVersionId,
                "",
                "Reusable skill",
                "A reusable skill proposal.",
                """
                        ---
                        name: "Reusable skill"
                        description: "A reusable skill proposal."
                        version: "0.1.0"
                        ---

                        # Reusable skill

                        ## When to use
                        Use for similar tasks.
                        """,
                "CREATE",
                status,
                new SkillQualityScore(0.8, 1.0, 1.0, 0.8, 0.0, 0.8, 0.82, List.of()),
                new SkillReviewDecision(status, "tester", "ok", now),
                new SkillProvenance("tester", "agent", "trace", "task", List.of("trajectory:1"), "", "", "AGENT", "", now),
                safety,
                new SkillDuplicateAssessment(DuplicateRiskLevel.NONE, null, "", 0.0, "create_allowed", List.of()),
                null,
                null,
                Map.of(),
                now,
                now,
                null
        );
    }

    private SkillDetailResponse skillDetail(UUID skillId, UUID currentVersionId) {
        OffsetDateTime now = OffsetDateTime.parse("2026-07-03T00:00:00Z");
        SkillSummaryResponse summary = new SkillSummaryResponse(
                skillId,
                "reusable-skill",
                "Reusable skill",
                "Existing reusable skill.",
                "active",
                "workspace",
                "manual",
                "",
                "",
                currentVersionId,
                2,
                "hash",
                "valid",
                0,
                now,
                now
        );
        SkillVersionResponse version = new SkillVersionResponse(
                currentVersionId,
                skillId,
                2,
                "newer version",
                """
                        ---
                        name: "Reusable skill"
                        description: "Existing reusable skill."
                        version: "0.2.0"
                        ---

                        # Reusable skill
                        """,
                "hash",
                "valid",
                List.of(),
                now
        );
        return new SkillDetailResponse(summary, version, List.of(version), List.of(), List.of());
    }
}
