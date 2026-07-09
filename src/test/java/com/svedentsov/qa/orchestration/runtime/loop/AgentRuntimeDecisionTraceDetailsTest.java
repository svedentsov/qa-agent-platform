package com.svedentsov.qa.orchestration.runtime.loop;

import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecision;

import com.svedentsov.qa.orchestration.runtime.*;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AgentRuntimeDecisionTraceDetailsTest {

    @Test
    void exportsDecisionTraceDetailsInStableOrder() {
        Map<String, Object> arguments = new LinkedHashMap<>();
        arguments.put("zeta", "last");
        arguments.put("alpha", "first");
        AgentRuntimeDecision decision = AgentRuntimeDecision
                .callAgent("root-cause-analyzer", arguments, "run RCA")
                .withProviderUsage(new AgentRuntimeProviderUsage(10, 4, "runtime-planner"));

        assertThat(AgentRuntimeDecisionTraceDetails.from(decision).toMap())
                .containsExactly(
                        Map.entry("type", "CALL_AGENT"),
                        Map.entry("target", "root-cause-analyzer"),
                        Map.entry("rationale", "run RCA"),
                        Map.entry("argumentKeys", List.of("alpha", "zeta")),
                        Map.entry("providerUsage", new AgentRuntimeProviderUsage(10, 4, "runtime-planner").traceSummary())
                );
    }

    @Test
    void omitsOptionalTraceDetails() {
        AgentRuntimeDecision decision = AgentRuntimeDecision.controlledStop(null);

        assertThat(AgentRuntimeDecisionTraceDetails.from(decision).toMap())
                .containsExactly(Map.entry("type", "CONTROLLED_STOP"));
    }

    @Test
    void redactsTargetAndRationaleBeforeExportingTraceDetails() {
        String secret = "TOKEN_SECRET_DECISION_TRACE_20260630";
        AgentRuntimeDecision decision = AgentRuntimeDecision.callAgent(
                "root-cause-analyzer token=" + secret,
                Map.of(),
                "run RCA with authorization=Bearer " + secret
        );

        Map<String, Object> details = AgentRuntimeDecisionTraceDetails.from(decision).toMap();

        assertThat(details.get("target").toString())
                .doesNotContain(secret)
                .contains(AgentRuntimeRedactor.REDACTED);
        assertThat(details.get("rationale").toString())
                .doesNotContain(secret)
                .contains(AgentRuntimeRedactor.REDACTED);
    }

    @Test
    @SuppressWarnings("unchecked")
    void snapshotsNestedProviderUsageAndExportsImmutableTraceDetails() {
        Map<String, Object> counters = new LinkedHashMap<>();
        counters.put("known", true);
        Map<String, Object> providerUsage = new LinkedHashMap<>();
        providerUsage.put("counters", counters);

        AgentRuntimeDecisionTraceDetails details = new AgentRuntimeDecisionTraceDetails(
                "CALL_AGENT",
                "root-cause-analyzer",
                "run RCA",
                List.of("query"),
                providerUsage
        );
        counters.put("known", false);

        Map<String, Object> exported = details.toMap();
        Map<String, Object> exportedProviderUsage = (Map<String, Object>) exported.get("providerUsage");
        Map<String, Object> exportedCounters = (Map<String, Object>) exportedProviderUsage.get("counters");

        assertThat(exportedCounters).containsEntry("known", true);
        assertThatThrownBy(() -> exported.put("later", "mutation"))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> exportedCounters.put("known", false))
                .isInstanceOf(UnsupportedOperationException.class);
    }
}
