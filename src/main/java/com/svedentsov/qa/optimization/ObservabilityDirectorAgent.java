package com.svedentsov.qa.optimization;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.agent.AgentCategory;
import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.agent.AgentLevel;
import com.svedentsov.qa.agent.AgentMetadata;
import com.svedentsov.qa.agent.AgentResult;
import com.svedentsov.qa.agent.ToolAgent;
import com.svedentsov.qa.optimization.model.TraceAnalysisReport;
import com.svedentsov.qa.shared.exception.ProcessingException;
import com.svedentsov.qa.shared.llm.LlmClient;
import com.svedentsov.qa.shared.llm.ModelCapability;
import com.svedentsov.qa.shared.prompts.PromptService;
import com.svedentsov.qa.shared.util.JsonExtractorUtil;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.LinkedHashMap;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;

@Slf4j
@Component
@AgentMetadata(
        level = AgentLevel.L4,
        category = AgentCategory.PERFORMANCE,
        tags = {"observability", "distributed-tracing", "reliability", "performance"}
)
@RequiredArgsConstructor
public class ObservabilityDirectorAgent implements ToolAgent {

    private static final List<String> TRACE_SIGNAL_CODES = List.of(
            "recovered_failures",
            "recoverable_failures",
            "retry_successes",
            "successful_runs",
            "successful_replays",
            "replay_attempts",
            "runs_with_lineage",
            "evaluated_runs",
            "logged_decisions",
            "decisions",
            "responses_with_evidence",
            "responses",
            "correct_sources",
            "cited_sources",
            "traced_tool_calls",
            "tool_call_count",
            "runs_with_prompt_version",
            "requirement_link_count",
            "expected_link_count"
    );

    private final LlmClient llmClient;
    private final PromptService promptService;
    private final ObjectMapper objectMapper;
    private final JsonExtractorUtil jsonExtractorUtil;

    @Override
    public String getName() {
        return "observability-director";
    }

    @Override
    public String getDescription() {
        return "Анализирует данные распределенной трассировки и находит узкие места.";
    }

    @Override
    public boolean canHandle(AgentContext context) {
        return context.payload().containsKey("traceData");
    }

    @Override
    public Mono<AgentResult> execute(AgentContext context) {
        Object traceData = context.payload().get("traceData");
        Map<String, Object> exactTraceSignals = exactTraceSignals(context.payload().get("traceSignals"));

        try {
            String traceJson = objectMapper.writerWithDefaultPrettyPrinter().writeValueAsString(traceData);
            return promptService.renderAsync("observabilityDirectorPrompt", Map.of("trace_json", traceJson))
                    .flatMap(promptString -> llmClient.callChatWithTokenUsage(
                            new Prompt(promptString),
                            ModelCapability.BALANCED,
                            true,
                            false
                    ))
                    .map(usage -> toAgentResult(
                            withExactTraceMetrics(parseLlmResponse(usage.text()), traceData),
                            usage,
                            exactTraceSignals
                    ));

        } catch (JsonProcessingException e) {
            return Mono.error(new ProcessingException("Ошибка сериализации данных трассировки.", e));
        }
    }

    private AgentResult toAgentResult(
            TraceAnalysisReport report,
            LlmClient.TokenUsageResult usage,
            Map<String, Object> exactTraceSignals
    ) {
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("traceAnalysisReport", report);
        details.put("inputTokens", usage.promptTokens());
        details.put("outputTokens", usage.completionTokens());
        details.put("totalTokens", usage.totalTokens());
        if (usage.modelName() != null && !usage.modelName().isBlank()) {
            details.put("modelName", usage.modelName());
        }
        if (!exactTraceSignals.isEmpty()) {
            details.put("traceSignals", exactTraceSignals);
            details.putAll(exactTraceSignals);
        }
        return new AgentResult(
                getName(),
                AgentResult.Status.SUCCESS,
                fallbackSummary(report.summary(), "Trace analysis completed."),
                details
        );
    }

