package com.svedentsov.rag.agent.strategy.domain;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.rag.agent.AgentContext;
import com.svedentsov.rag.agent.AgentResult;
import com.svedentsov.rag.agent.QaAgent;
import com.svedentsov.rag.agent.strategy.model.FederatedReport;
import com.svedentsov.rag.shared.llm.LlmClient;
import com.svedentsov.rag.shared.llm.ModelCapability;
import com.svedentsov.rag.shared.prompts.PromptService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.core.task.AsyncTaskExecutor;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;

import java.util.Map;

@Slf4j
@Component
@RequiredArgsConstructor
public class FederatedInsightsAgent implements QaAgent {

    private final FederatedAnalyticsService analyticsService;
    private final LlmClient llmClient;
    private final PromptService promptService;
    private final ObjectMapper objectMapper;
    private final AsyncTaskExecutor applicationTaskExecutor;

    @Override
    public String getName() {
        return "federated-insights";
    }

    @Override
    public String getDescription() {
        return "Анализирует и сравнивает метрики качества по всем проектам, генерирует стратегический отчет.";
    }

    @Override
    public boolean canHandle(AgentContext context) {
        return true;
    }

    @Override
    public Mono<AgentResult> execute(AgentContext context) {
        return Mono.fromCallable(analyticsService::getProjectHealthSummaries)
                .subscribeOn(Schedulers.fromExecutor(applicationTaskExecutor))
                .flatMap(healthSummaries -> {
                    if (healthSummaries.isEmpty()) {
                        return Mono.just(new AgentResult(getName(), AgentResult.Status.SUCCESS, "Нет данных для федеративного анализа.", Map.of()));
                    }
                    try {
                        String summariesJson = objectMapper.writerWithDefaultPrettyPrinter().writeValueAsString(healthSummaries);
                        return promptService.renderAsync("federatedInsightsPrompt", Map.of("healthDataJson", summariesJson))
                                .flatMap(promptString -> llmClient.callChat(new Prompt(promptString), ModelCapability.BALANCED))
                                .map(tuple -> {
                                    String summary = tuple.getT1();
                                    FederatedReport report = new FederatedReport(summary, healthSummaries);
                                    return new AgentResult(
                                            getName(),
                                            AgentResult.Status.SUCCESS,
                                            "Федеративный анализ успешно завершен.",
                                            Map.of("federatedReport", report)
                                    );
                                });
                    } catch (JsonProcessingException e) {
                        return Mono.error(e);
                    }
                });
    }
}
