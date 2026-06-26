package com.svedentsov.qa.rag.observability;

import com.svedentsov.qa.rag.api.dto.RagQueryRequest;
import com.svedentsov.qa.rag.fast.FastRagSourceScopeExtractor;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Tags;
import io.micrometer.core.instrument.Timer;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.concurrent.TimeUnit;

@Service
@RequiredArgsConstructor
public class RagFastRouteMetrics {

    public static final String ROUTE_EXACT_CACHE = "EXACT_CACHE";
    public static final String ROUTE_FAST_EXTRACTIVE = "FAST_EXTRACTIVE";
    public static final String ROUTE_FAST_INDEXED_EXTRACTIVE = "FAST_INDEXED_EXTRACTIVE";
    public static final String ROUTE_FAST_FACT_INDEX = "FAST_FACT_INDEX";
    public static final String ROUTE_SEMANTIC_CACHE = "SEMANTIC_CACHE";
    public static final String ROUTE_FULL_RAG_FALLBACK = "FULL_RAG_FALLBACK";

    public static final String REASON_MISS = "MISS";
    public static final String REASON_MODEL_OVERRIDE = "MODEL_OVERRIDE";
    public static final String REASON_FAST_PATH_MISS_OR_INELIGIBLE = "FAST_PATH_MISS_OR_INELIGIBLE";

    private final MeterRegistry meterRegistry;

    public long start() {
        return System.nanoTime();
    }

    public void recordRoute(RagQueryRequest request, String route, long startedNanos) {
        long elapsedNanos = Math.max(0, System.nanoTime() - startedNanos);
        Tags tags = routeTags(request, route);
        timer("rag.fast.total.latency", tags).record(elapsedNanos, TimeUnit.NANOSECONDS);
        Counter.builder("rag.fast.route")
                .tags(tags)
                .register(meterRegistry)
                .increment();

        if (ROUTE_EXACT_CACHE.equals(route)) {
            timer("rag.fast.exact_cache.latency", tags.and("hit", "true")).record(elapsedNanos, TimeUnit.NANOSECONDS);
        } else if (ROUTE_FAST_FACT_INDEX.equals(route)) {
            timer("rag.fast.fact_index.latency", tags.and("hit", "true")).record(elapsedNanos, TimeUnit.NANOSECONDS);
        } else if (ROUTE_FAST_INDEXED_EXTRACTIVE.equals(route) || ROUTE_FAST_EXTRACTIVE.equals(route)) {
            timer("rag.fast.fts.latency", tags.and("hit", "true")).record(elapsedNanos, TimeUnit.NANOSECONDS);
        } else if (ROUTE_FULL_RAG_FALLBACK.equals(route)) {
            timer("rag.full_pipeline.latency", tags).record(elapsedNanos, TimeUnit.NANOSECONDS);
        }
    }

    public void recordFallback(RagQueryRequest request, String fromRoute, String reason) {
        Counter.builder("rag.fast.fallback.reason")
                .tags(routeTags(request, fromRoute))
                .tag("reason", safe(reason))
                .register(meterRegistry)
                .increment();
    }

    private Timer timer(String metricName, Tags tags) {
        return Timer.builder(metricName)
                .publishPercentileHistogram()
                .tags(tags)
                .register(meterRegistry);
    }

    private Tags routeTags(RagQueryRequest request, String route) {
        return Tags.of(
                "route", safe(route),
                "source_scope", sourceScope(request),
                "model_override", hasModelOverride(request) ? "true" : "false"
        );
    }

    private String sourceScope(RagQueryRequest request) {
        if (request == null) {
            return "global";
        }
        if ((request.fileIds() != null && !request.fileIds().isEmpty())
                || (request.knowledgePageIds() != null && !request.knowledgePageIds().isEmpty())) {
            return "explicit_ids";
        }
        List<String> sourceNames = FastRagSourceScopeExtractor.sourceNames(request.query());
        return sourceNames.isEmpty() ? "global" : "quoted_source";
    }

    private boolean hasModelOverride(RagQueryRequest request) {
        return request != null && request.modelName() != null && !request.modelName().isBlank();
    }

    private String safe(String value) {
        return value == null || value.isBlank() ? "unknown" : value;
    }
}
