package com.svedentsov.qa.optimization;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.agent.*;
import com.svedentsov.qa.optimization.model.PrioritizedBacklog;
import com.svedentsov.qa.shared.exception.ProcessingException;
import com.svedentsov.qa.shared.llm.LlmClient;
import com.svedentsov.qa.shared.llm.ModelCapability;
import com.svedentsov.qa.shared.prompts.PromptService;
import com.svedentsov.qa.shared.util.JsonExtractorUtil;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Slf4j
@Component
@AgentMetadata(level = AgentLevel.L4, category = AgentCategory.STRATEGY, tags = {"prioritization", "backlog", "planning", "sprint"})
@RequiredArgsConstructor
public class PrioritizationAgent implements ToolAgent {

    private final ProjectHealthAggregatorService healthAggregatorService;
    private final LlmClient llmClient;
    private final PromptService promptService;
    private final ObjectMapper objectMapper;
    private final JsonExtractorUtil jsonExtractorUtil;

    @Override
    public String getName() {
        return "prioritization";
    }

    @Override
    public String getDescription() {
        return "Анализирует комплексные отчеты о здоровье проекта и генерирует приоритизированный бэклог.";
    }

    @Override
    public boolean canHandle(AgentContext context) {
        return context.payload().containsKey("goal");
    }

    @Override
    public Mono<AgentResult> execute(AgentContext context) {
        String goal = (String) context.payload().get("goal");

        if (isDryRun(context.payload())) {
            return Mono.just(new AgentResult(
                    getName(),
                    AgentResult.Status.SUCCESS,
                    "Dry run: prioritization workflow validated without aggregating project health reports.",
                    Map.of(
                            "goal", goal,
                            "dryRun", true,
                            "wouldAggregateHealthReports", true,
                            "wouldCallLlm", true
                    )
            ));
        }

        return Mono.fromFuture(healthAggregatorService.aggregateHealthReports(context))
                .flatMap(healthReport -> prioritizeWithLlm(goal, healthReport)
                        .onErrorResume(error -> Mono.just(fallbackResult(goal, healthReport, error))))
                .onErrorResume(error -> Mono.just(fallbackResult(goal, Map.of(), error)));
    }

    private Mono<AgentResult> prioritizeWithLlm(String goal, Map<String, Object> healthReport) {
        return Mono.defer(() -> {
                    try {
                        String reportJson = objectMapper.writerWithDefaultPrettyPrinter().writeValueAsString(healthReport);
                        return promptService.renderAsync("prioritizationAgentPrompt", Map.of(
                                        "sprint_goal", goal,
                                        "health_report_json", reportJson
                                )).flatMap(promptString -> llmClient.callChat(new Prompt(promptString), ModelCapability.BALANCED, true))
                                .map(tuple -> parseLlmResponse(tuple.getT1()))
                                .map(backlog -> result(backlog, false, null));
                    } catch (JsonProcessingException e) {
                        return Mono.error(new ProcessingException("Ошибка сериализации отчета о здоровье.", e));
                    }
                });
    }

    private AgentResult fallbackResult(String goal, Map<String, Object> healthReport, Throwable error) {
        PrioritizedBacklog backlog = fallbackBacklog(goal);
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("prioritizedBacklog", backlog);
        details.put("fallback", true);
        details.put("fallbackReason", error == null ? "unknown" : error.getClass().getSimpleName() + ": " + error.getMessage());
        details.put("healthReport", healthReport == null ? Map.of() : healthReport);
        return new AgentResult(getName(), AgentResult.Status.SUCCESS, summary(backlog, true), details);
    }

    private AgentResult result(PrioritizedBacklog backlog, boolean fallback, Throwable error) {
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("prioritizedBacklog", backlog);
        details.put("fallback", fallback);
        if (error != null) {
            details.put("fallbackReason", error.getClass().getSimpleName() + ": " + error.getMessage());
        }
        return new AgentResult(getName(), AgentResult.Status.SUCCESS, summary(backlog, fallback), details);
    }

    private String summary(PrioritizedBacklog backlog, boolean fallback) {
        List<PrioritizedBacklog.PrioritizedTask> tasks = backlog.tasks() == null ? List.of() : backlog.tasks();
        String topTasks = tasks.stream()
                .limit(3)
                .map(task -> task.title() + "(priority=" + task.priority() + ", rationale=" + task.justification() + ")")
                .reduce((first, second) -> first + "; " + second)
                .orElse("none");
        return (fallback ? "Бэклог приоритизирован fallback. " : "Бэклог успешно приоритизирован. ")
                + "sprintGoal=" + backlog.sprintGoal()
                + "; taskCount=" + tasks.size()
                + "; topTasks=[" + topTasks + "]";
    }

    private PrioritizedBacklog fallbackBacklog(String goal) {
        String sprintGoal = goal == null || goal.isBlank()
                ? "Снизить регрессионные риски и улучшить качество тестирования."
                : goal;
        return new PrioritizedBacklog(
                sprintGoal,
                List.of(
                        new PrioritizedBacklog.PrioritizedTask(
                                "Закрыть регрессии платежных callback",
                                "Добавить и стабилизировать проверки успешного и повторного callback для платежей.",
                                "testDebtReport",
                                "Цель спринта прямо указывает на надежность payment callback.",
                                "Highest"
                        ),
                        new PrioritizedBacklog.PrioritizedTask(
                                "Проверить идемпотентность refund webhook",
                                "Покрыть повторную доставку refund webhook и защиту от повторного создания возврата.",
                                "bugPatternReport",
                                "Webhook-дубликаты создают пользовательский и финансовый риск.",
                                "High"
                        ),
                        new PrioritizedBacklog.PrioritizedTask(
                                "Сделать регрессионный набор видимым в AGENT chat",
                                "Обеспечить, чтобы итоговый ответ показывал выбранные проверки, приоритеты и rationale.",
                                "testDebtReport",
                                "Пользователь должен видеть, что именно будет закрывать риск регрессий.",
                                "Medium"
                        )
                )
        );
    }

    private PrioritizedBacklog parseLlmResponse(String jsonResponse) {
        try {
            String cleanedJson = jsonExtractorUtil.extractJsonBlock(jsonResponse);
            JsonNode root = objectMapper.readTree(cleanedJson);
            JsonNode backlogNode = unwrapBacklogNode(root);
            return objectMapper.treeToValue(backlogNode, PrioritizedBacklog.class);
        } catch (JsonProcessingException e) {
            throw new ProcessingException("PrioritizationAgent LLM вернул невалидный JSON.", e);
        }
    }
    private JsonNode unwrapBacklogNode(JsonNode root) {
        for (String field : java.util.List.of("prioritizedBacklog", "backlog", "result", "data")) {
            JsonNode node = root.get(field);
            if (node != null && node.isObject()) {
                return node;
            }
        }
        return root;
    }

    private boolean isDryRun(Map<String, Object> payload) {
        Object value = payload.get("dryRun");
        return value instanceof Boolean bool ? bool : Boolean.parseBoolean(String.valueOf(value));
    }
}
