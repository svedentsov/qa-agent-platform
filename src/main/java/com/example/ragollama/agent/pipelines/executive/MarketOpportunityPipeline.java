package com.example.ragollama.agent.pipelines.executive;

import com.example.ragollama.agent.AgentPipeline;
import com.example.ragollama.agent.QaAgent;
import com.example.ragollama.agent.strategy.domain.FeatureGapAnalysisAgent;
import com.example.ragollama.crawler.web.WebCrawlerAgent;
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
