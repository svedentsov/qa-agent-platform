package com.svedentsov.qa.optimization;

import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.agent.AgentPipelineExecutionService;
import com.svedentsov.qa.agent.AgentResult;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Mono;

import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ProjectHealthAggregatorServiceTest {

    @Test
    void aggregatesHealthReportsWithoutRemovedLegacyTestDebtPipeline() throws Exception {
        AgentPipelineExecutionService pipelineService = mock(AgentPipelineExecutionService.class);
        AgentContext context = new AgentContext(Map.of(
                "goal", "Стабилизировать payment callback и refund webhook",
                "analysisPeriodDays", 30
        ));
        ProjectHealthAggregatorService service = new ProjectHealthAggregatorService(pipelineService);

        when(pipelineService.runPipeline(eq("bug-pattern-detection-pipeline"), any(AgentContext.class)))
                .thenReturn(Mono.just(List.of(new AgentResult(
                        "bug-pattern-detector",
                        AgentResult.Status.SUCCESS,
                        "ok",
                        Map.of("bugPatternReport", Map.of("patterns", List.of("refund-webhook")))
                ))));

        Map<String, Object> report = service.aggregateHealthReports(context).get(5, TimeUnit.SECONDS);

        assertThat(report).containsKeys("testDebtReport", "bugPatternReport");
        Map<?, ?> testDebtReport = (Map<?, ?>) report.get("testDebtReport");
        Map<?, ?> bugPatternReport = (Map<?, ?>) report.get("bugPatternReport");
        assertThat(testDebtReport.get("source")).isEqualTo("runtime-context-fallback");
        assertThat(testDebtReport.get("analysisPeriodDays")).isEqualTo(30);
        assertThat(bugPatternReport.get("patterns")).isEqualTo(List.of("refund-webhook"));

        verify(pipelineService, never()).runPipeline(eq("test-debt-report-pipeline"), any(AgentContext.class));
        verify(pipelineService).runPipeline(eq("bug-pattern-detection-pipeline"), any(AgentContext.class));
    }
}
