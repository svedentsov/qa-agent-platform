package com.svedentsov.qa.agent.ci.domain;

import com.svedentsov.qa.agent.AgentCategory;
import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.agent.AgentLevel;
import com.svedentsov.qa.agent.AgentMetadata;
import com.svedentsov.qa.agent.AgentResult;
import com.svedentsov.qa.agent.ToolAgent;
import com.svedentsov.qa.agent.Toolbox;
import com.svedentsov.qa.agent.ci.tool.CiApiClient;
import com.svedentsov.qa.agent.config.CiProperties;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.Map;

@Slf4j
@Component
@Toolbox(name = "DeploymentTools", description = "Deployment management tools: rollback and promote.")
@AgentMetadata(level = AgentLevel.L2, category = AgentCategory.INFRASTRUCTURE, tags = {"deployment", "rollback", "ci-cd", "release"})
@RequiredArgsConstructor
public class DeploymentRollbackAgent implements ToolAgent {

    private final CiApiClient ciApiClient;
    private final CiProperties ciProperties;

    @Override
    public String getName() {
        return "deployment-rollback";
    }

    @Override
    public String getDescription() {
        return "Triggers a CI/CD rollback job for the last canary or release deployment.";
    }

    @Override
    public boolean canHandle(AgentContext context) {
        return context.payload().containsKey("culpritCommitSha");
    }

    @Override
    public Mono<AgentResult> execute(AgentContext context) {
        String culpritCommitSha = String.valueOf(context.payload().get("culpritCommitSha"));
        String jobName = ciProperties.rollbackJobName();
        String source = ciApiClient.resolveJobSource();
        Map<String, Object> parameters = Map.of("CULPRIT_COMMIT_SHA", culpritCommitSha);
        log.info("DeploymentRollbackAgent: triggering rollback source={}, jobName={}, culpritCommitSha={}",
                source, jobName, culpritCommitSha);

        if (isDryRun(context.payload())) {
            return Mono.just(new AgentResult(
                    getName(),
                    AgentResult.Status.SUCCESS,
                    "Dry run: rollback job was planned but not triggered.",
                    Map.of(
                            "source", source,
                            "jobName", jobName,
                            "parameters", parameters,
                            "dryRun", true
                    )
            ));
        }
        return ciApiClient.triggerJob(jobName, parameters)
                .map(response -> new AgentResult(
                        getName(),
                        AgentResult.Status.SUCCESS,
                        "Rollback job triggered: source=%s, jobName=%s".formatted(source, jobName),
                        Map.of(
                                "source", source,
                                "jobName", jobName,
                                "parameters", parameters,
                                "ciResponse", response
                        )
                ));
    }

    private boolean isDryRun(Map<String, Object> payload) {
        Object value = payload.get("dryRun");
        return value instanceof Boolean bool ? bool : Boolean.parseBoolean(String.valueOf(value));
    }
}
