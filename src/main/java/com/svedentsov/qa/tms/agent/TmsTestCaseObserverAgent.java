package com.svedentsov.qa.tms.agent;

import com.svedentsov.qa.agent.AgentCategory;
import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.agent.AgentLevel;
import com.svedentsov.qa.agent.AgentMetadata;
import com.svedentsov.qa.agent.AgentResult;
import com.svedentsov.qa.agent.QaAgent;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.time.OffsetDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Component
@AgentMetadata(
        name = "test-case-observer-agent",
        description = "Observes TMS test-case changes and prepares notifications for interested agents and users",
        level = AgentLevel.L3,
        category = AgentCategory.TESTING,
        tags = {"TESTING", "OBSERVER", "NOTIFICATION", "TMS"}
)
public class TmsTestCaseObserverAgent implements QaAgent {

    @Override
    public String getDescription() {
        return "Observes test-case changes and prepares a notification plan.";
    }

    @Override
    public boolean canHandle(AgentContext context) {
        return TmsTestCaseRelationSupport.canHandle(context, getName());
    }

    @Override
    public Mono<AgentResult> execute(AgentContext context) {
        Map<String, Object> payload = TmsTestCaseRelationSupport.payload(context);
        String testCaseId = String.valueOf(payload.getOrDefault("testCaseId", ""));
        String eventType = String.valueOf(payload.getOrDefault("eventType", payload.getOrDefault("changeType", "UPDATED")));
        if (testCaseId.isBlank()) {
            return Mono.just(AgentResult.failure(getName(), "testCaseId is required for observation."));
        }

        Object subscribers = payload.getOrDefault("subscribers", List.of("test-case-reviewer", "test-case-impact-agent"));
        Map<String, Object> observerPlan = new LinkedHashMap<>();
        observerPlan.put("testCaseId", testCaseId);
        observerPlan.put("eventType", eventType);
        observerPlan.put("changedFields", payload.getOrDefault("changedFields", List.of()));
        observerPlan.put("subscribers", subscribers);
        observerPlan.put("dryRun", Boolean.parseBoolean(String.valueOf(payload.getOrDefault("dryRun", true))));
        observerPlan.put("createdAt", OffsetDateTime.now().toString());

        Map<String, Object> details = new LinkedHashMap<>();
        details.put("observerPlan", observerPlan);
        details.put("notificationCount", subscribers instanceof List<?> list ? list.size() : 1);
        details.put("strategy", "deterministic-notification-plan");
        return Mono.just(new AgentResult(
                getName(),
                AgentResult.Status.SUCCESS,
                "Prepared observer notification plan for test case " + testCaseId + ".",
                details
        ));
    }
}
