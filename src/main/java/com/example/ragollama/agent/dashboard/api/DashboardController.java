package com.example.ragollama.agent.dashboard.api;

import com.example.ragollama.agent.AgentContext;
import com.example.ragollama.agent.AgentResult;
import com.example.ragollama.agent.dashboard.model.QaDashboard;
import com.example.ragollama.agent.strategy.domain.FederatedInsightsAgent;
import com.example.ragollama.optimization.QaCommandCenterService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Mono;

import java.util.Map;

@RestController
@RequestMapping("/api/v1/dashboard")
@RequiredArgsConstructor
@Tag(name = "QA Command Center", description = "API для получения сводных аналитических дашбордов")
public class DashboardController {

    private final QaCommandCenterService commandCenterService;
    private final FederatedInsightsAgent federatedInsightsAgent;

    @GetMapping("/qa-overview")
    @Operation(summary = "Получить сводный QA-дашборд для изменений")
    public Mono<QaDashboard> getQaOverview(
            @RequestParam(defaultValue = "main") String baseRef,
            @RequestParam String headRef) {
        return commandCenterService.generateDashboard(baseRef, headRef);
    }

    @GetMapping("/federated-overview")
    @Operation(summary = "Получить сводный стратегический отчет по всем проектам (Federated)")
    public Mono<AgentResult> getFederatedOverview() {
        return federatedInsightsAgent.execute(new AgentContext(Map.of()));
    }
}
