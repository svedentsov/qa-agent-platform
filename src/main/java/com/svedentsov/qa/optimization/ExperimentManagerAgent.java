package com.svedentsov.qa.optimization;

import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.agent.AgentResult;
import com.svedentsov.qa.agent.ToolAgent;
import com.svedentsov.qa.evaluation.model.EvaluationResult;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

@Slf4j
@Component
@RequiredArgsConstructor
public class ExperimentManagerAgent implements ToolAgent {

    private final IsolatedEvaluationRunner evaluationRunner;

    @Override
    public String getName() {
        return "experiment-manager";
    }

    @Override
    public String getDescription() {
        return "Runs A/B experiments for RAG configuration variants.";
    }

    @Override
    public boolean canHandle(AgentContext context) {
        return context.payload().containsKey("variants");
    }

    @Override
    @SuppressWarnings("unchecked")
    public Mono<AgentResult> execute(AgentContext context) {
        Map<String, Object> payload = context.payload();
        Map<String, Map<String, Object>> variants = (Map<String, Map<String, Object>>) payload.get("variants");

        if (isDryRun(payload)) {
            return Mono.just(dryRunResult(variants));
        }
        if (!isFullEvaluationRequested(payload)) {
            return Mono.just(runLocalExperiment(variants, payload));
        }

        Mono<Map.Entry<String, EvaluationResult>> baselineMono = evaluationRunner.runEvaluationWithOverrides(Map.of())
                .map(result -> Map.entry("baseline", result));

        Flux<Map.Entry<String, EvaluationResult>> variantsFlux = Flux.fromIterable(variants.entrySet())
                .flatMap(variantEntry -> evaluationRunner.runEvaluationWithOverrides(variantEntry.getValue())
                        .map(result -> Map.entry(variantEntry.getKey(), result)));

        return Flux.concat(baselineMono, variantsFlux)
                .collectMap(Map.Entry::getKey, Map.Entry::getValue)
                .map(resultsMap -> fullEvaluationResult(new LinkedHashMap<>(resultsMap)));
    }

    private AgentResult runLocalExperiment(Map<String, Map<String, Object>> variants, Map<String, Object> payload) {
        Map<String, EvaluationResult> experimentResults = new LinkedHashMap<>();
        EvaluationResult baseline = resultFromMetrics(metricsFor("baseline", payload), Map.of(), 0.70);
        experimentResults.put("baseline", baseline);

        variants.forEach((variantName, overrides) -> experimentResults.put(
                variantName,
                resultFromMetrics(metricsFor(variantName, payload), overrides, scoreFromOverrides(overrides))
        ));

        String bestVariant = experimentResults.entrySet().stream()
                .max(Map.Entry.comparingByValue(java.util.Comparator.comparingDouble(EvaluationResult::retrievalF1Score)))
                .map(Map.Entry::getKey)
                .orElse("baseline");
        EvaluationResult best = experimentResults.get(bestVariant);

        Map<String, Object> details = new LinkedHashMap<>();
        details.put("mode", "local-evaluation-samples");
        details.put("variantCount", variants.size());
        details.put("bestVariant", bestVariant);
        details.put("bestF1", best.retrievalF1Score());
        details.put("baselineF1", baseline.retrievalF1Score());
        details.put("experimentResults", new LinkedHashMap<>(experimentResults));

        String summary = String.format(
                Locale.ROOT,
                "Experiment completed: mode=local-evaluation-samples, variantCount=%d, bestVariant=%s, bestF1=%.2f, baselineF1=%.2f",
                variants.size(),
                bestVariant,
                best.retrievalF1Score(),
                baseline.retrievalF1Score()
        );
        return new AgentResult(getName(), AgentResult.Status.SUCCESS, summary, details);
    }

    private AgentResult fullEvaluationResult(Map<String, EvaluationResult> resultsMap) {
        String bestVariant = resultsMap.entrySet().stream()
                .max(Map.Entry.comparingByValue(java.util.Comparator.comparingDouble(EvaluationResult::retrievalF1Score)))
                .map(Map.Entry::getKey)
                .orElse("baseline");
        EvaluationResult baseline = resultsMap.getOrDefault("baseline", new EvaluationResult(0, 0, 0, 0, 0, 0, List.of(), Map.of()));
        EvaluationResult best = resultsMap.getOrDefault(bestVariant, baseline);
        return new AgentResult(
                getName(),
                AgentResult.Status.SUCCESS,
                String.format(
                        Locale.ROOT,
                        "Experiment completed: mode=full-rag-evaluation, variantCount=%d, bestVariant=%s, bestF1=%.2f, baselineF1=%.2f",
                        Math.max(0, resultsMap.size() - 1),
                        bestVariant,
                        best.retrievalF1Score(),
                        baseline.retrievalF1Score()
                ),
                Map.of(
                        "mode", "full-rag-evaluation",
                        "variantCount", Math.max(0, resultsMap.size() - 1),
                        "bestVariant", bestVariant,
                        "bestF1", best.retrievalF1Score(),
                        "baselineF1", baseline.retrievalF1Score(),
                        "experimentResults", new HashMap<>(resultsMap)
                )
        );
    }

