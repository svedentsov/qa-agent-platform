package com.svedentsov.qa.agent.ci.domain;

import com.svedentsov.qa.agent.*;
import com.svedentsov.qa.agent.ci.tool.CiApiClient;
import com.svedentsov.qa.agent.config.CiProperties;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.Map;

@Slf4j
@Component
@Toolbox(name = "DeploymentTools", description = "Инструменты для управления развертываниями (откат, продвижение).")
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
        return "Запускает CI/CD задачу для отката последнего релиза на стабильную версию.";
    }

    @Override
    public boolean canHandle(AgentContext context) {
        return context.payload().containsKey("culpritCommitSha");
    }

    @Override
    public Mono<AgentResult> execute(AgentContext context) {
        String culpritCommitSha = (String) context.payload().get("culpritCommitSha");
        String jobName = ciProperties.rollbackJobName();
        log.info("DeploymentRollbackAgent: инициирован запуск отката. Проблемный коммит: {}", culpritCommitSha);
        Map<String, Object> parameters = Map.of("CULPRIT_COMMIT_SHA", culpritCommitSha);
        if (isDryRun(context.payload())) {
            return Mono.just(new AgentResult(
                    getName(),
                    AgentResult.Status.SUCCESS,
                    "Dry run: rollback job was planned but not triggered.",
                    Map.of(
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
                        "Задача отката '" + jobName + "' успешно запущена в CI/CD.",
                        Map.of("ciResponse", response)
                ));
    }

    private boolean isDryRun(Map<String, Object> payload) {
        Object value = payload.get("dryRun");
        return value instanceof Boolean bool ? bool : Boolean.parseBoolean(String.valueOf(value));
    }
}
