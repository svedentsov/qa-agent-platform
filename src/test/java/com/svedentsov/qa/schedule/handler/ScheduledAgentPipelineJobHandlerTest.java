package com.svedentsov.qa.schedule.handler;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.orchestration.runtime.OrchestrationBackgroundProcessSupervisor;
import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.agent.AgentPipelineExecutionService;
import com.svedentsov.qa.agent.AgentResult;
import com.svedentsov.qa.schedule.entity.ScheduledJob;
import com.svedentsov.qa.schedule.model.JobExecutionResult;
import com.svedentsov.qa.schedule.model.ScheduleTargetType;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import reactor.core.publisher.Mono;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ScheduledAgentPipelineJobHandlerTest {

    @Mock
    private AgentPipelineExecutionService orchestratorService;

    private ScheduledAgentPipelineJobHandler handler;

    @BeforeEach
    void setUp() {
        handler = new ScheduledAgentPipelineJobHandler(
                orchestratorService,
                new ObjectMapper(),
                new OrchestrationBackgroundProcessSupervisor());
    }

    @Test
    void shouldInvokeAgentWithSchedulePayload() throws Exception {
        when(orchestratorService.runSingleAgent(eq("test-agent"), org.mockito.ArgumentMatchers.any(AgentContext.class)))
                .thenReturn(Mono.just(new AgentResult("test-agent", AgentResult.Status.SUCCESS, "done", Map.of("ok", true))));

        JobExecutionResult result = handler.executeWithResult(agentJob());

        assertTrue(result.success());
        ArgumentCaptor<AgentContext> captor = ArgumentCaptor.forClass(AgentContext.class);
        verify(orchestratorService).runSingleAgent(eq("test-agent"), captor.capture());
        assertEquals("prj", captor.getValue().payload().get("projectId"));
        assertEquals(10L, captor.getValue().payload().get("scheduledJobId"));
    }

    @Test
    void shouldInvokePipelineAndFailWhenAgentResultFails() throws Exception {
        when(orchestratorService.runPipeline(eq("test-pipeline"), org.mockito.ArgumentMatchers.any(AgentContext.class)))
                .thenReturn(Mono.just(List.of(new AgentResult("step", AgentResult.Status.FAILURE, "boom", Map.of()))));

        ScheduledJob job = agentJob();
        job.setTargetType(ScheduleTargetType.PIPELINE);
        job.setTargetName("test-pipeline");

        JobExecutionResult result = handler.executeWithResult(job);

        org.junit.jupiter.api.Assertions.assertFalse(result.success());
        assertEquals("PIPELINE_FAILURE", result.failureType());
    }

    @Test
    void shouldFailWhenAgentResultFails() throws Exception {
        when(orchestratorService.runSingleAgent(eq("test-agent"), org.mockito.ArgumentMatchers.any(AgentContext.class)))
                .thenReturn(Mono.just(new AgentResult("test-agent", AgentResult.Status.FAILURE, "boom", Map.of())));

        JobExecutionResult result = handler.executeWithResult(agentJob());

        assertFalse(result.success());
        assertEquals("AGENT_FAILURE", result.failureType());
    }

    @Test
    void shouldInvokePipelineSuccessfully() throws Exception {
        when(orchestratorService.runPipeline(eq("test-pipeline"), org.mockito.ArgumentMatchers.any(AgentContext.class)))
                .thenReturn(Mono.just(List.of(new AgentResult("step", AgentResult.Status.SUCCESS, "done", Map.of("ok", true)))));

        ScheduledJob job = agentJob();
        job.setTargetType(ScheduleTargetType.PIPELINE);
        job.setTargetName("test-pipeline");

        JobExecutionResult result = handler.executeWithResult(job);

        assertTrue(result.success());
        assertEquals("Пайплайн завершён: test-pipeline", result.message());
    }

    @Test
    void shouldFailWhenTargetIsUnknown() throws Exception {
        ScheduledJob job = agentJob();
        job.setTargetType(null);
        job.setTargetName(null);

        JobExecutionResult result = handler.executeWithResult(job);

        assertFalse(result.success());
        assertEquals("TARGET_NOT_CONFIGURED", result.failureType());
        verifyNoInteractions(orchestratorService);
    }

    private ScheduledJob agentJob() {
        ScheduledJob job = new ScheduledJob();
        job.setId(10L);
        job.setName("metrics");
        job.setHandlerClass(ScheduledAgentPipelineJobHandler.class.getName());
        job.setTargetType(ScheduleTargetType.AGENT);
        job.setTargetName("test-agent");
        job.setParameters("{\"projectId\":\"prj\"}");
        return job;
    }
}
