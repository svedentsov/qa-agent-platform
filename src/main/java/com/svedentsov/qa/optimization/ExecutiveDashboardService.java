package com.svedentsov.qa.optimization;

import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.agent.AgentPipelineExecutionService;
import com.svedentsov.qa.agent.AgentResult;
import com.svedentsov.qa.agent.executive.model.*;
import com.svedentsov.qa.agent.strategy.model.PortfolioStrategyReport;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.util.List;

@Slf4j
@Service
public class ExecutiveDashboardService {

    private final AgentPipelineExecutionService orchestratorService;

    public ExecutiveDashboardService(@Lazy AgentPipelineExecutionService orchestratorService) {
        this.orchestratorService = orchestratorService;
    }

    public Mono<ExecutiveDashboard> generateDashboard(AgentContext context) {
        log.info("Запуск генерации полного Executive Dashboard...");

        Mono<List<AgentResult>> healthMono = orchestratorService.runPipeline("executive-governor-pipeline", context);
        Mono<List<AgentResult>> velocityMono = orchestratorService.runPipeline("engineering-velocity-pipeline", context);
        Mono<List<AgentResult>> productMono = orchestratorService.runPipeline("product-strategy-pipeline", context);
        Mono<List<AgentResult>> financialMono = orchestratorService.runPipeline("financial-roi-analysis-pipeline", context);
        Mono<List<AgentResult>> architectureMono = orchestratorService.runPipeline("architectural-evolution-pipeline", context);

        return Mono.zip(healthMono, velocityMono, productMono, financialMono, architectureMono)
                .map(tuple -> {
                    log.info("Все губернаторские конвейеры завершили работу. Сборка дашборда...");

                    return ExecutiveDashboard.builder()
                            .portfolioHealth(extractReport(tuple.getT1(), "portfolioStrategyReport", PortfolioStrategyReport.class))
                            .engineeringVelocity(extractReport(tuple.getT2(), "engineeringEfficiencyReport", EngineeringEfficiencyReport.class))
                            .productStrategy(extractReport(tuple.getT3(), "productStrategyReport", ProductStrategyReport.class))
                            .financialRoiReport(extractReport(tuple.getT4(), "financialRoiReport", FinancialRoiReport.class))
                            .architecturalHealth(extractReport(tuple.getT5(), "architecturalHealthReport", ArchitecturalHealthReport.class))
                            .build();
                });
    }

    private <T> T extractReport(List<AgentResult> results, String detailKey, Class<T> clazz) {
        try {
            if (results == null || results.isEmpty() || results.getLast().details() == null) {
                log.warn("Конвейер не вернул результатов или деталей для ключа '{}'", detailKey);
                return null;
            }
            Object reportData = results.getLast().details().get(detailKey);
            return clazz.isInstance(reportData) ? clazz.cast(reportData) : null;
        } catch (Exception e) {
            log.error("Не удалось извлечь отчет '{}' из результатов агента", detailKey, e);
            return null;
        }
    }
}
