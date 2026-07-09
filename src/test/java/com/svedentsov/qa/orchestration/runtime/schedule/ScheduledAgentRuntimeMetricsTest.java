package com.svedentsov.qa.orchestration.runtime.schedule;

import com.svedentsov.qa.schedule.entity.ScheduledJob;
import com.svedentsov.qa.schedule.model.JobExecutionResult;
import com.svedentsov.qa.schedule.model.ScheduleTargetType;
import com.svedentsov.qa.schedule.model.ScheduledExecutionMode;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class ScheduledAgentRuntimeMetricsTest {

    @Test
    void recordsModeSkipWakeAndFailureTags() {
        SimpleMeterRegistry registry = new SimpleMeterRegistry();
        ScheduledAgentRuntimeMetrics metrics = new ScheduledAgentRuntimeMetrics(registry);
        ScheduledJob job = new ScheduledJob();
        job.setId(42L);
        job.setHandlerClass("com.company.ScheduledAgentRuntimeJobHandler");
        job.setGateHandlerClass("com.company.GateHandler");
        job.setTargetType(ScheduleTargetType.AGENT);
        JobExecutionResult result = new JobExecutionResult(
                false,
                "gate failed",
                Map.of(
                        "executionMode", "GATED_AGENT",
                        "agentSkipped", true,
                        "wakeAgent", false
                ),
                10L,
                1L,
                false,
                ScheduledAgentRuntimeFailureTypes.GATED_AGENT_GATE_FAILED
        );

        metrics.record(job, ScheduledExecutionMode.GATED_AGENT, result);

        assertThat(registry.find("scheduled_agent_runtime_executions_total")
                .tag("mode", "GATED_AGENT")
                .tag("status", "failure")
                .tag("agentSkipped", "true")
                .tag("wakeAgent", "false")
                .tag("failureType", ScheduledAgentRuntimeFailureTypes.GATED_AGENT_GATE_FAILED)
                .counter())
                .isNotNull()
                .extracting(counter -> counter.count())
                .isEqualTo(1.0D);
        assertThat(registry.find("scheduled_agent.execution.total")
                .tag("execution_mode", "GATED_AGENT")
                .tag("target_type", "AGENT")
                .tag("handler", "com.company.ScheduledAgentRuntimeJobHandler")
                .tag("gate_handler", "com.company.GateHandler")
                .tag("success", "false")
                .tag("failure_type", ScheduledAgentRuntimeFailureTypes.GATED_AGENT_GATE_FAILED)
                .counter())
                .isNotNull()
                .extracting(counter -> counter.count())
                .isEqualTo(1.0D);
        assertThat(registry.find("scheduled_agent.execution.gated.skipped")
                .tag("execution_mode", "GATED_AGENT")
                .tag("target_type", "AGENT")
                .tag("handler", "com.company.ScheduledAgentRuntimeJobHandler")
                .tag("gate_handler", "com.company.GateHandler")
                .tag("success", "false")
                .tag("failure_type", ScheduledAgentRuntimeFailureTypes.GATED_AGENT_GATE_FAILED)
                .counter())
                .isNotNull()
                .extracting(counter -> counter.count())
                .isEqualTo(1.0D);
        assertThat(registry.find("scheduled_agent.execution.llm_skipped")
                .tag("execution_mode", "GATED_AGENT")
                .tag("target_type", "AGENT")
                .tag("handler", "com.company.ScheduledAgentRuntimeJobHandler")
                .tag("gate_handler", "com.company.GateHandler")
                .tag("success", "false")
                .tag("failure_type", ScheduledAgentRuntimeFailureTypes.GATED_AGENT_GATE_FAILED)
                .counter())
                .isNotNull()
                .extracting(counter -> counter.count())
                .isEqualTo(1.0D);
    }
}
