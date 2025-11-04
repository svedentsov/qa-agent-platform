package com.example.ragollama.agent.autonomy;

import com.example.ragollama.agent.AgentContext;
import com.example.ragollama.agent.AgentOrchestratorService;
import com.example.ragollama.agent.AgentResult;
import com.example.ragollama.agent.QaAgent;
import com.example.ragollama.agent.jira.model.JiraTicketRequest;
import com.example.ragollama.agent.orchestration.model.ComputableGraph;
import com.example.ragollama.optimization.ProjectHealthAggregatorService;
import com.example.ragollama.shared.exception.ProcessingException;
import com.example.ragollama.shared.llm.LlmClient;
import com.example.ragollama.shared.llm.ModelCapability;
import com.example.ragollama.shared.prompts.PromptService;
import com.example.ragollama.shared.util.JsonExtractorUtil;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Collectors;

/**
 * AI-агент, который автономно анализирует состояние проекта, проводит триаж
 * проблем и создает план по их устранению в виде задач в Jira.
 * <p>
 * Этот агент является вершиной аналитической системы, действуя как
 * проактивный AI Team Lead, который следит за здоровьем кодовой базы.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class AutonomousMaintenanceAgent implements QaAgent {

    private final ProjectHealthAggregatorService healthAggregatorService;
    private final AgentOrchestratorService orchestratorService;
    private final LlmClient llmClient;
    private final PromptService promptService;
    private final ObjectMapper objectMapper;
    private final JsonExtractorUtil jsonExtractorUtil;

    /**
     * {@inheritDoc}
     */
    @Override
    public String getName() {
        return "autonomous-maintenance-agent";
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public String getDescription() {
        return "Автономно анализирует состояние проекта, выявляет техдолг и создает задачи на его устранение.";
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public boolean canHandle(AgentContext context) {
        return true;
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public Mono<AgentResult> execute(AgentContext context) {
        log.info("Запуск автономного агента по обслуживанию...");
        return Mono.fromFuture(healthAggregatorService.aggregateHealthReports(context))
                .flatMap(healthReport -> {
                    if (healthReport.isEmpty()) {
                        String summary = "Анализ завершен. Критичного технического долга не обнаружено.";
                        log.info(summary);
                        return Mono.just(new AgentResult(getName(), AgentResult.Status.SUCCESS, summary, Map.of()));
                    }
                    try {
                        String reportsJson = objectMapper.writerWithDefaultPrettyPrinter().writeValueAsString(healthReport);
                        String promptString = promptService.render("autonomousTriagePrompt", Map.of("reportsJson", reportsJson));
                        return llmClient.callChat(new Prompt(promptString), ModelCapability.BALANCED, true)
                                .flatMap(tuple -> {
                                    List<JiraTicketRequest> ticketsToCreate = parseLlmResponse(tuple.getT1());
                                    if (ticketsToCreate.isEmpty()) {
                                        return Mono.just(new AgentResult(getName(), AgentResult.Status.SUCCESS, "Анализ завершен. Новых задач по техдолгу не создано.", Map.of()));
                                    }
                                    ComputableGraph graph = buildGraphFromJiraRequests(ticketsToCreate);
                                    return orchestratorService.invokeGraph(graph, new AgentContext(Map.of()))
                                            .map(executionResults -> {
                                                String summary = "Автономный анализ завершен. Создан план по созданию " + executionResults.size() + " тикетов, ожидающих утверждения.";
                                                return new AgentResult(
                                                        getName(),
                                                        AgentResult.Status.SUCCESS,
                                                        summary,
                                                        Map.of("createdTicketsPlan", executionResults)
                                                );
                                            });
                                });
                    } catch (JsonProcessingException e) {
                        return Mono.error(new ProcessingException("Ошибка сериализации отчетов для триажа", e));
                    }
                });
    }

    /**
     * Преобразует список запросов на создание тикетов в исполняемый граф.
     * В данном случае, это параллельное выполнение независимых задач.
     *
     * @param tickets Список запросов.
     * @return Объект {@link ComputableGraph}.
     */
    private ComputableGraph buildGraphFromJiraRequests(List<JiraTicketRequest> tickets) {
        AtomicInteger counter = new AtomicInteger(0);
        List<ComputableGraph.Node> nodes = tickets.stream()
                .map(ticket -> new ComputableGraph.Node(
                        "create_ticket_" + counter.getAndIncrement(),
                        "jira-ticket-creator",
                        Map.of("title", ticket.title(), "description", ticket.description()),
                        List.of() // Все задачи создаются параллельно, зависимостей нет
                ))
                .collect(Collectors.toList());
        return new ComputableGraph(nodes);
    }

    /**
     * Безопасно парсит JSON-ответ от LLM, содержащий список тикетов для создания.
     *
     * @param jsonResponse Ответ от LLM.
     * @return Список объектов {@link JiraTicketRequest}.
     * @throws ProcessingException если парсинг не удался.
     */
    private List<JiraTicketRequest> parseLlmResponse(String jsonResponse) {
        try {
            String cleanedJson = jsonExtractorUtil.extractJsonBlock(jsonResponse);
            return objectMapper.readValue(cleanedJson, new TypeReference<>() {
            });
        } catch (JsonProcessingException e) {
            throw new ProcessingException("LLM вернула невалидный JSON для создания тикетов.", e);
        }
    }
}