    private TraceAnalysisReport withExactTraceMetrics(TraceAnalysisReport report, Object traceData) {
        List<TraceSpan> spans = new ArrayList<>();
        collectTraceSpans(objectMapper.valueToTree(traceData), spans);
        if (spans.isEmpty()) {
            return new TraceAnalysisReport(
                    "В трассе нет спанов с корректным неотрицательным durationMillis.",
                    0,
                    null,
                    List.of(),
                    safeList(report.recommendations())
            );
        }

        long totalDuration = spans.stream()
                .mapToLong(TraceSpan::duration)
                .reduce(0L, ObservabilityDirectorAgent::saturatingAdd);
        TraceSpan bottleneck = spans.stream()
                .max(Comparator.comparingLong(TraceSpan::duration))
                .orElseThrow();
        double percentage = totalDuration == 0
                ? 0
                : (bottleneck.duration() * 100.0) / totalDuration;
        List<TraceAnalysisReport.PerformanceSpike> spikes = spans.stream()
                .filter(span -> span != bottleneck)
                .filter(span -> span.duration() > 500)
                .map(span -> new TraceAnalysisReport.PerformanceSpike(span.operationName(), span.duration()))
                .toList();
        String summary = String.format(
                Locale.ROOT,
                "Трасса содержит %d спанов общей длительностью %d мс. Основное узкое место — %s: %d мс (%.2f%%).",
                spans.size(),
                totalDuration,
                bottleneck.operationName(),
                bottleneck.duration(),
                percentage
        );
        return new TraceAnalysisReport(
                summary,
                totalDuration,
                new TraceAnalysisReport.Bottleneck(
                        bottleneck.operationName(),
                        bottleneck.duration(),
                        percentage
                ),
                spikes,
                safeList(report.recommendations())
        );
    }

    private void collectTraceSpans(JsonNode node, List<TraceSpan> target) {
        if (node == null || node.isNull()) {
            return;
        }
        if (node.isArray()) {
            node.forEach(child -> collectTraceSpans(child, target));
            return;
        }
        if (!node.isObject()) {
            return;
        }
        JsonNode durationNode = node.get("durationMillis");
        if (durationNode != null && durationNode.canConvertToLong()) {
            long duration = durationNode.longValue();
            if (duration >= 0) {
                target.add(new TraceSpan(
                        firstNonBlank(
                                textValue(node.get("operationName")),
                                textValue(node.get("spanName")),
                                textValue(node.get("name")),
                                "unnamed-span"
                        ),
                        duration
                ));
            }
        }
        node.fields().forEachRemaining(entry -> {
            if (!"durationMillis".equals(entry.getKey())) {
                collectTraceSpans(entry.getValue(), target);
            }
        });
    }

    private static long saturatingAdd(long left, long right) {
        if (right > 0 && left > Long.MAX_VALUE - right) {
            return Long.MAX_VALUE;
        }
        return left + right;
    }

    private String textValue(JsonNode value) {
        return value == null || !value.isTextual() ? null : value.textValue();
    }

    private String firstNonBlank(String... values) {
        for (String value : values) {
            if (value != null && !value.isBlank()) {
                return value;
            }
        }
        return null;
    }

    private <T> List<T> safeList(List<T> values) {
        return values == null ? List.of() : List.copyOf(values);
    }

    private Map<String, Object> exactTraceSignals(Object value) {
        if (!(value instanceof Map<?, ?> provided)) {
            return Map.of();
        }
        Map<String, Object> accepted = new LinkedHashMap<>();
        for (String signalCode : TRACE_SIGNAL_CODES) {
            Object candidate = provided.get(signalCode);
            if (!(candidate instanceof Number number)) {
                continue;
            }
            double numeric = number.doubleValue();
            if (Double.isFinite(numeric) && numeric >= 0) {
                accepted.put(signalCode, number);
            }
        }
        return accepted;
    }

    private TraceAnalysisReport parseLlmResponse(String jsonResponse) {
        try {
            String cleanedJson = jsonExtractorUtil.extractJsonBlock(jsonResponse);
            JsonNode root = objectMapper.readTree(cleanedJson);
            JsonNode reportNode = unwrapReportNode(root);
            return objectMapper.treeToValue(reportNode, TraceAnalysisReport.class);
        } catch (JsonProcessingException e) {
            throw new ProcessingException("ObservabilityDirectorAgent LLM вернул невалидный JSON.", e);
        }
    }
    private JsonNode unwrapReportNode(JsonNode root) {
        for (String field : java.util.List.of("traceAnalysisReport", "report", "analysis", "result", "data")) {
            JsonNode node = root.get(field);
            if (node != null && node.isObject()) {
                return node;
            }
        }
        return root;
    }

    private String fallbackSummary(String summary, String fallback) {
        return summary == null || summary.isBlank() ? fallback : summary;
    }

    private record TraceSpan(String operationName, long duration) {
    }
}
