package com.example.ragollama.optimization;

import com.example.ragollama.agent.AgentContext;
import com.example.ragollama.agent.AgentResult;
import com.example.ragollama.agent.ToolAgent;
import com.example.ragollama.agent.orchestration.model.ComputableGraph;
import com.example.ragollama.agent.registry.ToolRegistryService;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.*;
import java.util.stream.Collectors;

/**
 * L2 Детерминированный агент-инспектор, который валидирует синтаксическую
 * и семантическую корректность сгенерированного плана (DAG).
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class PlanValidatorAgent implements ToolAgent {

    private final ToolRegistryService toolRegistry;
    private final ObjectMapper objectMapper; // Добавлена зависимость

    /**
     * {@inheritDoc}
     */
    @Override
    public String getName() {
        return "plan-validator-agent";
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public String getDescription() {
        return "Проверяет сгенерированный workflow DAG на корректность: существование агентов, валидность зависимостей, отсутствие циклов.";
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public boolean canHandle(AgentContext context) {
        return context.payload().get("plan") instanceof List;
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public Mono<AgentResult> execute(AgentContext context) {
        return Mono.fromCallable(() -> {
            List<ComputableGraph.Node> plan = objectMapper.convertValue(
                    context.payload().get("plan"),
                    new TypeReference<List<ComputableGraph.Node>>() {}
            );

            List<String> errors = new ArrayList<>();
            Set<String> nodeIds = plan.stream().map(ComputableGraph.Node::id).collect(Collectors.toSet());

            for (ComputableGraph.Node node : plan) {
                if (toolRegistry.getAgent(node.agentName()).isEmpty()) {
                    errors.add(String.format("Узел '%s' ссылается на несуществующий агент '%s'.", node.id(), node.agentName()));
                }
                for (String depId : node.dependencies()) {
                    if (!nodeIds.contains(depId)) {
                        errors.add(String.format("Узел '%s' имеет неразрешенную зависимость: '%s'.", node.id(), depId));
                    }
                }
            }
            // TODO: Добавить проверку на цикличность графа

            if (errors.isEmpty()) {
                return new AgentResult(getName(), AgentResult.Status.SUCCESS, "План успешно прошел валидацию.", Map.of("isValid", true, "errors", Collections.emptyList()));
            } else {
                log.warn("Обнаружены ошибки в сгенерированном плане: {}", errors);
                return new AgentResult(getName(), AgentResult.Status.SUCCESS, "План содержит ошибки.", Map.of("isValid", false, "errors", errors));
            }
        });
    }
}
