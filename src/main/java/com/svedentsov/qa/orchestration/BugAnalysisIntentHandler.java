package com.svedentsov.qa.orchestration;

import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.agent.AgentPipelineExecutionService;
import com.svedentsov.qa.agent.buganalysis.mappers.BugAnalysisMapper;
import com.svedentsov.qa.agent.routing.QueryIntent;
import com.svedentsov.qa.orchestration.dto.UniversalRequest;
import com.svedentsov.qa.orchestration.dto.UniversalResponse;
import com.svedentsov.qa.orchestration.dto.UniversalSyncResponse;
import com.svedentsov.qa.orchestration.handlers.IntentHandler;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.Map;
import java.util.UUID;

/**
 * Описывает вложенный компонент Bug Analysis Intent Handler, используемый в контуре универсального агентского workflow.
 */
@Service
@RequiredArgsConstructor
public class BugAnalysisIntentHandler implements IntentHandler {

    private final AgentPipelineExecutionService orchestratorService;
    private final BugAnalysisMapper bugAnalysisMapper;

    @Override
    public QueryIntent canHandle() {
        return QueryIntent.BUG_ANALYSIS;
    }

    @Override
    public Mono<UniversalSyncResponse> handleSync(UniversalRequest request, UUID taskId) {
        AgentContext bugAnalysisContext = new AgentContext(Map.of("rawReportText", request.query()));
        return orchestratorService.runPipeline("bug-report-analysis-pipeline", bugAnalysisContext)
                .map(bugAnalysisMapper::toReport)
                .map(report -> UniversalSyncResponse.from(report, canHandle()));
    }

    @Override
    public Flux<UniversalResponse> handleStream(UniversalRequest request, UUID taskId) {
        return handleSync(request, taskId)
                .map(UniversalResponse::from)
                .flux();
    }
}
