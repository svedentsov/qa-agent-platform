package com.svedentsov.qa.orchestration;

import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.agent.AgentPipelineExecutionService;
import com.svedentsov.qa.agent.buganalysis.mappers.BugAnalysisMapper;
import com.svedentsov.qa.agent.buganalysis.model.BugAnalysisReport;
import com.svedentsov.qa.agent.routing.QueryIntent;
import com.svedentsov.qa.assistant.contract.AssistantStreamEvent;
import com.svedentsov.qa.assistant.contract.AssistantTurnRequest;
import com.svedentsov.qa.orchestration.handlers.AssistantIntentHandler;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.Map;
import java.util.UUID;

/** Typed bug-analysis use case selected by the assistant router. */
@Service
@RequiredArgsConstructor
public class BugAnalysisUseCase implements AssistantIntentHandler {

    private final AgentPipelineExecutionService pipelineService;
    private final BugAnalysisMapper bugAnalysisMapper;

    @Override
    public QueryIntent intent() {
        return QueryIntent.BUG_ANALYSIS;
    }

    @Override
    public Mono<Void> execute(AssistantTurnRequest request, UUID taskId) {
        return analyze(request).then();
    }

    @Override
    public Flux<AssistantStreamEvent> streamTurn(AssistantTurnRequest request, UUID taskId) {
        return analyze(request)
            .map(report -> (AssistantStreamEvent) new AssistantStreamEvent.BugAnalysis(report))
            .flux();
    }

    private Mono<BugAnalysisReport> analyze(AssistantTurnRequest request) {
        AgentContext context = new AgentContext(Map.of("rawReportText", request.query()));
        return pipelineService.runPipeline("bug-report-analysis-pipeline", context)
            .map(bugAnalysisMapper::toReport);
    }
}
