package com.svedentsov.qa;

import com.svedentsov.qa.agent.config.*;
import com.svedentsov.qa.crawler.confluence.ConfluenceProperties;
import com.svedentsov.qa.agenttesting.agent.config.AiAgentTestingExecutionProperties;
import com.svedentsov.qa.evaluation.EvaluationProperties;
import com.svedentsov.qa.ingestion.IngestionProperties;
import com.svedentsov.qa.optimization.IndexOptimizerProperties;
import com.svedentsov.qa.orchestration.config.AgentWorkflowProperties;
import com.svedentsov.qa.orchestration.doctor.AgentDoctorProperties;
import com.svedentsov.qa.orchestration.memory.AgentExperienceMemoryProperties;
import com.svedentsov.qa.orchestration.runtime.learning.AgentLearningProperties;
import com.svedentsov.qa.orchestration.runtime.postrun.PostRunReviewProperties;
import com.svedentsov.qa.orchestration.skillcurator.AgentSkillCuratorProperties;
import com.svedentsov.qa.rag.domain.reranking.RerankingProperties;
import com.svedentsov.qa.rag.retrieval.RetrievalProperties;
import com.svedentsov.qa.shared.config.properties.*;
import com.svedentsov.qa.shared.llm.LlmRouterService;
import com.svedentsov.qa.shared.processing.PiiRedactionService;
import com.svedentsov.qa.web.infrastructure.config.FileManagerProperties;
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
@EnableR2dbcRepositories(basePackages = {"com.svedentsov.qa"})
@EnableConfigurationProperties({
        AppProperties.class,
        ExecutorProperties.class,
        AiAgentTestingExecutionProperties.class,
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
        AgentWorkflowProperties.class,
        AgentDoctorProperties.class,
        AgentExperienceMemoryProperties.class,
        AgentLearningProperties.class,
        PostRunReviewProperties.class,
        AgentSkillCuratorProperties.class,
        FileManagerProperties.class,
        GitHubProperties.class,
        RateLimitingProperties.class,
        AccessibilityScannerProperties.class})
public class Application {
    public static void main(String[] args) {
        SpringApplication.run(Application.class, args);
    }
}
