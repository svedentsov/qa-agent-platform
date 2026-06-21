package com.svedentsov.qa.orchestration;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.agent.AgentContext;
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

import java.util.UUID;

@Slf4j
@Service
@RequiredArgsConstructor
public class DirectInvocationHandler implements IntentHandler {

    private final AgentOrchestratorService orchestratorService;
    private final ObjectMapper objectMapper;

    @Override
    public QueryIntent canHandle() {
        return QueryIntent.DIRECT_INVOCATION;
    }

    @Override
    public Mono<UniversalSyncResponse> handleSync(UniversalRequest request, UUID taskId) {
        return handle(request).map(result -> UniversalSyncResponse.from(result.summary(), canHandle()));
    }

    @Override
    public Flux<UniversalResponse> handleStream(UniversalRequest request, UUID taskId) {
        return Flux.concat(
                Flux.just(new UniversalResponse.StatusUpdate("Выполняю агента...")),
                handle(request).flatMapMany(this::mapResultToStream)
        );
    }

    private Mono<AgentResult> handle(UniversalRequest request) {
        String fullQuery = request.query().trim();
        String[] parts = fullQuery.substring(1).split("\\s+", 2);
        String agentName = parts[0];
        String userGoal = parts.length > 1 ? parts[1] : "";
        String directive = String.format("Strictly use the tool '%s' to fulfill this request: %s", agentName, userGoal);
        log.info("Прямой вызов агента через команду '/'. Агент: '{}'. Цель: {}", agentName, userGoal);
        AgentContext context = request.toAgentContext();
        return orchestratorService.invokeWorkflow(directive, context)
                .map(results -> {
                    if (results.isEmpty()) {
                        return new AgentResult(agentName, AgentResult.Status.FAILURE, "Агент не вернул результатов.", java.util.Map.of());
                    }
                    return results.getLast();
                });
    }

    private Flux<UniversalResponse> mapResultToStream(AgentResult result) {
        Flux<UniversalResponse> responseFlux = Flux.just(new UniversalResponse.Content(result.summary()));
        var details = result.details();
        if (details.containsKey("generatedTestCode") || details.containsKey("code")) {
            String code = (String) details.getOrDefault("generatedTestCode", details.get("code"));
            String lang = (String) details.getOrDefault("language", "java");
            responseFlux = responseFlux.concatWith(Flux.just(new UniversalResponse.Code(code, lang, null)));
        }
        if (details.containsKey("bugReportSummary")) {
            try {
                String json = objectMapper.writerWithDefaultPrettyPrinter().writeValueAsString(details.get("bugReportSummary"));
                responseFlux = responseFlux.concatWith(Flux.just(new UniversalResponse.Content("\n```json\n" + json + "\n```")));
            } catch (Exception e) {
                log.warn("Ошибка сериализации отчета", e);
            }
        }

        return responseFlux.concatWith(Flux.just(new UniversalResponse.Done("Выполнение команды для агента " + result.agentName() + " завершено.")));
    }
}
