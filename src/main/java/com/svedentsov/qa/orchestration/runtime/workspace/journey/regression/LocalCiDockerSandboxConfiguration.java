package com.svedentsov.qa.orchestration.runtime.workspace.journey.regression;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.orchestration.config.AgentArtifactStoreProperties;
import com.svedentsov.qa.orchestration.determinism.OrchestrationIdSource;
import com.svedentsov.qa.orchestration.determinism.OrchestrationTimeSource;
import com.svedentsov.qa.orchestration.runtime.workspace.AgentTaskWorkspaceRepository;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Creates J2 local CI only when the fail-closed Docker sandbox is explicitly configured. */
@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(
        name = "qa.orchestration.j2.docker-sandbox.enabled",
        havingValue = "true"
)
@EnableConfigurationProperties(LocalCiDockerSandboxProperties.class)
public class LocalCiDockerSandboxConfiguration {

    @Bean
    J2DockerSandbox j2DockerSandbox(
            LocalCiDockerSandboxProperties properties,
            ObjectMapper mapper
    ) {
        return new CliJ2DockerSandbox(properties, mapper);
    }

    @Bean
    @ConditionalOnMissingBean(RegressionCiGateway.class)
    RegressionCiGateway localGradleRegressionCiGateway(
            AgentTaskWorkspaceRepository workspaces,
            RegressionWorkspacePathPort paths,
            OrchestrationTimeSource timeSource,
            OrchestrationIdSource idSource,
            ObjectMapper mapper,
            AgentArtifactStoreProperties artifactStore,
            J2DockerSandbox sandbox
    ) {
        return new LocalGradleRegressionCiGateway(
                workspaces, paths, timeSource, idSource, mapper, artifactStore, sandbox);
    }
}
