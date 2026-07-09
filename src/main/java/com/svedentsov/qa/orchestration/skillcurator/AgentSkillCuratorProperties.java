package com.svedentsov.qa.orchestration.skillcurator;

import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Feature flags и пороги качества для Agent Skill Curator.
 */
@Getter
@Setter
@ConfigurationProperties(prefix = "app.agent-skill-curator")
public class AgentSkillCuratorProperties {

    private boolean enabled = true;
    private boolean backgroundEnabled = false;
    private boolean autoProposalEnabled = true;
    private boolean writerEnabled = false;
    private boolean globalScopeApprovalRequired = true;
    private String cron = "0 17 * * * *";
    private int proposalLimitPerRun = 10;
    private int staleAfterDays = 45;
    private double readyOverallThreshold = 0.65;
    private double readyEvidenceThreshold = 0.45;
    private double mandatoryReviewSafetyThreshold = 0.85;
    private double nearDuplicateThreshold = 0.56;
    private double exactDuplicateThreshold = 0.82;
}
