package com.example.ragollama.orchestration;

import com.example.ragollama.agent.AgentContext;
import com.example.ragollama.agent.AgentOrchestratorService;
import com.example.ragollama.agent.AgentResult;
import com.example.ragollama.agent.routing.QueryIntent;
import com.example.ragollama.orchestration.dto.UniversalRequest;
import com.example.ragollama.orchestration.dto.UniversalResponse;
import com.example.ragollama.orchestration.dto.UniversalSyncResponse;
import com.example.ragollama.orchestration.handlers.IntentHandler;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.UUID;
import java.util.concurrent.CompletableFuture;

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
    public CompletableFuture<UniversalSyncResponse> handleSync(UniversalRequest request, UUID taskId) {
        return handle(request).map(result -> UniversalSyncResponse.from(result.summary(), canHandle())).toFuture();
    }

    @Override
    public Flux<UniversalResponse> handleStream(UniversalRequest request, UUID taskId) {
        return handle(request)
                .flatMapMany(this::mapResultToStream);
    }

    private Mono<AgentResult> handle(UniversalRequest request) {
        String fullQuery = request.query().trim();
        // Парсим строку вида "@agentName остальной текст"
        String[] parts = fullQuery.substring(1).split("\\s+", 2);
        String agentName = parts[0];
        String userGoal = parts.length > 1 ? parts[1] : "";

        // Формируем "директиву" для планировщика, чтобы он использовал именно этот инструмент
        // и правильно смапил userGoal в аргументы агента.
        String directive = String.format("Strictly use the tool '%s' to fulfill this request: %s", agentName, userGoal);

        log.info("Прямой вызов агента '{}'. Директива для планировщика: {}", agentName, directive);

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
        // Базовый ответ - текстовое саммари
        Flux<UniversalResponse> responseFlux = Flux.just(new UniversalResponse.Content(result.summary()));

        // Пытаемся извлечь специфические артефакты из details
        var details = result.details();

        // 1. Код
        if (details.containsKey("generatedTestCode") || details.containsKey("code")) {
            String code = (String) details.getOrDefault("generatedTestCode", details.get("code"));
            String lang = (String) details.getOrDefault("language", "java");
            responseFlux = responseFlux.concatWith(Flux.just(new UniversalResponse.Code(code, lang, null)));
        }

        // 2. Баг-репорт
        if (details.containsKey("bugReportSummary")) {
            // Для упрощения сериализуем в JSON, но в идеале нужно добавить маппер
            try {
                String json = objectMapper.writerWithDefaultPrettyPrinter().writeValueAsString(details.get("bugReportSummary"));
                responseFlux = responseFlux.concatWith(Flux.just(new UniversalResponse.Content("\n```json\n" + json + "\n```")));
            } catch (Exception e) {
                log.warn("Ошибка сериализации отчета", e);
            }
        }

        // 3. Завершение
        return responseFlux.concatWith(Flux.just(new UniversalResponse.Done("Выполнение агента " + result.agentName() + " завершено.")));
    }
}
