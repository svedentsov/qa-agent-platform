package com.example.ragollama.agent.testanalysis.domain;

import com.example.ragollama.agent.AgentContext;
import com.example.ragollama.agent.AgentResult;
import com.example.ragollama.agent.ToolAgent;
import com.example.ragollama.agent.analytics.domain.AnalyticsService;
import com.example.ragollama.shared.llm.LlmClient;
import com.example.ragollama.shared.llm.ModelCapability;
import com.example.ragollama.shared.prompts.PromptService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.Map;
import java.util.stream.Collectors;

/**
 * QA-агент, отвечающий за анализ исторических данных о тестовых прогонах.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class TestMetricsAnalyzerAgent implements ToolAgent {

    private final AnalyticsService analyticsService;
    private final LlmClient llmClient;
    private final PromptService promptService;

    /**
     * {@inheritDoc}
     */
    @Override
    public String getName() {
        return "test-metrics-analyzer";
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public String getDescription() {
        return "Анализирует исторические метрики тестов, выявляет тренды и генерирует отчет.";
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public boolean canHandle(AgentContext context) {
        return context.payload().containsKey("days");
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public Mono<AgentResult> execute(AgentContext context) {
        Integer days = (Integer) context.payload().get("days");
        return analyticsService.getDailyTestMetrics(days)
                .collectList()
                .flatMap(metrics -> {
                    if (metrics.isEmpty()) {
                        return Mono.just(new AgentResult(getName(), AgentResult.Status.SUCCESS, "Нет данных для анализа за указанный период.", Map.of()));
                    }

                    String dataForLlm = metrics.stream()
                            .map(m -> String.format("date: %s, failures: %d, total_tests: %d, pass_rate: %.2f%%",
                                    m.date(), m.totalFailures(), m.totalTests(), m.passRate()))
                            .collect(Collectors.joining("\n"));
                    return promptService.renderAsync("testTrendAnalyzerPrompt", Map.of("days", days, "metricsData", dataForLlm))
                            .flatMap(promptString -> llmClient.callChat(new Prompt(promptString), ModelCapability.BALANCED))
                            .map(tuple -> new AgentResult(
                                    getName(),
                                    AgentResult.Status.SUCCESS,
                                    "Анализ метрик тестирования завершен.",
                                    Map.of("analysisReport", tuple.getT1())
                            ));
                });
    }
}
