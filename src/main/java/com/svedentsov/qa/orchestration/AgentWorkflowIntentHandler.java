package com.svedentsov.qa.orchestration;

import com.svedentsov.qa.agent.AgentOrchestratorService;
import com.svedentsov.qa.agent.AgentResult;
import com.svedentsov.qa.agent.routing.QueryIntent;
import com.svedentsov.qa.orchestration.dto.UniversalRequest;
import com.svedentsov.qa.orchestration.dto.UniversalResponse;
import com.svedentsov.qa.orchestration.dto.UniversalSyncResponse;
import com.svedentsov.qa.orchestration.handlers.IntentHandler;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.List;
import java.util.UUID;

@Slf4j
@Service
@RequiredArgsConstructor
public class AgentWorkflowIntentHandler implements IntentHandler {

    private final AgentOrchestratorService orchestratorService;
    private final DialogManager dialogManager;

    @Override
    public QueryIntent canHandle() {
        return QueryIntent.AGENT_WORKFLOW;
    }

    @Override
    public Mono<UniversalSyncResponse> handleSync(UniversalRequest request, UUID taskId) {
        return dialogManager.findOrCreateSession(request.sessionId())
                .flatMap(session -> orchestratorService.invokeWorkflow(request.query(), request.toAgentContext())
                        .map(this::summarizeResults)
                        .flatMap(answer -> dialogManager.saveTurn(
                                        session,
                                        request.query(),
                                        answer,
                                        taskId,
                                        null,
                                        request.parentMessageId(),
                                        request.fileIds(),
                                        request.knowledgePageIds(),
                                        request.promptUsages()
                                )
                                .thenReturn(UniversalSyncResponse.from(answer, canHandle()))));
    }

    @Override
    public Flux<UniversalResponse> handleStream(UniversalRequest request, UUID taskId) {
        return Flux.concat(
                        Flux.just(new UniversalResponse.StatusUpdate("Запускаю агентский workflow...")),
                        dialogManager.findOrCreateSession(request.sessionId())
                                .flatMapMany(session -> orchestratorService.invokeWorkflow(request.query(), request.toAgentContext())
                                        .map(this::summarizeResults)
                                        .flatMapMany(answer -> dialogManager.saveTurn(
                                                        session,
                                                        request.query(),
                                                        answer,
                                                        taskId,
                                                        null,
                                                        request.parentMessageId(),
                                                        request.fileIds(),
                                                        request.knowledgePageIds(),
                                                        request.promptUsages()
                                                )
                                                .thenMany(Flux.<UniversalResponse>just(
                                                        new UniversalResponse.Content(answer),
                                                        new UniversalResponse.Done("Агентский workflow завершен.")
                                                ))))
                )
                .onErrorResume(error -> {
                    log.error("Agent workflow failed: {}", error.getMessage(), error);
                    return Flux.just(new UniversalResponse.Error("Ошибка агентского workflow: " + error.getMessage()));
                });
    }

    private String summarizeResults(List<AgentResult> results) {
        if (results == null || results.isEmpty()) {
            return "Агентский workflow завершился без результата.";
        }
        if (results.size() == 1) {
            return summaryOrStatus(results.getFirst());
        }

        StringBuilder summary = new StringBuilder("Агентский workflow завершен:\n");
        for (AgentResult result : results) {
            String agentName = result.agentName() == null || result.agentName().isBlank()
                    ? "agent"
                    : result.agentName();
            summary.append("- ")
                    .append(agentName)
                    .append(": ")
                    .append(summaryOrStatus(result))
                    .append('\n');
        }
        return summary.toString().trim();
    }

    private String summaryOrStatus(AgentResult result) {
        if (result.summary() != null && !result.summary().isBlank()) {
            return result.summary();
        }
        return "Статус: " + result.status();
    }
}
