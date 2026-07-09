package com.svedentsov.qa.tms.agent;

import com.svedentsov.qa.agent.AgentCategory;
import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.agent.AgentLevel;
import com.svedentsov.qa.agent.AgentMetadata;
import com.svedentsov.qa.agent.AgentResult;
import com.svedentsov.qa.agent.QaAgent;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

@Component
@AgentMetadata(
        name = "test-case-pairing-agent",
        description = "Finds related test-case pairs for regression testing by shared features, tags and requirements",
        level = AgentLevel.L3,
        category = AgentCategory.TESTING,
        tags = {"TESTING", "PAIRING", "REGRESSION", "TMS"}
)
public class TmsTestCasePairingAgent implements QaAgent {

    @Override
    public String getDescription() {
        return "Finds related test-case pairs for regression testing.";
    }

    @Override
    public boolean canHandle(AgentContext context) {
        return TmsTestCaseRelationSupport.canHandle(context, getName())
                || !TmsTestCaseRelationSupport.listOfMaps(TmsTestCaseRelationSupport.payload(context).get("testCases")).isEmpty();
    }

    @Override
    public Mono<AgentResult> execute(AgentContext context) {
        List<Map<String, Object>> testCases = TmsTestCaseRelationSupport.listOfMaps(
                TmsTestCaseRelationSupport.payload(context).get("testCases"));
        if (testCases.size() < 2) {
            return Mono.just(AgentResult.failure(getName(), "At least two testCases are required for pairing."));
        }

        List<Map<String, Object>> pairs = new ArrayList<>();
        for (int i = 0; i < testCases.size(); i++) {
            for (int j = i + 1; j < testCases.size(); j++) {
                Map<String, Object> left = testCases.get(i);
                Map<String, Object> right = testCases.get(j);
                Set<String> leftTokens = TmsTestCaseRelationSupport.testCaseTokens(left);
                Set<String> rightTokens = TmsTestCaseRelationSupport.testCaseTokens(right);
                double score = TmsTestCaseRelationSupport.overlapScore(leftTokens, rightTokens);
                if (score > 0.0) {
                    Map<String, Object> pair = new LinkedHashMap<>();
                    pair.put("leftId", TmsTestCaseRelationSupport.id(left));
                    pair.put("leftTitle", TmsTestCaseRelationSupport.title(left));
                    pair.put("rightId", TmsTestCaseRelationSupport.id(right));
                    pair.put("rightTitle", TmsTestCaseRelationSupport.title(right));
                    pair.put("score", Math.round(score * 100.0) / 100.0);
                    pair.put("sharedSignals", TmsTestCaseRelationSupport.sharedSignals(leftTokens, rightTokens));
                    pairs.add(pair);
                }
            }
        }
        pairs.sort(Comparator.comparingDouble(pair -> -Double.parseDouble(String.valueOf(pair.get("score")))));

        Map<String, Object> details = new LinkedHashMap<>();
        details.put("pairCount", pairs.size());
        details.put("pairs", pairs);
        details.put("strategy", "deterministic-shared-signals");
        return Mono.just(new AgentResult(
                getName(),
                AgentResult.Status.SUCCESS,
                "Found " + pairs.size() + " related test-case pair(s).",
                details
        ));
    }
}
