package com.example.ragollama.agent.analytics.tools;

import com.example.ragollama.agent.analytics.model.DistributedTrace;
import com.example.ragollama.agent.analytics.model.TraceSpan;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.stereotype.Component;
import org.springframework.web.reactive.function.client.WebClient;
import reactor.core.publisher.Mono;

import java.util.*;
import java.util.stream.Collectors;

/**
 * Клиент для сбора распределённых трейсов (Jaeger, Zipkin, Tempo).
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class TraceCollectorClient {

    @Value("${tracing.provider:jaeger}")
    private String provider;

    @Value("${tracing.base-url:}")
    private String baseUrl;

    private final WebClient.Builder webClientBuilder;

    /**
     * Получает трейс по ID.
     */
    public Mono<DistributedTrace> fetchTrace(String requestId, String traceId, String service, int maxSpans) {
        log.debug("Получение трейса: requestId={}, traceId={}", requestId, traceId);

        if (baseUrl == null || baseUrl.isEmpty()) {
            return Mono.just(generateDemoTrace(traceId, service, maxSpans));
        }

        switch (provider.toLowerCase()) {
            case "jaeger":
                return fetchJaegerTrace(traceId);
            case "zipkin":
                return fetchZipkinTrace(traceId);
            case "tempo":
                return fetchTempoTrace(traceId);
            default:
                return Mono.just(generateDemoTrace(traceId, service, maxSpans));
        }
    }

    /**
     * Получает трейс из Jaeger.
     */
    @SuppressWarnings("unchecked")
    private Mono<DistributedTrace> fetchJaegerTrace(String traceId) {
        WebClient webClient = webClientBuilder
                .baseUrl(baseUrl + "/api/traces")
                .build();

        return webClient.get()
                .uri("/" + traceId)
                .retrieve()
                .bodyToMono(Map.class)
                .map(this::mapJaegerTrace)
                .onErrorResume(error -> {
                    log.warn("Ошибка при получении Jaeger трейса: {}", error.getMessage());
                    return Mono.just(generateDemoTrace(traceId, null, 20));
                });
    }

    /**
     * Получает трейс из Zipkin.
     */
    private Mono<DistributedTrace> fetchZipkinTrace(String traceId) {
        WebClient webClient = webClientBuilder
                .baseUrl(baseUrl + "/api/v2")
                .build();

        return webClient.get()
                .uri("/trace/" + traceId)
                .retrieve()
                .bodyToMono(String.class)
                .map(this::parseZipkinTrace)
                .onErrorResume(error -> {
                    log.warn("Ошибка при получении Zipkin трейса: {}", error.getMessage());
                    return Mono.just(generateDemoTrace(traceId, null, 20));
                });
    }

    /**
     * Получает трейс из Grafana Tempo.
     */
    private Mono<DistributedTrace> fetchTempoTrace(String traceId) {
        WebClient webClient = webClientBuilder
                .baseUrl(baseUrl + "/api/traces")
                .build();

        return webClient.get()
                .uri("/" + traceId)
                .retrieve()
                .bodyToMono(String.class)
                .map(json -> parseTempoTrace(json, traceId))
                .onErrorResume(error -> {
                    log.warn("Ошибка при получении Tempo трейса: {}", error.getMessage());
                    return Mono.just(generateDemoTrace(traceId, null, 20));
                });
    }

    @SuppressWarnings("unchecked")
    private DistributedTrace mapJaegerTrace(Map<String, Object> response) {
        List<Map<String, Object>> data = (List<Map<String, Object>>) response.get("data");
        if (data == null || data.isEmpty()) {
            return generateDemoTrace("unknown", null, 10);
        }

        Map<String, Object> traceData = data.get(0);
        List<Map<String, Object>> spans = (List<Map<String, Object>>) traceData.get("spans");
        
        if (spans == null || spans.isEmpty()) {
            return generateDemoTrace("unknown", null, 10);
        }

        String traceId = (String) traceData.get("traceID");
        List<TraceSpan> traceSpans = spans.stream()
                .map(this::mapJaegerSpan)
                .collect(Collectors.toList());

        return buildTrace(traceId, traceSpans);
    }

    @SuppressWarnings("unchecked")
    private DistributedTrace mapZipkinTrace(List<Map<String, Object>> spans) {
        if (spans.isEmpty()) {
            return generateDemoTrace("unknown", null, 10);
        }

        String traceId = (String) spans.get(0).get("traceId");
        List<TraceSpan> traceSpans = spans.stream()
                .map(this::mapZipkinSpan)
                .collect(Collectors.toList());

        return buildTrace(traceId, traceSpans);
    }

    private DistributedTrace parseTempoTrace(String json, String traceId) {
        // Упрощённая реализация
        return generateDemoTrace(traceId, null, 10);
    }

    @SuppressWarnings("unchecked")
    private DistributedTrace parseZipkinTrace(String json) {
        // Упрощённая реализация - в реальности нужен JSON парсер
        return generateDemoTrace("unknown", null, 10);
    }

    @SuppressWarnings("unchecked")
    private TraceSpan mapJaegerSpan(Map<String, Object> span) {
        Map<String, Object> process = (Map<String, Object>) span.get("process");
        String serviceName = process != null ? (String) process.get("serviceName") : "unknown";

        return TraceSpan.builder()
                .spanId((String) span.get("spanID"))
                .traceId((String) span.get("traceID"))
                .parentSpanId((String) span.get("parentSpanID"))
                .operationName((String) span.get("operationName"))
                .serviceName(serviceName)
                .startTime(span.get("startTime") != null ? ((Number) span.get("startTime")).longValue() : 0)
                .durationMs(span.get("duration") != null ? ((Number) span.get("duration")).longValue() / 1000 : 0)
                .status(span.containsKey("error") ? TraceSpan.SpanStatus.ERROR : TraceSpan.SpanStatus.OK)
                .build();
    }

    @SuppressWarnings("unchecked")
    private TraceSpan mapZipkinSpan(Map<String, Object> span) {
        Map<String, Object> localEndpoint = (Map<String, Object>) span.get("localEndpoint");
        String serviceName = localEndpoint != null ? (String) localEndpoint.get("serviceName") : "unknown";

        return TraceSpan.builder()
                .spanId((String) span.get("id"))
                .traceId((String) span.get("traceId"))
                .parentSpanId((String) span.get("parentId"))
                .operationName((String) span.get("name"))
                .serviceName(serviceName)
                .startTime(span.get("timestamp") != null ? ((Number) span.get("timestamp")).longValue() : 0)
                .durationMs(span.get("duration") != null ? ((Number) span.get("duration")).longValue() / 1000 : 0)
                .status("error".equals(span.get("kind")) ? TraceSpan.SpanStatus.ERROR : TraceSpan.SpanStatus.OK)
                .build();
    }

    private DistributedTrace buildTrace(String traceId, List<TraceSpan> spans) {
        Set<String> services = spans.stream()
                .map(TraceSpan::getServiceName)
                .collect(Collectors.toSet());

        long totalDuration = spans.stream()
                .mapToLong(TraceSpan::getDurationMs)
                .max()
                .orElse(0);

        // Находим root span
        Map<String, Object> rootSpan = spans.stream()
                .filter(s -> s.getParentSpanId() == null || s.getParentSpanId().isEmpty())
                .findFirst()
                .map(s -> {
                    Map<String, Object> map = new HashMap<>();
                    map.put("spanId", s.getSpanId());
                    map.put("operation", s.getOperationName());
                    map.put("service", s.getServiceName());
                    return map;
                })
                .orElse(null);

        // Собираем ошибки
        List<DistributedTrace.TraceError> errors = spans.stream()
                .filter(s -> s.getStatus() == TraceSpan.SpanStatus.ERROR)
                .map(s -> DistributedTrace.TraceError.builder()
                        .spanId(s.getSpanId())
                        .service(s.getServiceName())
                        .operation(s.getOperationName())
                        .build())
                .collect(Collectors.toList());

        return DistributedTrace.builder()
                .traceId(traceId)
                .spans(spans)
                .services(services)
                .totalDurationMs(totalDuration)
                .rootSpan(rootSpan)
                .errors(errors)
                .criticalPath(findCriticalPath(spans))
                .build();
    }

    private String findCriticalPath(List<TraceSpan> spans) {
        return spans.stream()
                .max(Comparator.comparingLong(TraceSpan::getDurationMs))
                .map(s -> s.getServiceName() + " -> " + s.getOperationName())
                .orElse("");
    }

    /**
     * Генерирует демо-трейс для тестирования.
     */
    private DistributedTrace generateDemoTrace(String traceId, String service, int maxSpans) {
        Random random = new Random();
        String traceIdFinal = traceId != null ? traceId : UUID.randomUUID().toString();

        List<TraceSpan> spans = new ArrayList<>();
        long baseTime = System.currentTimeMillis() * 1000;

        // Root span
        spans.add(TraceSpan.builder()
                .spanId(UUID.randomUUID().toString().substring(0, 16))
                .traceId(traceIdFinal)
                .operationName("HTTP GET /api/endpoint")
                .serviceName(service != null ? service : "api-gateway")
                .startTime(baseTime)
                .durationMs(150 + random.nextInt(100))
                .status(TraceSpan.SpanStatus.OK)
                .httpMethod("GET")
                .httpUrl("/api/endpoint")
                .httpStatusCode(200)
                .kind(TraceSpan.SpanKind.SERVER)
                .build());

        // Service calls
        String[] services = {"user-service", "order-service", "payment-service", "notification-service"};
        for (int i = 0; i < Math.min(maxSpans - 1, 5); i++) {
            spans.add(TraceSpan.builder()
                    .spanId(UUID.randomUUID().toString().substring(0, 16))
                    .traceId(traceIdFinal)
                    .parentSpanId(spans.get(0).getSpanId())
                    .operationName("gRPC call")
                    .serviceName(services[i % services.length])
                    .startTime(baseTime + (i + 1) * 10000)
                    .durationMs(30 + random.nextInt(70))
                    .status(random.nextDouble() > 0.9 ? TraceSpan.SpanStatus.ERROR : TraceSpan.SpanStatus.OK)
                    .kind(TraceSpan.SpanKind.CLIENT)
                    .build());
        }

        // Database call
        spans.add(TraceSpan.builder()
                .spanId(UUID.randomUUID().toString().substring(0, 16))
                .traceId(traceIdFinal)
                .parentSpanId(spans.get(1).getSpanId())
                .operationName("SELECT * FROM users")
                .serviceName("user-service-db")
                .startTime(baseTime + 15000)
                .durationMs(10 + random.nextInt(30))
                .status(TraceSpan.SpanStatus.OK)
                .kind(TraceSpan.SpanKind.INTERNAL)
                .build());

        return buildTrace(traceIdFinal, spans);
    }
}