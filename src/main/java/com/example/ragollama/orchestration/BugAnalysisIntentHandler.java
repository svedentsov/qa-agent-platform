package com.example.ragollama.orchestration;

import com.example.ragollama.agent.AgentContext;
import com.example.ragollama.agent.AgentOrchestratorService;
import com.example.ragollama.agent.buganalysis.mappers.BugAnalysisMapper;
import com.example.ragollama.agent.routing.QueryIntent;
import com.example.ragollama.orchestration.dto.UniversalRequest;
import com.example.ragollama.orchestration.dto.UniversalResponse;
import com.example.ragollama.orchestration.dto.UniversalSyncResponse;
import com.example.ragollama.orchestration.handlers.IntentHandler;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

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
    public CompletableFuture<UniversalSyncResponse> handleSync(UniversalRequest request, UUID taskId) {
        AgentContext bugAnalysisContext = new AgentContext(Map.of("rawReportText", request.query()));
        return orchestratorService.invoke("bug-report-analysis-pipeline", bugAnalysisContext)
                .map(bugAnalysisMapper::toReport)
                .map(report -> UniversalSyncResponse.from(report, canHandle()))
                .toFuture();
    }

    @Override
    public Flux<UniversalResponse> handleStream(UniversalRequest request, UUID taskId) {
        return Mono.fromFuture(() -> handleSync(request, taskId))
                .map(UniversalResponse::from)
                .flux();
    }
}
