package com.svedentsov.qa.orchestration.runtime.learning;

/**
 * Хранит компактный набор данных Agent Learning Promotion Request, передаваемый внутри контура обучения agent runtime.
 */
public record AgentLearningPromotionRequest(
        String actor,
        String reason,
        AgentLearningPromotionMode promotionMode
) {

    public AgentLearningPromotionRequest {
        promotionMode = promotionMode == null ? AgentLearningPromotionMode.PROMOTE : promotionMode;
    }
}

