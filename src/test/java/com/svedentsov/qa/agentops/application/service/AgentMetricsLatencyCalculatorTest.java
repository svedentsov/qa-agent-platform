package com.svedentsov.qa.agentops.application.service;

import com.svedentsov.qa.agentops.domain.metrics.readmodel.AgentRunReadModel;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class AgentMetricsLatencyCalculatorTest {

    private final AgentMetricsLatencyCalculator calculator = new AgentMetricsLatencyCalculator();

    @Test
    void shouldCalculateNearestRankP95InSeconds() {
        BigDecimal p95 = calculator.p95Seconds(List.of(
                run("agent-a", "L3", 100L),
                run("agent-a", "L3", 1_000L),
                run("agent-a", "L3", 2_000L)
        ));

        assertEquals(BigDecimal.valueOf(2), p95);
    }

    @Test
    void shouldReturnNullWhenNoDurationsAreAvailable() {
        assertNull(calculator.p95Seconds(List.of(run("agent-a", "L3", null))));
    }

    @Test
    void shouldCalculateP95ByAgentAndLevel() {
        List<AgentRunReadModel> runs = List.of(
                run("agent-a", "L3", 100L),
                run("agent-a", "L3", 900L),
                run("agent-b", "L2", 1_500L)
        );

        Map<String, BigDecimal> byAgent = calculator.p95SecondsByAgent(runs);
        Map<String, BigDecimal> byLevel = calculator.p95SecondsByLevel(runs);

        assertEquals(BigDecimal.valueOf(0.9), byAgent.get("agent-a"));
        assertEquals(BigDecimal.valueOf(1.5), byAgent.get("agent-b"));
        assertEquals(BigDecimal.valueOf(0.9), byLevel.get("L3"));
        assertEquals(BigDecimal.valueOf(1.5), byLevel.get("L2"));
    }

    @Test
    void shouldCountLatencySlaBreachesByThreshold() {
        int breaches = calculator.countSlaBreaches(List.of(
                run("agent-a", "L3", 900L),
                run("agent-a", "L3", 1_000L),
                run("agent-a", "L3", 1_200L)
        ), BigDecimal.ONE);

        assertEquals(1, breaches);
    }

    private AgentRunReadModel run(String agentName, String agentLevel, Long durationMs) {
        return AgentRunReadModel.builder()
                .agentName(agentName)
                .agentLevel(agentLevel)
                .durationMs(durationMs)
                .build();
    }
}
