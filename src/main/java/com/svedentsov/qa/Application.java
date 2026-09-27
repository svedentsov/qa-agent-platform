package com.svedentsov.qa;

import com.svedentsov.qa.agent.config.*;
import com.svedentsov.qa.agent.orchestration.security.WorkflowAclProperties;
import com.svedentsov.qa.crawler.confluence.ConfluenceProperties;
import com.svedentsov.qa.agenttesting.agent.config.AiAgentTestingExecutionProperties;
import com.svedentsov.qa.evaluation.EvaluationProperties;
import com.svedentsov.qa.ingestion.IngestionProperties;
import com.svedentsov.qa.optimization.IndexOptimizerProperties;
import com.svedentsov.qa.orchestration.config.AgentWorkflowProperties;
import com.svedentsov.qa.orchestration.config.AgentArtifactStoreProperties;
import com.svedentsov.qa.orchestration.config.AssistantEventStreamProperties;
import com.svedentsov.qa.orchestration.doctor.AgentDoctorProperties;
import com.svedentsov.qa.orchestration.memory.AgentExperienceMemoryProperties;
import com.svedentsov.qa.orchestration.runtime.learning.AgentLearningProperties;
import com.svedentsov.qa.orchestration.runtime.postrun.PostRunReviewProperties;
import com.svedentsov.qa.orchestration.skillcurator.AgentSkillCuratorProperties;
import com.svedentsov.qa.pushquality.configuration.PushQualityModuleConfiguration;
import com.svedentsov.qa.pushquality.integration.platform.PushQualityPlatformAdaptersConfiguration;
import com.svedentsov.qa.rag.domain.reranking.RerankingProperties;
import com.svedentsov.qa.rag.retrieval.RetrievalProperties;
import com.svedentsov.qa.shared.config.properties.*;
import com.svedentsov.qa.shared.llm.LlmRouterService;
import com.svedentsov.qa.shared.processing.PiiRedactionService;
import com.svedentsov.qa.web.infrastructure.config.FileManagerProperties;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.SpringBootConfiguration;
import org.springframework.boot.autoconfigure.AutoConfigurationExcludeFilter;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.context.TypeExcludeFilter;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.FilterType;
import org.springframework.context.annotation.Import;
import org.springframework.cache.annotation.EnableCaching;
import org.springframework.scheduling.annotation.EnableAsync;
import org.springframework.scheduling.annotation.EnableScheduling;

@SpringBootConfiguration
@EnableAutoConfiguration
@ComponentScan(
        basePackages = "com.svedentsov.qa",
        excludeFilters = {
                @ComponentScan.Filter(
                        type = FilterType.CUSTOM,
                        classes = TypeExcludeFilter.class
                ),
                @ComponentScan.Filter(
                        type = FilterType.CUSTOM,
                        classes = AutoConfigurationExcludeFilter.class
                ),
                @ComponentScan.Filter(
                        type = FilterType.REGEX,
                        pattern = "com\\.svedentsov\\.qa\\.pushquality(?:\\..*)?"
                )
        }
)
@Import({
        PushQualityModuleConfiguration.class,
        PushQualityPlatformAdaptersConfiguration.class
})
@EnableCaching
@EnableAsync
@EnableScheduling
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
        AgentArtifactStoreProperties.class,
        AssistantEventStreamProperties.class,
        AgentDoctorProperties.class,
        AgentExperienceMemoryProperties.class,
        AgentLearningProperties.class,
        PostRunReviewProperties.class,
        AgentSkillCuratorProperties.class,
        FileManagerProperties.class,
        GitHubProperties.class,
        RateLimitingProperties.class,
        AccessibilityScannerProperties.class,
        WorkflowAclProperties.class})
public class Application {
    public static void main(String[] args) {
        ConfigurableApplicationContext context = SpringApplication.run(Application.class, args);
        if (context.getEnvironment().getProperty("app.security.iam.recovery.enabled", Boolean.class, false)) {
            System.exit(SpringApplication.exit(context));
        }
    }
}
