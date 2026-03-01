package com.example.ragollama.tms.application.service.agents;

import com.example.ragollama.agent.AgentCategory;
import com.example.ragollama.agent.AgentContext;
import com.example.ragollama.agent.AgentLevel;
import com.example.ragollama.agent.AgentMetadata;
import com.example.ragollama.agent.AgentResult;
import com.example.ragollama.agent.analytics.domain.AnalyticsService;
import com.example.ragollama.agent.testanalysis.domain.FlakinessTrackerAgent;
import com.example.ragollama.agent.testanalysis.model.FlakinessReport;
import com.example.ragollama.shared.llm.ModelCapability;
import com.example.ragollama.shared.llm.UnifiedLlmClient;
import com.example.ragollama.tms.application.service.AgentCollaborationEventService;
import com.example.ragollama.tms.domain.model.DebtType;
import com.example.ragollama.tms.domain.model.TestDebtItem;
import com.example.ragollama.tms.domain.model.TestDebtReport;
import com.example.ragollama.tms.domain.model.TestDebtSeverity;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * L3 Specialist Agent для анализа тестового техдолга.
 * Анализирует различные источники и составляет комплексный отчет о тестовом техническом долге.
 * 
 * Мигрирован на UnifiedLlmClient для унифицированных LLM вызовов.
 */
@Slf4j
@Component
@AgentMetadata(
        level = AgentLevel.L3, 
        category = AgentCategory.TESTING, 
        tags = {"test-debt", "technical-debt", "flaky-tests", "analysis"},
        categories = {"TESTING", "TECH_DEBT"},
        requiresApproval = false
)
public class TestDebtAnalyzerAgent extends TestCaseAgent {

    private final AnalyticsService analyticsService;
    private final FlakinessTrackerAgent flakinessTrackerAgent;
    private final UnifiedLlmClient llmClient;
    private final ObjectMapper objectMapper;

    public TestDebtAnalyzerAgent(
            AgentCollaborationEventService eventService,
            AnalyticsService analyticsService,
            FlakinessTrackerAgent flakinessTrackerAgent,
            UnifiedLlmClient llmClient,
            ObjectMapper objectMapper) {
        super(eventService);
        this.analyticsService = analyticsService;
        this.flakinessTrackerAgent = flakinessTrackerAgent;
        this.llmClient = llmClient;
        this.objectMapper = objectMapper;
    }

    @Override
    public AgentMetadata getMetadata() {
        return this.getClass().getAnnotation(AgentMetadata.class);
    }

    @Override
    protected Mono<AgentResult> doExecute(AgentContext context) {
        Mono<List<TestDebtItem>> flakyTestsMono = findFlakyTests(context);
        Mono<List<TestDebtItem>> slowTestsMono = findSlowTests();

        return Mono.zip(flakyTestsMono, slowTestsMono)
                .flatMap(tuple -> {
                    List<TestDebtItem> allItems = new ArrayList<>();
                    allItems.addAll(tuple.getT1());
                    allItems.addAll(tuple.getT2());

                    if (allItems.isEmpty()) {
                        return Mono.just(new AgentResult(getName(), AgentResult.Status.SUCCESS, "Тестовый технический долг не обнаружен.", Map.of()));
                    }

                    try {
                        String debtJson = objectMapper.writerWithDefaultPrettyPrinter().writeValueAsString(allItems);
                        return llmClient.callWithTemplate("test-debt-summary", Map.of("debtItemsJson", debtJson), ModelCapability.BALANCED)
                                .map(summary -> {
                                    TestDebtReport report = new TestDebtReport(summary, allItems);
                                    return new AgentResult(getName(), AgentResult.Status.SUCCESS, "Отчет о тестовом техдолге успешно сгенерирован.", Map.of("testDebtReport", report));
                                });
                    } catch (JsonProcessingException e) {
                        return Mono.just(AgentResult.failure(getAgentName(), "Ошибка сериализации: " + e.getMessage()));
                    }
                });
    }

    private Mono<List<TestDebtItem>> findFlakyTests(AgentContext context) {
        return flakinessTrackerAgent.execute(context)
                .map(agentResult -> {
                    if (!agentResult.details().containsKey("flakinessReport")) {
                        return List.of();
                    }
                    FlakinessReport report = (FlakinessReport) agentResult.details().get("flakinessReport");
                    return report.flakyTests().stream()
                            .map(ft -> new TestDebtItem(
                                    DebtType.FLAKY_TEST,
                                    TestDebtSeverity.HIGH,
                                    ft.className() + "#" + ft.testName(),
                                    String.format("Тест падает в %.2f%% случаев.", ft.flakinessRate()),
                                    Map.of("failureRate", ft.flakinessRate(), "totalRuns", ft.totalRuns())
                            ))
                            .toList();
                });
    }

    private Mono<List<TestDebtItem>> findSlowTests() {
        return analyticsService.findSlowestTests(5)
                .map(st -> new TestDebtItem(
                        DebtType.SLOW_TEST,
                        TestDebtSeverity.MEDIUM,
                        st.className() + "#" + st.testName(),
                        String.format("Среднее время выполнения: %.2f мс.", st.averageDurationMs()),
                        Map.of("avgDurationMs", st.averageDurationMs())
                ))
                .collectList();
    }
}
