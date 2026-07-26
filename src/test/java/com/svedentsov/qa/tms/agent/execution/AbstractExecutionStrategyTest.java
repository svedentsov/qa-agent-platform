package com.svedentsov.qa.tms.agent.execution;

import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.agent.AgentResult;
import com.svedentsov.qa.tms.agent.skills.AgentSkillResult;
import com.svedentsov.qa.tms.agent.support.prompt.EnrichmentContext;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Mono;

import java.util.LinkedHashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AbstractExecutionStrategyTest {

    private final TestStrategy strategy = new TestStrategy();

    @Test
    void shouldFailAggregateWhenAnySkillFailed() {
        Map<String, Object> results = new LinkedHashMap<>();
        results.put("test-case-generation", Map.of(
                "error", "Generation failed: timeout",
                "skillResult", Map.of("success", false)
        ));

        AgentResult result = strategy.aggregate(results);

        assertEquals(AgentResult.Status.FAILURE, result.status());
        assertEquals("1 of 1 skills failed", result.summary());
        assertTrue(result.details().containsKey("data"));
        assertEquals(1, nestedSummary(result).get("errorCount"));
        assertEquals(0, nestedSummary(result).get("successCount"));
    }

    @Test
    void shouldKeepSuccessfulAggregateSuccessful() {
        AgentResult result = strategy.aggregate(Map.of(
                "test-case-generation", Map.of("items", 2)
        ));

        assertEquals(AgentResult.Status.SUCCESS, result.status());
        assertEquals(0, nestedSummary(result).get("errorCount"));
        assertEquals(1, nestedSummary(result).get("successCount"));
    }

    @Test
    @SuppressWarnings("unchecked")
    void shouldPromoteSkillTokenUsageToRunTelemetry() {
        AgentSkillResult skillResult = AgentSkillResult.success("test-case-generation", new LinkedHashMap<>(Map.of(
                "totalCount", 2,
                "inputTokens", 321L,
                "outputTokens", 123L,
                "totalTokens", 444L,
                "modelName", "gpt-oss:20b"
        )));

        AgentResult result = strategy.aggregate(Map.of(
                "test-case-generation", Map.of("skillResult", skillResult)
        ));

        Map<String, Object> data = (Map<String, Object>) result.details().get("data");
        Map<String, Object> metrics = (Map<String, Object>) result.details().get("metrics");
        Map<String, Object> usage = (Map<String, Object>) data.get("usage");

        assertEquals(321L, data.get("inputTokens"));
        assertEquals(123L, data.get("outputTokens"));
        assertEquals(444L, data.get("totalTokens"));
        assertEquals("gpt-oss:20b", data.get("modelName"));
        assertEquals(321L, metrics.get("inputTokens"));
        assertEquals(123L, metrics.get("outputTokens"));
        assertEquals(444L, metrics.get("totalTokens"));
        assertEquals(321L, usage.get("promptTokens"));
        assertEquals(123L, usage.get("completionTokens"));
        assertEquals("gpt-oss:20b", usage.get("modelName"));
    }

    @Test
    @SuppressWarnings("unchecked")
    void shouldPromoteQualityGateMetricsAndTokenUsageToRunTelemetry() {
        AgentSkillResult skillResult = AgentSkillResult.success("quality-gate", new LinkedHashMap<>(Map.of(
                "overallScore", 86.72,
                "passRate", 85.0,
                "coverageScore", 80.0,
                "automationScore", 80.0,
                "releaseReadinessScore", 86.72,
                "inputTokens", 311L,
                "outputTokens", 89L,
                "totalTokens", 400L,
                "modelName", "gpt-oss:20b"
        )));

        AgentResult result = strategy.aggregate(Map.of(
                "quality-gate", Map.of("skillResult", skillResult)
        ));

        Map<String, Object> data = (Map<String, Object>) result.details().get("data");
        Map<String, Object> metrics = (Map<String, Object>) result.details().get("metrics");
        Map<String, Object> usage = (Map<String, Object>) data.get("usage");

        assertEquals(86.72, metrics.get("overallScore"));
        assertEquals(86.72, metrics.get("releaseReadinessScore"));
        assertEquals(85.0, metrics.get("passRate"));
        assertEquals(311L, data.get("inputTokens"));
        assertEquals(89L, data.get("outputTokens"));
        assertEquals(400L, data.get("totalTokens"));
        assertEquals(311L, usage.get("promptTokens"));
        assertEquals(89L, usage.get("completionTokens"));
        assertEquals("gpt-oss:20b", usage.get("modelName"));
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> nestedSummary(AgentResult result) {
        Map<String, Object> data = (Map<String, Object>) result.details().get("data");
        return (Map<String, Object>) data.get("summary");
    }

    private static final class TestStrategy extends AbstractExecutionStrategy {

        AgentResult aggregate(Map<String, Object> results) {
            return buildResult("test-agent", null, null, results, ExecutionMode.AUTO);
        }

        @Override
        public ExecutionMode getMode() {
            return ExecutionMode.AUTO;
        }

        @Override
        public Mono<AgentResult> execute(
                AgentContext context,
                ExecutionConfig config,
                EnrichmentContext enrichmentContext
        ) {
            return Mono.empty();
        }
    }
}
