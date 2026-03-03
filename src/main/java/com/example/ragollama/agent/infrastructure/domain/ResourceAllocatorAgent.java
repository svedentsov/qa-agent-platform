package com.example.ragollama.agent.infrastructure.domain;

import com.example.ragollama.agent.AgentCategory;
import com.example.ragollama.agent.AgentContext;
import com.example.ragollama.agent.AgentLevel;
import com.example.ragollama.agent.AgentMetadata;
import com.example.ragollama.agent.AgentResult;
import com.example.ragollama.agent.ToolAgent;
import com.example.ragollama.agent.Toolbox;
import com.example.ragollama.agent.infrastructure.model.ResourceAllocation;
import com.example.ragollama.agent.infrastructure.tools.ResourceOptimizer;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.Map;

/**
 * L2 Tool Agent для аллокации ресурсов.
 * Анализирует метрики и предлагает оптимальную конфигурацию ресурсов.
 */
@Slf4j
@Component
@Toolbox(name = "InfrastructureTools", description = "Инструменты для управления инфраструктурой.")
@AgentMetadata(level = AgentLevel.L2, category = AgentCategory.INFRASTRUCTURE, tags = {"resource-allocation", "optimization", "kubernetes", "cost"})
@RequiredArgsConstructor
public class ResourceAllocatorAgent implements ToolAgent {

    public static final String METRICS_KEY = "metrics";
    public static final String SERVICE_KEY = "service";
    public static final String ENVIRONMENT_KEY = "environment";
    public static final String CONSTRAINTS_KEY = "constraints";

    private final ResourceOptimizer resourceOptimizer;

    @Override
    public String getName() {
        return "resource-allocator";
    }

    @Override
    public String getDescription() {
        return "Анализирует метрики и предлагает оптимальную конфигурацию ресурсов.";
    }

    @Override
    public boolean canHandle(AgentContext context) {
        return context.payload().containsKey(METRICS_KEY) || 
               context.payload().containsKey(SERVICE_KEY);
    }

    @Override
    public Mono<AgentResult> execute(AgentContext context) {
        Map<String, Object> payload = context.payload();
        
        @SuppressWarnings("unchecked")
        Map<String, Object> metrics = (Map<String, Object>) payload.get(METRICS_KEY);
        String service = (String) payload.get(SERVICE_KEY);
        String environment = (String) payload.getOrDefault(ENVIRONMENT_KEY, "production");
        
        @SuppressWarnings("unchecked")
        Map<String, Object> constraints = (Map<String, Object>) payload.get(CONSTRAINTS_KEY);

        log.info("ResourceAllocatorAgent: оптимизация ресурсов для {} ({})", service, environment);

        return resourceOptimizer.optimize(metrics, service, environment, constraints)
                .map(allocation -> {
                    String summary = String.format("Рекомендуемая конфигурация для %s: CPU %s, Memory %s, replicas %d",
                            service,
                            allocation.getRecommendedCpu(),
                            allocation.getRecommendedMemory(),
                            allocation.getRecommendedReplicas());

                    log.info(summary);

                    return new AgentResult(
                            getName(),
                            AgentResult.Status.SUCCESS,
                            summary,
                            Map.of(
                                    "service", service != null ? service : "",
                                    "environment", environment,
                                    "recommendedCpu", allocation.getRecommendedCpu(),
                                    "recommendedMemory", allocation.getRecommendedMemory(),
                                    "recommendedReplicas", allocation.getRecommendedReplicas(),
                                    "currentCpu", allocation.getCurrentCpu() != null ? allocation.getCurrentCpu() : "",
                                    "currentMemory", allocation.getCurrentMemory() != null ? allocation.getCurrentMemory() : "",
                                    "estimatedCost", allocation.getEstimatedCost(),
                                    "savingsPercentage", allocation.getSavingsPercentage()
                            )
                    );
                })
                .onErrorResume(error -> {
                    log.error("Ошибка при оптимизации ресурсов: {}", error.getMessage());
                    return Mono.just(new AgentResult(
                            getName(),
                            AgentResult.Status.FAILURE,
                            "Ошибка при оптимизации ресурсов: " + error.getMessage(),
                            Map.of("error", error.getMessage())
                    ));
                });
    }
}