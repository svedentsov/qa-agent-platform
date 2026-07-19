package com.svedentsov.qa.orchestration;

import com.svedentsov.qa.agent.AgentPipelineExecutionService;
import com.svedentsov.qa.agent.AgentResult;
import com.svedentsov.qa.agent.buganalysis.mappers.BugAnalysisMapper;
import com.svedentsov.qa.agent.buganalysis.model.BugAnalysisReport;
import com.svedentsov.qa.agent.buganalysis.model.BugReportSummary;
import com.svedentsov.qa.assistant.contract.AssistantStreamEvent;
import com.svedentsov.qa.assistant.contract.AssistantTurnRequest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class BugAnalysisUseCaseTest {

    @Mock
    private AgentPipelineExecutionService pipelineService;

    @Mock
    private BugAnalysisMapper mapper;

    @Test
    void streamsTypedReportFromNeutralRequest() {
        AssistantTurnRequest request = request("Checkout fails with 500");
        List<AgentResult> results = List.of(AgentResult.success(Map.of("stage", "complete")));
        BugAnalysisReport report = new BugAnalysisReport(
            new BugReportSummary("Checkout failure", List.of("Submit order"), "200", "500"),
            false,
            List.of()
        );
        when(pipelineService.runPipeline(
            eq("bug-report-analysis-pipeline"),
            argThat(context -> "Checkout fails with 500".equals(context.payload().get("rawReportText")))))
            .thenReturn(Mono.just(results));
        when(mapper.toReport(results)).thenReturn(report);

        BugAnalysisUseCase useCase = new BugAnalysisUseCase(pipelineService, mapper);

        StepVerifier.create(useCase.streamTurn(request, UUID.randomUUID()))
            .expectNext(new AssistantStreamEvent.BugAnalysis(report))
            .verifyComplete();
    }

    private AssistantTurnRequest request(String query) {
        return new AssistantTurnRequest(
            query, UUID.randomUUID(), null, null, List.of(), null, null,
            List.of(), List.of(), List.of(), List.of(), null, null, UUID.randomUUID());
    }
}
