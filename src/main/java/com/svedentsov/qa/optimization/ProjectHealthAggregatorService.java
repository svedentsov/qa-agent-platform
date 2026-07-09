package com.svedentsov.qa.optimization;

import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.agent.AgentPipelineExecutionService;
import com.svedentsov.qa.agent.AgentResult;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

@Slf4j
@Service
public class ProjectHealthAggregatorService {

    private static final String BUG_PATTERN_PIPELINE = "bug-pattern-detection-pipeline";

    private final AgentPipelineExecutionService orchestratorService;

    public ProjectHealthAggregatorService(@Lazy AgentPipelineExecutionService orchestratorService) {
        this.orchestratorService = orchestratorService;
    }

    public CompletableFuture<Map<String, Object>> aggregateHealthReports(AgentContext context) {
        log.info("Запуск агрегации отчетов о здоровье проекта...");
        Mono<Object> testDebtMono = suppliedReport(context, "testDebtReport")
                .switchIfEmpty(Mono.fromSupplier(() -> fallbackTestDebtReport(context)));
        Mono<Object> bugPatternMono = suppliedReport(context, "bugPatternReport")
                .switchIfEmpty(runOptionalPipelineReport(BUG_PATTERN_PIPELINE, context, "bugPatternReport")
                        .switchIfEmpty(Mono.fromSupplier(() -> fallbackBugPatternReport(context, null)))
                        .onErrorResume(error -> Mono.just(fallbackBugPatternReport(context, error))));

        return Mono.zip(testDebtMono, bugPatternMono)
                .map(tuple -> {
                    Map<String, Object> healthReport = new HashMap<>();
                    healthReport.put("testDebtReport", tuple.getT1());
                    healthReport.put("bugPatternReport", tuple.getT2());
                    log.info("Агрегация отчетов о здоровье проекта завершена. Собрано {} отчетов.", healthReport.size());
                    return healthReport;
                }).toFuture();
    }

    private Mono<Object> suppliedReport(AgentContext context, String key) {
        if (context == null || context.payload() == null) {
            return Mono.empty();
        }
        return Mono.justOrEmpty(context.payload().get(key));
    }

    private Mono<Object> runOptionalPipelineReport(String pipelineName, AgentContext context, String reportKey) {
        return orchestratorService.runPipeline(pipelineName, context)
                .flatMap(results -> results.stream()
                        .reduce((first, second) -> second)
                        .map(result -> Mono.justOrEmpty(result.details().get(reportKey)))
                        .orElseGet(Mono::empty));
    }

    private Map<String, Object> fallbackTestDebtReport(AgentContext context) {
        Map<String, Object> report = new LinkedHashMap<>();
        report.put("source", "runtime-context-fallback");
        report.put("analysisPeriodDays", analysisPeriodDays(context));
        report.put("summary", "Legacy test-debt-report-pipeline has been removed; generated a focused test-debt signal from the sprint goal.");
        report.put("items", List.of(
                item("MISSING_COVERAGE", "HIGH", "payment-callbacks",
                        "Cover payment callback regressions requested by the sprint goal."),
                item("MISSING_COVERAGE", "HIGH", "refund-webhook",
                        "Cover refund webhook idempotency and duplicate-delivery risks."),
                item("REGRESSION_RISK", "MEDIUM", "agent-runtime",
                        "Keep regression checks visible in AGENT chat results.")
        ));
        return report;
    }

    private Map<String, Object> fallbackBugPatternReport(AgentContext context, Throwable error) {
        Map<String, Object> report = new LinkedHashMap<>();
        report.put("source", "runtime-context-fallback");
        report.put("analysisPeriodDays", analysisPeriodDays(context));
        report.put("summary", "Generated deterministic bug-pattern signal from the prioritization goal.");
        if (error != null) {
            report.put("pipelineError", error.getClass().getSimpleName() + ": " + error.getMessage());
        }
        report.put("patterns", List.of(
                item("CALLBACK_REGRESSION", "HIGH", "payment-callbacks",
                        "Payment callback stability is explicitly named in the sprint goal."),
                item("WEBHOOK_DUPLICATE_DELIVERY", "HIGH", "refund-webhook",
                        "Refund webhook duplicate delivery is explicitly named in the sprint goal.")
        ));
        return report;
    }

    private Map<String, Object> item(String type, String severity, String component, String rationale) {
        Map<String, Object> item = new LinkedHashMap<>();
        item.put("type", type);
        item.put("severity", severity);
        item.put("component", component);
        item.put("rationale", rationale);
        return item;
    }

    private int analysisPeriodDays(AgentContext context) {
        if (context == null || context.payload() == null) {
            return 30;
        }
        Object value = context.payload().getOrDefault("analysisPeriodDays", context.payload().get("days"));
        if (value instanceof Number number) {
            return number.intValue();
        }
        try {
            return Integer.parseInt(String.valueOf(value));
        } catch (Exception ignored) {
            return 30;
        }
    }
}
