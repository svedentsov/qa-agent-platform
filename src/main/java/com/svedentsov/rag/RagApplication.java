package com.svedentsov.rag;

import com.svedentsov.rag.agent.config.*;
import com.svedentsov.rag.crawler.confluence.ConfluenceProperties;
import com.svedentsov.rag.evaluation.EvaluationProperties;
import com.svedentsov.rag.ingestion.IngestionProperties;
import com.svedentsov.rag.optimization.IndexOptimizerProperties;
import com.svedentsov.rag.rag.domain.reranking.RerankingProperties;
import com.svedentsov.rag.rag.retrieval.RetrievalProperties;
import com.svedentsov.rag.shared.config.properties.*;
import com.svedentsov.rag.shared.llm.LlmRouterService;
import com.svedentsov.rag.shared.processing.PiiRedactionService;
import com.svedentsov.rag.web.infrastructure.config.FileManagerProperties;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.cache.annotation.EnableCaching;
import org.springframework.data.r2dbc.repository.config.EnableR2dbcRepositories;
import org.springframework.scheduling.annotation.EnableAsync;
import org.springframework.scheduling.annotation.EnableScheduling;

@SpringBootApplication
@EnableCaching
@EnableAsync
@EnableScheduling
@EnableR2dbcRepositories(basePackages = {"com.svedentsov.rag"})
@EnableConfigurationProperties({
        AppProperties.class,
        ExecutorProperties.class,
        RetrievalProperties.class,
        RerankingProperties.class,
        IngestionProperties.class,
        EvaluationProperties.class,
        ConfluenceProperties.class,
        JiraProperties.class,
        GitProperties.class,
        PiiRedactionService.PiiRedactionProperties.class,
        LlmRouterService.LlmProperties.class,
        IndexOptimizerProperties.class,
        CiProperties.class,
        Neo4jProperties.class,
        FlakinessProperties.class,
        CostProperties.class,
        FederationProperties.class,
        KnowledgeDomainProperties.class,
        QuotaProperties.class,
        FileManagerProperties.class,
        GitHubProperties.class,
        RateLimitingProperties.class,
        AccessibilityScannerProperties.class})
public class RagApplication {
    public static void main(String[] args) {
        SpringApplication.run(RagApplication.class, args);
    }
}
