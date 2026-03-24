package com.svedentsov.rag.agent.pipelines.executive;

import com.svedentsov.rag.agent.AgentPipeline;
import com.svedentsov.rag.agent.QaAgent;
import com.svedentsov.rag.agent.feedback.domain.UserFeedbackFetcherAgent;
import com.svedentsov.rag.agent.strategy.domain.ProductPortfolioStrategistAgent;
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
