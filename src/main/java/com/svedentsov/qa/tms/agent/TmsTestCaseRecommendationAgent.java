package com.svedentsov.qa.tms.agent;

import com.svedentsov.qa.agent.AgentCategory;
import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.agent.AgentLevel;
import com.svedentsov.qa.agent.AgentMetadata;
import com.svedentsov.qa.agent.AgentResult;
import com.svedentsov.qa.agent.QaAgent;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

@Component
@AgentMetadata(
        name = "test-case-recommendation-agent",
        description = "Recommends related TMS test cases for a source test by semantic and tag overlap",
        level = AgentLevel.L3,
        category = AgentCategory.TESTING,
        tags = {"TESTING", "RECOMMENDATION", "TMS"}
)
public class TmsTestCaseRecommendationAgent implements QaAgent {

    @Override
    public String getDescription() {
        return "Recommends related test cases for a source test case.";
    }

    @Override
    public boolean canHandle(AgentContext context) {
        return TmsTestCaseRelationSupport.canHandle(context, getName());
    }

    @Override
    public Mono<AgentResult> execute(AgentContext context) {
        Map<String, Object> payload = TmsTestCaseRelationSupport.payload(context);
        Map<String, Object> source = sourceTestCase(payload);
        List<Map<String, Object>> candidates = TmsTestCaseRelationSupport.listOfMaps(payload.get("candidates"));
        if (candidates.isEmpty()) {
            candidates = TmsTestCaseRelationSupport.listOfMaps(payload.get("testCases"));
        }
        if (source.isEmpty() || candidates.isEmpty()) {
            return Mono.just(AgentResult.failure(getName(), "sourceTestCase and candidates/testCases are required."));
        }

        Set<String> sourceTokens = TmsTestCaseRelationSupport.testCaseTokens(source);
        List<Map<String, Object>> recommendations = candidates.stream()
                .filter(candidate -> !TmsTestCaseRelationSupport.id(candidate).equals(TmsTestCaseRelationSupport.id(source)))
                .map(candidate -> recommendation(sourceTokens, candidate))
                .filter(recommendation -> ((Number) recommendation.get("score")).doubleValue() > 0.0)
                .sorted(Comparator.comparingDouble(item -> -((Number) item.get("score")).doubleValue()))
                .limit(10)
                .toList();

        Map<String, Object> details = new LinkedHashMap<>();
        details.put("sourceTestCaseId", TmsTestCaseRelationSupport.id(source));
        details.put("recommendationCount", recommendations.size());
        details.put("recommendations", recommendations);
        details.put("strategy", "deterministic-similarity");
        return Mono.just(new AgentResult(
                getName(),
                AgentResult.Status.SUCCESS,
                "Recommended " + recommendations.size() + " related test case(s).",
                details
        ));
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> sourceTestCase(Map<String, Object> payload) {
        Object source = payload.get("sourceTestCase");
        if (source instanceof Map<?, ?> map) {
            Map<String, Object> copy = new LinkedHashMap<>();
            map.forEach((key, value) -> copy.put(String.valueOf(key), value));
            return copy;
        }
        return Map.of(
                "id", String.valueOf(payload.getOrDefault("testCaseId", "")),
                "title", String.valueOf(payload.getOrDefault("testCaseTitle", payload.getOrDefault("title", ""))),
                "description", String.valueOf(payload.getOrDefault("description", "")),
                "tags", payload.getOrDefault("tags", List.of())
        );
    }

    private Map<String, Object> recommendation(Set<String> sourceTokens, Map<String, Object> candidate) {
        Set<String> candidateTokens = TmsTestCaseRelationSupport.testCaseTokens(candidate);
        double score = TmsTestCaseRelationSupport.overlapScore(sourceTokens, candidateTokens);
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("testCaseId", TmsTestCaseRelationSupport.id(candidate));
        result.put("title", TmsTestCaseRelationSupport.title(candidate));
        result.put("score", Math.round(score * 100.0) / 100.0);
        result.put("sharedSignals", TmsTestCaseRelationSupport.sharedSignals(sourceTokens, candidateTokens));
        return result;
    }
}
