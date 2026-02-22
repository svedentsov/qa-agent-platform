package com.example.ragollama.agent.pipelines.executive;

import com.example.ragollama.agent.AgentPipeline;
import com.example.ragollama.agent.QaAgent;
import com.example.ragollama.agent.feedback.domain.UserFeedbackFetcherAgent;
import com.example.ragollama.agent.strategy.domain.ProductPortfolioStrategistAgent;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.List;

@Component
@RequiredArgsConstructor
public class ProductStrategyPipeline implements AgentPipeline {

    private final UserFeedbackFetcherAgent userFeedbackFetcher;
    private final ProductPortfolioStrategistAgent strategist;

    @Override
    public String getName() {
        return "product-strategy-pipeline";
    }

    @Override
    public List<List<QaAgent>> getStages() {
        return List.of(
                List.of(userFeedbackFetcher),
                List.of(strategist)
        );
    }
}
