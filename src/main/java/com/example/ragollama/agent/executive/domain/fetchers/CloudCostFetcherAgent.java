package com.example.ragollama.agent.executive.domain.fetchers;

import com.example.ragollama.agent.*;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.Map;

@Slf4j
@Component
@AgentMetadata(level = AgentLevel.L2)
@RequiredArgsConstructor
public class CloudCostFetcherAgent implements ToolAgent {
    @Override
    public String getName() {
        return "cloud-cost-fetcher";
    }

    @Override
    public String getDescription() {
        return "Собирает данные о затратах на облачную инфраструктуру.";
    }

    @Override
    public boolean canHandle(AgentContext context) {
        return true; // Агент не требует специфических входных данных
    }

    @Override
    public Mono<AgentResult> execute(AgentContext context) {
        return Mono.fromCallable(() -> {
            log.info("Сбор mock-данных о затратах на инфраструктуру...");
            // Имитация данных о месячных затратах в USD
            Map<String, Double> cloudCosts = Map.of(
                    "rag-ollama-service-compute", 1250.75,
                    "postgres-db-instance", 450.20,
                    "neo4j-db-instance", 300.00,
                    "rabbitmq-cluster", 150.50
            );
            return new AgentResult(getName(), AgentResult.Status.SUCCESS, "Данные о затратах на инфраструктуру собраны.", Map.of("cloudCosts", cloudCosts));
        });
    }
}
