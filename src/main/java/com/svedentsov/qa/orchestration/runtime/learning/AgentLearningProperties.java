package com.svedentsov.qa.orchestration.runtime.learning;

import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Rollout flags and thresholds for the evidence-based agent learning loop.
 */
@Getter
@Setter
@ConfigurationProperties(prefix = "app.agent-learning")
public class AgentLearningProperties {

    private boolean enabled = false;
    private boolean candidatesEnabled = false;
    private boolean evaluationRequiredForPromotion = true;
    private boolean canaryEnabled = false;
    private boolean autoPromotionEnabled = false;
    private int maxEvaluationTrajectories = 50;
    private int minimumEvidenceTrajectories = 10;
    private double minimumScoreDelta = 0.03d;
}