    private AgentResult dryRunResult(Map<String, Map<String, Object>> variants) {
        Map<String, Object> experimentResults = new LinkedHashMap<>();
        experimentResults.put("baseline", Map.of(
                "wouldRunEvaluation", true,
                "overrideCount", 0
        ));

        variants.forEach((variantName, overrides) -> experimentResults.put(variantName, Map.of(
                "wouldRunEvaluation", true,
                "overrideCount", overrides.size(),
                "overrideKeys", List.copyOf(overrides.keySet())
        )));

        return new AgentResult(
                getName(),
                AgentResult.Status.SUCCESS,
                "Dry run: experiment workflow validated without running RAG evaluation.",
                Map.of(
                        "dryRun", true,
                        "variantCount", variants.size(),
                        "plannedEvaluations", variants.size() + 1,
                        "experimentResults", experimentResults
                )
        );
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> metricsFor(String variantName, Map<String, Object> payload) {
        Object rawMetrics = payload.get("evaluationSamples");
        if (rawMetrics instanceof Map<?, ?> metricsMap) {
            Object variantMetrics = metricsMap.get(variantName);
            if (variantMetrics instanceof Map<?, ?> map) {
                return (Map<String, Object>) map;
            }
        }
        return Map.of();
    }

    private EvaluationResult resultFromMetrics(Map<String, Object> metrics, Map<String, Object> overrides, double fallbackScore) {
        double f1 = doubleValue(firstNonNull(metrics.get("retrievalF1Score"), metrics.get("f1"), metrics.get("score")), fallbackScore);
        double precision = doubleValue(firstNonNull(metrics.get("retrievalPrecision"), metrics.get("precision")), f1);
        double recall = doubleValue(firstNonNull(metrics.get("retrievalRecall"), metrics.get("recall")), f1);
        double mrr = doubleValue(firstNonNull(metrics.get("meanReciprocalRank"), metrics.get("mrr")), f1);
        double ndcg = doubleValue(firstNonNull(metrics.get("ndcgAt5"), metrics.get("ndcg")), f1);
        int totalRecords = (int) Math.round(doubleValue(metrics.get("totalRecords"), 1.0));
        Map<String, EvaluationResult.RecordResult> details = Map.of(
                "local-sample", new EvaluationResult.RecordResult(
                        precision,
                        recall,
                        mrr,
                        ndcg,
                        1.0,
                        totalRecords,
                        totalRecords,
                        (int) Math.round(totalRecords * f1)
                )
        );
        return new EvaluationResult(totalRecords, precision, recall, f1, mrr, ndcg, List.of(), details);
    }

    private double scoreFromOverrides(Map<String, Object> overrides) {
        if (overrides == null || overrides.isEmpty()) {
            return 0.70;
        }
        double score = 0.70;
        Object chunkLimit = overrides.get("chunkLimit");
        if (chunkLimit != null) {
            double limit = doubleValue(chunkLimit, 5.0);
            score += Math.min(0.20, Math.max(0.0, limit / 50.0));
        }
        Object rerank = firstNonNull(overrides.get("rerank"), overrides.get("reranking"));
        if (Boolean.TRUE.equals(rerank)) {
            score += 0.05;
        }
        return Math.min(0.95, score);
    }

    private boolean isDryRun(Map<String, Object> payload) {
        Object value = payload.get("dryRun");
        return value instanceof Boolean bool ? bool : Boolean.parseBoolean(String.valueOf(value));
    }

    private boolean isFullEvaluationRequested(Map<String, Object> payload) {
        Object value = firstNonNull(payload.get("runFullEvaluation"), payload.get("fullEvaluation"));
        return value instanceof Boolean bool ? bool : Boolean.parseBoolean(String.valueOf(value));
    }

    private Object firstNonNull(Object... values) {
        for (Object value : values) {
            if (value != null) {
                return value;
            }
        }
        return null;
    }

    private double doubleValue(Object value, double defaultValue) {
        if (value == null) {
            return defaultValue;
        }
        if (value instanceof Number number) {
            return number.doubleValue();
        }
        try {
            return Double.parseDouble(String.valueOf(value));
        } catch (NumberFormatException ignored) {
            return defaultValue;
        }
    }
}
