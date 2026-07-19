package com.svedentsov.qa.orchestration.runtime.workspace.journey.defect;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.orchestration.determinism.OrchestrationTimeSource;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.r2dbc.core.DatabaseClient;

/** Durable platform issue tracker used unless an external tracker gateway is supplied. */
@Configuration(proxyBeanMethods = false)
public class J3LocalDefectTrackerConfiguration {

    @Bean
    @ConditionalOnProperty(
            prefix = "app.agent-workflow.defect-journey.local-tracker",
            name = "enabled",
            havingValue = "true",
            matchIfMissing = true)
    @ConditionalOnBean(DefectProtectedArtifactContentPort.class)
    @ConditionalOnMissingBean(DefectTrackerGateway.class)
    DefectTrackerGateway platformIssueDefectTrackerGateway(
            DatabaseClient databaseClient,
            OrchestrationTimeSource timeSource,
            ObjectMapper objectMapper,
            DefectProtectedArtifactContentPort artifactContentPort
    ) {
        return new PlatformIssueDefectTrackerGateway(
                databaseClient, timeSource, objectMapper, artifactContentPort);
    }
}
