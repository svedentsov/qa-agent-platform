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
        name = "test-case-impact-agent",
        description = "Determines which TMS test cases are impacted by code or requirement changes",
        level = AgentLevel.L3,
        category = AgentCategory.TESTING,
        tags = {"TESTING", "IMPACT", "CHANGE_ANALYSIS", "TMS"}
)
public class TmsTestCaseImpactAgent implements QaAgent {

    @Override
    public String getDescription() {
        return "Determines impacted test cases by matching changes to test metadata.";
    }

    @Override
    public boolean canHandle(AgentContext context) {
        return TmsTestCaseRelationSupport.canHandle(context, getName());
    }

    @Override
    public Mono<AgentResult> execute(AgentContext context) {
        Map<String, Object> payload = TmsTestCaseRelationSupport.payload(context);
        List<Map<String, Object>> testCases = TmsTestCaseRelationSupport.listOfMaps(payload.get("testCases"));
        Set<String> changeTokens = TmsTestCaseRelationSupport.tokens(
                payload.get("diff"),
                payload.get("changeSummary"),
                payload.get("changedFiles"),
                payload.get("requirements")
        );
        if (changeTokens.isEmpty()) {
            changeTokens = TmsTestCaseRelationSupport.tokens(
                    payload.get("query"),
                    payload.get("task"),
                    payload.get("question"),
                    payload.get("userQuery")
            );
        }
        Set<String> effectiveChangeTokens = changeTokens;
        if (testCases.isEmpty() || changeTokens.isEmpty()) {
            return Mono.just(AgentResult.failure(getName(), "testCases and change context are required."));
        }

        List<Map<String, Object>> impacted = testCases.stream()
                .map(testCase -> impact(effectiveChangeTokens, testCase))
                .filter(item -> ((Number) item.get("impactScore")).doubleValue() > 0.0)
                .sorted(Comparator.comparingDouble(item -> -((Number) item.get("impactScore")).doubleValue()))
                .toList();

        Map<String, Object> details = new LinkedHashMap<>();
        details.put("impactedCount", impacted.size());
        details.put("impactedTestCases", impacted);
        details.put("strategy", "deterministic-change-token-overlap");
        return Mono.just(new AgentResult(
                getName(),
                AgentResult.Status.SUCCESS,
                "Identified " + impacted.size() + " impacted test case(s).",
                details
        ));
    }

    private Map<String, Object> impact(Set<String> changeTokens, Map<String, Object> testCase) {
        Set<String> testTokens = TmsTestCaseRelationSupport.testCaseTokens(testCase);
        double score = TmsTestCaseRelationSupport.overlapScore(changeTokens, testTokens);
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("testCaseId", TmsTestCaseRelationSupport.id(testCase));
        result.put("title", TmsTestCaseRelationSupport.title(testCase));
        result.put("impactScore", Math.round(score * 100.0) / 100.0);
        result.put("matchedSignals", TmsTestCaseRelationSupport.sharedSignals(changeTokens, testTokens));
        return result;
    }
}
