package com.svedentsov.qa.optimization;

import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.agent.AgentResult;
import com.svedentsov.qa.agent.ToolAgent;
import com.svedentsov.qa.evaluation.model.EvaluationResult;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

@Slf4j
@Component
@RequiredArgsConstructor
public class PromptTestManagerAgent implements ToolAgent {

    private final IsolatedEvaluationRunner evaluationRunner;

    @Override
    public String getName() {
        return "prompt-test-manager";
    }

    @Override
    public String getDescription() {
        return "Runs prompt A/B tests and lightweight prompt-case checks.";
    }

    @Override
    public boolean canHandle(AgentContext context) {
        return context.payload().containsKey("promptName") && context.payload().containsKey("newPromptContent");
    }

    @Override
    public Mono<AgentResult> execute(AgentContext context) {
        Map<String, Object> payload = context.payload();
        String promptName = stringValue(payload.get("promptName"), "unknown-prompt");
        String newPromptContent = stringValue(payload.get("newPromptContent"), "");

        if (isDryRun(payload)) {
            return Mono.just(dryRunResult(promptName, newPromptContent));
        }
        if (newPromptContent.isBlank()) {
            return Mono.just(new AgentResult(
                    getName(),
                    AgentResult.Status.FAILURE,
                    "Prompt A/B test failed: newPromptContent is required.",
                    Map.of("promptName", promptName, "missingField", "newPromptContent")
            ));
        }
        if (!isFullEvaluationRequested(payload)) {
            return Mono.just(runLocalPromptCaseEvaluation(promptName, payload, newPromptContent));
        }

        log.info("Running full prompt A/B evaluation for '{}'", promptName);
        Mono<EvaluationResult> baselineMono = evaluationRunner.runWithPromptOverride(promptName, null);
        Mono<EvaluationResult> variantMono = evaluationRunner.runWithPromptOverride(promptName, newPromptContent);

        return Mono.zip(baselineMono, variantMono)
                .map(tuple -> toFullEvaluationResult(promptName, tuple.getT1(), tuple.getT2()));
    }

    private AgentResult dryRunResult(String promptName, String newPromptContent) {
        return new AgentResult(
                getName(),
                AgentResult.Status.SUCCESS,
                "Dry run: prompt A/B test workflow validated without running RAG evaluation.",
                Map.of(
                        "experimentResults", Map.of(
                                "baseline", Map.of("wouldRunEvaluation", true, "promptName", promptName),
                                "variant", Map.of("wouldRunEvaluation", true, "promptName", promptName, "overrideLength", newPromptContent.length())
                        ),
                        "dryRun", true
                )
        );
    }

    private AgentResult runLocalPromptCaseEvaluation(String promptName, Map<String, Object> payload, String newPromptContent) {
        String baselinePromptContent = stringValue(payload.get("baselinePromptContent"), "");
        List<PromptCase> testCases = promptCases(payload);
        EvaluationResult baseline = evaluatePromptContent(baselinePromptContent, testCases);
        EvaluationResult variant = evaluatePromptContent(newPromptContent, testCases);
        double deltaF1 = variant.retrievalF1Score() - baseline.retrievalF1Score();

        Map<String, Object> results = new LinkedHashMap<>();
        results.put("baseline", baseline);
        results.put("variant", variant);

        Map<String, Object> details = new LinkedHashMap<>();
        details.put("mode", "local-prompt-cases");
        details.put("promptName", promptName);
        details.put("totalCases", testCases.size());
        details.put("baselineF1", baseline.retrievalF1Score());
        details.put("variantF1", variant.retrievalF1Score());
        details.put("deltaF1", deltaF1);
        details.put("experimentResults", results);
        details.put("testCases", testCases.stream().map(PromptCase::toDetails).toList());

        String summary = String.format(
                Locale.ROOT,
                "Prompt A/B test completed: mode=local-prompt-cases, promptName=%s, totalCases=%d, baselineF1=%.2f, variantF1=%.2f, deltaF1=%.2f",
                promptName,
                testCases.size(),
                baseline.retrievalF1Score(),
                variant.retrievalF1Score(),
                deltaF1
        );
        return new AgentResult(getName(), AgentResult.Status.SUCCESS, summary, details);
    }

    private EvaluationResult evaluatePromptContent(String promptContent, List<PromptCase> testCases) {
        Map<String, EvaluationResult.RecordResult> details = new LinkedHashMap<>();
        List<String> failures = new ArrayList<>();
        double totalScore = 0.0;
        for (PromptCase testCase : testCases) {
            PromptCaseScore score = scorePrompt(promptContent, testCase);
            totalScore += score.score();
            if (score.score() < 1.0) {
                failures.add(testCase.id());
            }
            int expectedCount = Math.max(1, testCase.expectedKeywords().size() + testCase.forbiddenKeywords().size());
            int matchedCount = Math.max(0, Math.min(expectedCount, score.satisfiedChecks()));
            details.put(testCase.id(), new EvaluationResult.RecordResult(
                    score.score(),
                    score.score(),
                    score.score() == 1.0 ? 1.0 : 0.0,
                    score.score(),
                    1.0,
                    expectedCount,
                    expectedCount,
                    matchedCount
            ));
        }
        double aggregate = testCases.isEmpty() ? 0.0 : totalScore / testCases.size();
        return new EvaluationResult(testCases.size(), aggregate, aggregate, aggregate, aggregate, aggregate, failures, details);
    }

