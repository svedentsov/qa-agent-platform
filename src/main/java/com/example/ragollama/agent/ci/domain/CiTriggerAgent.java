package com.example.ragollama.agent.ci.domain;

import com.example.ragollama.agent.*;
import com.example.ragollama.agent.ci.tool.CiApiClient;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.Map;

@Slf4j
@Component
@AgentMetadata(level = AgentLevel.L2, category = AgentCategory.INFRASTRUCTURE, tags = {"ci-cd", "jenkins", "pipeline", "automation"})
@RequiredArgsConstructor
public class CiTriggerAgent implements ToolAgent {

    private final CiApiClient ciApiClient;

    @Override
    public String getName() {
        return "ci-trigger";
    }

    @Override
    public String getDescription() {
        return "Запускает задачу в CI/CD системе (например, Jenkins, GitHub Actions) с заданными параметрами.";
    }

    @Override
    public boolean canHandle(AgentContext context) {
        return context.payload().containsKey("jobName");
    }

    @Override
    public boolean requiresApproval() {
        return true;
    }

    @Override
    @SuppressWarnings("unchecked")
    public Mono<AgentResult> execute(AgentContext context) {
        String jobName = (String) context.payload().get("jobName");
        Map<String, Object> parameters = (Map<String, Object>) context.payload()
                .getOrDefault("parameters", Map.of());

        log.info("CiTriggerAgent: инициирован запуск CI-задачи '{}' с параметрами: {}", jobName, parameters);

        return ciApiClient.triggerJob(jobName, parameters)
                .map(response -> new AgentResult(
                        getName(),
                        AgentResult.Status.SUCCESS,
                        "Задача '" + jobName + "' успешно запущена в CI/CD. Ответ системы: " + response,
                        Map.of("ciResponse", response)
                ));
    }
}
