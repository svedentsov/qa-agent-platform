package com.example.ragollama.agent.analytics.domain;

import com.example.ragollama.agent.*;
import com.example.ragollama.agent.analytics.model.DistributedTrace;
import com.example.ragollama.agent.analytics.model.TraceSpan;
import com.example.ragollama.agent.analytics.tools.TraceCollectorClient;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.Map;

/**
 * L2 Tool Agent для сбора данных распределённой трассировки.
 * Собирает трейсы для заданного requestId из системы мониторинга.
 */
@Slf4j
@Component
@Toolbox(name = "TracingTools", description = "Инструменты для сбора и анализа распределённых трейсов.")
@AgentMetadata(level = AgentLevel.L2, category = AgentCategory.ANALYTICS, tags = {"tracing", "distributed-trace", "observability", "monitoring"})
@RequiredArgsConstructor
public class TraceCollectorAgent implements ToolAgent {

    public static final String REQUEST_ID_KEY = "requestId";
    public static final String TRACE_ID_KEY = "traceId";
    public static final String SERVICE_KEY = "service";
    public static final String START_TIME_KEY = "startTime";
    public static final String END_TIME_KEY = "endTime";
    public static final String MAX_SPANS_KEY = "maxSpans";

    private final TraceCollectorClient traceCollectorClient;

    @Override
    public String getName() {
        return "trace-collector";
    }

    @Override
    public String getDescription() {
        return "Собирает данные распределённой трассировки для заданного requestId.";
    }

    @Override
    public boolean canHandle(AgentContext context) {
        return context.payload().containsKey(REQUEST_ID_KEY) || 
               context.payload().containsKey(TRACE_ID_KEY);
    }

    @Override
    public Mono<AgentResult> execute(AgentContext context) {
        Map<String, Object> payload = context.payload();
        String requestId = (String) payload.get(REQUEST_ID_KEY);
        String traceId = (String) payload.get(TRACE_ID_KEY);
        String service = (String) payload.get(SERVICE_KEY);
        String startTimeStr = (String) payload.get(START_TIME_KEY);
        String endTimeStr = (String) payload.get(END_TIME_KEY);
        Integer maxSpans = (Integer) payload.getOrDefault(MAX_SPANS_KEY, 100);

        log.info("TraceCollectorAgent: сбор трейсов для requestId={}, traceId={}", requestId, traceId);

        return traceCollectorClient.fetchTrace(requestId, traceId, service, maxSpans)
                .map(trace -> {
                    String summary = String.format("Собран трейс: %d spans, общая длительность %d мс, " +
                                    "сервисы: %s",
                            trace.getSpans().size(),
                            trace.getTotalDurationMs(),
                            String.join(", ", trace.getServices()));

                    log.info(summary);

                    return new AgentResult(
                            getName(),
                            AgentResult.Status.SUCCESS,
                            summary,
                            Map.of(
                                    "traceId", trace.getTraceId() != null ? trace.getTraceId() : "",
                                    "requestId", requestId != null ? requestId : "",
                                    "spans", trace.getSpans(),
                                    "totalDurationMs", trace.getTotalDurationMs(),
                                    "services", trace.getServices(),
                                    "rootSpan", trace.getRootSpan() != null ? trace.getRootSpan() : Map.of(),
                                    "errors", trace.getErrors(),
                                    "criticalPath", trace.getCriticalPath() != null ? trace.getCriticalPath() : ""
                            )
                    );
                })
                .onErrorResume(error -> {
                    log.error("Ошибка при сборе трейсов: {}", error.getMessage());
                    return Mono.just(new AgentResult(
                            getName(),
                            AgentResult.Status.FAILURE,
                            "Ошибка при сборе трейсов: " + error.getMessage(),
                            Map.of("error", error.getMessage())
                    ));
                });
    }
}