    private PromptCaseScore scorePrompt(String promptContent, PromptCase testCase) {
        String normalized = promptContent == null ? "" : promptContent.toLowerCase(Locale.ROOT);
        int totalChecks = testCase.expectedKeywords().size() + testCase.forbiddenKeywords().size();
        if (totalChecks == 0) {
            return new PromptCaseScore(promptContent != null && !promptContent.isBlank() ? 1.0 : 0.0, promptContent != null && !promptContent.isBlank() ? 1 : 0);
        }

        int satisfied = 0;
        for (String keyword : testCase.expectedKeywords()) {
            if (normalized.contains(keyword.toLowerCase(Locale.ROOT))) {
                satisfied++;
            }
        }
        for (String keyword : testCase.forbiddenKeywords()) {
            if (!normalized.contains(keyword.toLowerCase(Locale.ROOT))) {
                satisfied++;
            }
        }
        return new PromptCaseScore((double) satisfied / totalChecks, satisfied);
    }

    private AgentResult toFullEvaluationResult(String promptName, EvaluationResult baseline, EvaluationResult variant) {
        double deltaF1 = variant.retrievalF1Score() - baseline.retrievalF1Score();
        Map<String, Object> results = new LinkedHashMap<>();
        results.put("baseline", baseline);
        results.put("variant", variant);
        return new AgentResult(
                getName(),
                AgentResult.Status.SUCCESS,
                String.format(
                        Locale.ROOT,
                        "Prompt A/B test completed: mode=full-rag-evaluation, promptName=%s, baselineF1=%.2f, variantF1=%.2f, deltaF1=%.2f",
                        promptName,
                        baseline.retrievalF1Score(),
                        variant.retrievalF1Score(),
                        deltaF1
                ),
                Map.of(
                        "mode", "full-rag-evaluation",
                        "promptName", promptName,
                        "baselineF1", baseline.retrievalF1Score(),
                        "variantF1", variant.retrievalF1Score(),
                        "deltaF1", deltaF1,
                        "experimentResults", results
                )
        );
    }

    @SuppressWarnings("unchecked")
    private List<PromptCase> promptCases(Map<String, Object> payload) {
        Object rawCases = firstNonNull(payload.get("testCases"), payload.get("promptTestCases"), payload.get("evaluationCases"));
        if (rawCases instanceof List<?> list && !list.isEmpty()) {
            List<PromptCase> result = new ArrayList<>();
            for (int i = 0; i < list.size(); i++) {
                Object rawCase = list.get(i);
                if (rawCase instanceof Map<?, ?> rawMap) {
                    Map<String, Object> map = (Map<String, Object>) rawMap;
                    result.add(new PromptCase(
                            stringValue(firstNonNull(map.get("id"), map.get("name")), "case-" + (i + 1)),
                            stringList(map.get("expectedKeywords")),
                            stringList(map.get("forbiddenKeywords"))
                    ));
                }
            }
            if (!result.isEmpty()) {
                return result;
            }
        }

        List<String> expectedKeywords = stringList(firstNonNull(payload.get("expectedKeywords"), payload.get("requiredKeywords")));
        List<String> forbiddenKeywords = stringList(payload.get("forbiddenKeywords"));
        if (expectedKeywords.isEmpty() && forbiddenKeywords.isEmpty()) {
            expectedKeywords = List.of("источники", "факты");
            forbiddenKeywords = List.of("выдумывай");
        }
        return List.of(new PromptCase("default-prompt-quality", expectedKeywords, forbiddenKeywords));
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

    private String stringValue(Object value, String defaultValue) {
        if (value == null) {
            return defaultValue;
        }
        String string = String.valueOf(value);
        return string.isBlank() ? defaultValue : string;
    }

    private List<String> stringList(Object rawValue) {
        if (rawValue instanceof List<?> list) {
            return list.stream()
                    .map(String::valueOf)
                    .filter(value -> !value.isBlank())
                    .toList();
        }
        if (rawValue instanceof String string && !string.isBlank()) {
            return List.of(string);
        }
        return List.of();
    }

    private record PromptCase(String id, List<String> expectedKeywords, List<String> forbiddenKeywords) {
        private Map<String, Object> toDetails() {
            return Map.of(
                    "id", id,
                    "expectedKeywords", expectedKeywords,
                    "forbiddenKeywords", forbiddenKeywords
            );
        }
    }

    private record PromptCaseScore(double score, int satisfiedChecks) {
    }
}
