package com.svedentsov.qa.agent.testanalysis.domain;

import com.svedentsov.qa.agent.AgentCategory;
import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.agent.AgentLevel;
import com.svedentsov.qa.agent.AgentMetadata;
import com.svedentsov.qa.agent.AgentResult;
import com.svedentsov.qa.agent.ToolAgent;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

@Component
@AgentMetadata(
        level = AgentLevel.L3,
        category = AgentCategory.TESTING,
        tags = {"test-report", "qa-reporting", "summary"},
        riskLevel = "LOW"
)
public class TestReportGeneratorAgent implements ToolAgent {

    @Override
    public String getName() {
        return "test-report-generator";
    }

    @Override
    public String getDescription() {
        return "Генерирует краткий отчет по результатам тестирования.";
    }

    @Override
    public boolean canHandle(AgentContext context) {
        Object value = payload(context).get("testResults");
        return value instanceof List<?> list && !list.isEmpty();
    }

    @Override
    public Mono<AgentResult> execute(AgentContext context) {
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> testResults = (List<Map<String, Object>>) payload(context).get("testResults");

        long passed = count(testResults, "PASSED", "PASS", "SUCCESS");
        long failed = count(testResults, "FAILED", "FAIL", "ERROR");
        long skipped = count(testResults, "SKIPPED", "SKIP");
        long total = testResults.size();
        String risk = failed > 0 ? "HIGH" : skipped > 0 ? "MEDIUM" : "LOW";

        Map<String, Object> report = Map.of(
                "total", total,
                "passed", passed,
                "failed", failed,
                "skipped", skipped,
                "risk", risk,
                "recommendation", failed > 0
                        ? "Не выпускать без анализа failed tests и ретеста."
                        : "Регрессия выглядит готовой к следующему quality gate."
        );
        return Mono.just(new AgentResult(
                getName(),
                AgentResult.Status.SUCCESS,
                "Отчет по тестированию подготовлен: total=" + total + ", failed=" + failed + ".",
                Map.of("testReport", report)
        ));
    }

    private long count(List<Map<String, Object>> results, String... statuses) {
        List<String> expected = List.of(statuses);
        return results.stream()
                .map(item -> Objects.toString(item.get("status"), "").trim().toUpperCase(Locale.ROOT))
                .filter(expected::contains)
                .count();
    }

    private Map<String, Object> payload(AgentContext context) {
        return context == null || context.payload() == null ? Map.of() : context.payload();
    }
}
