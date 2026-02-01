package com.example.ragollama.optimization;

import com.example.ragollama.agent.AgentContext;
import com.example.ragollama.agent.AgentOrchestratorService;
import com.example.ragollama.agent.AgentResult;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

@Slf4j
@Service
public class ProjectHealthAggregatorService {

    private final AgentOrchestratorService orchestratorService;

    public ProjectHealthAggregatorService(@Lazy AgentOrchestratorService orchestratorService) {
        this.orchestratorService = orchestratorService;
    }

    public CompletableFuture<Map<String, Object>> aggregateHealthReports(AgentContext context) {
        log.info("Запуск агрегации отчетов о здоровье проекта...");
        Mono<List<AgentResult>> testDebtMono = orchestratorService.invoke("test-debt-report-pipeline", context);
        Mono<List<AgentResult>> bugPatternMono = orchestratorService.invoke("bug-pattern-detection-pipeline", context);

        return Mono.zip(testDebtMono, bugPatternMono)
                .map(tuple -> {
                    Map<String, Object> healthReport = new HashMap<>();
                    tuple.getT1().stream()
                            .reduce((first, second) -> second)
                            .ifPresent(r -> healthReport.put("testDebtReport", r.details().get("testDebtReport")));

                    tuple.getT2().stream()
                            .reduce((first, second) -> second)
                            .ifPresent(r -> healthReport.put("bugPatternReport", r.details().get("bugPatternReport")));

                    log.info("Агрегация отчетов о здоровье проекта завершена. Собрано {} отчетов.", healthReport.size());
                    return healthReport;
                }).toFuture();
    }
}
