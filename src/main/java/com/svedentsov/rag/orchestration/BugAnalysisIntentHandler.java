package com.svedentsov.rag.orchestration;

import com.svedentsov.rag.agent.AgentContext;
import com.svedentsov.rag.agent.AgentOrchestratorService;
import com.svedentsov.rag.agent.buganalysis.mappers.BugAnalysisMapper;
import com.svedentsov.rag.agent.routing.QueryIntent;
import com.svedentsov.rag.orchestration.dto.UniversalRequest;
import com.svedentsov.rag.orchestration.dto.UniversalResponse;
import com.svedentsov.rag.orchestration.dto.UniversalSyncResponse;
import com.svedentsov.rag.orchestration.handlers.IntentHandler;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.Map;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class BugAnalysisIntentHandler implements IntentHandler {

    private final AgentOrchestratorService orchestratorService;
    private final BugAnalysisMapper bugAnalysisMapper;

    @Override
    public QueryIntent canHandle() {
        return QueryIntent.BUG_ANALYSIS;
    }

    @Override
    public Mono<UniversalSyncResponse> handleSync(UniversalRequest request, UUID taskId) {
        AgentContext bugAnalysisContext = new AgentContext(Map.of("rawReportText", request.query()));
        return orchestratorService.invoke("bug-report-analysis-pipeline", bugAnalysisContext)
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
