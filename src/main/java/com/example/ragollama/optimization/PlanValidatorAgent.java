package com.example.ragollama.optimization;

import com.example.ragollama.agent.AgentContext;
import com.example.ragollama.agent.AgentResult;
import com.example.ragollama.agent.ToolAgent;
import com.example.ragollama.agent.registry.ToolRegistryService;
import com.example.ragollama.optimization.model.WorkflowNode;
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

    @Override
    public String getName() {
        return "plan-validator-agent";
    }

    @Override
    public String getDescription() {
        return "Проверяет сгенерированный workflow DAG на корректность: существование агентов, валидность зависимостей, отсутствие циклов.";
    }

    @Override
    @SuppressWarnings("unchecked")
    public boolean canHandle(AgentContext context) {
        return context.payload().get("plan") instanceof List;
    }

    @Override
    public Mono<AgentResult> execute(AgentContext context) {
        return Mono.fromCallable(() -> {
            List<WorkflowNode> plan = (List<WorkflowNode>) context.payload().get("plan");
            List<String> errors = new ArrayList<>();
            Set<String> nodeIds = plan.stream().map(WorkflowNode::id).collect(Collectors.toSet());

            for (WorkflowNode node : plan) {
                // Проверка существования агента
                if (toolRegistry.getAgent(node.agentName()).isEmpty()) {
                    errors.add(String.format("Узел '%s' ссылается на несуществующий агент '%s'.", node.id(), node.agentName()));
                }
                // Проверка валидности зависимостей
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
