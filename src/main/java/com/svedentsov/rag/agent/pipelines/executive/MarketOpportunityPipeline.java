package com.svedentsov.rag.agent.pipelines.executive;

import com.svedentsov.rag.agent.AgentPipeline;
import com.svedentsov.rag.agent.QaAgent;
import com.svedentsov.rag.agent.strategy.domain.FeatureGapAnalysisAgent;
import com.svedentsov.rag.crawler.web.WebCrawlerAgent;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.List;

@Component
@RequiredArgsConstructor
public class MarketOpportunityPipeline implements AgentPipeline {

    private final WebCrawlerAgent webCrawler;
    private final FeatureGapAnalysisAgent featureGapAnalyzer;

    @Override
    public String getName() {
        return "market-opportunity-pipeline";
    }

    @Override
    public List<List<QaAgent>> getStages() {
        return List.of(
                List.of(webCrawler),
                List.of(featureGapAnalyzer)
        );
    }
}
