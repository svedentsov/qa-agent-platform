package com.svedentsov.qa.agent.pipelines.executive;

import com.svedentsov.qa.agent.AgentPipeline;
import com.svedentsov.qa.agent.QaAgent;
import com.svedentsov.qa.agent.feedback.domain.UserFeedbackFetcherAgent;
import com.svedentsov.qa.agent.strategy.domain.ProductPortfolioStrategistAgent;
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
