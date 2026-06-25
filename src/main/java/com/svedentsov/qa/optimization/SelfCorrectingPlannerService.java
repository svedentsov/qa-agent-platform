package com.svedentsov.qa.optimization;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.agent.orchestration.model.ComputableGraph;
import com.svedentsov.qa.agent.testanalysis.domain.ReadOnlyChecklistAgent;
import com.svedentsov.qa.agent.registry.ToolRegistryService;
import com.svedentsov.qa.orchestration.security.PlannerPromptSanitizer;
import com.svedentsov.qa.shared.exception.LlmJsonResponseParseException;
import com.svedentsov.qa.shared.exception.ProcessingException;
import com.svedentsov.qa.shared.llm.LlmClient;
import com.svedentsov.qa.shared.llm.ModelCapability;
import com.svedentsov.qa.shared.prompts.PromptService;
import com.svedentsov.qa.shared.util.JsonExtractorUtil;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

@Slf4j
@Service
@RequiredArgsConstructor
public class SelfCorrectingPlannerService {

    private static final int MAX_CORRECTION_ATTEMPTS = 3;
    private static final Duration PLANNER_LLM_TIMEOUT = Duration.ofSeconds(45);

    private final LlmClient llmClient;
    private final ToolRegistryService toolRegistryService;
    private final PromptService promptService;
    private final ObjectMapper objectMapper;
    private final JsonExtractorUtil jsonExtractorUtil;
    private final PlanValidatorAgent planValidator;
    private final PlannerPromptSanitizer plannerPromptSanitizer;

    public Mono<List<ComputableGraph.Node>> createWorkflow(String goal, Map<String, Object> context) {
        if (hasExternalSideEffectIntent(goal) && !hasControlledExecutionContext(context)) {
            return Mono.error(new ProcessingException(
                    "Агентский сценарий заблокирован до планирования: действия во внешних сервисах требуют режима dryRun или контекста подтверждения."
            ));
        }
        Optional<List<ComputableGraph.Node>> deterministicPlan = deterministicReadOnlyPlan(goal, context);
        if (deterministicPlan.isPresent()) {
            return validateReadOnlyPlan(goal, context, deterministicPlan.get(), "deterministic read-only route");
        }
        return generatePlanAttempt(goal, context, null, null, 0);
    }

    private Mono<List<ComputableGraph.Node>> generatePlanAttempt(String goal, Map<String, Object> context, List<ComputableGraph.Node> flawedPlan, List<String> errors, int attempt) {
        if (attempt >= MAX_CORRECTION_ATTEMPTS) {
            return fallbackReadOnlyPlan(goal, context)
                    .map(plan -> validateFallbackPlan(goal, context, plan, attempt))
                    .orElseGet(() -> Mono.error(new ProcessingException("Не удалось сгенерировать валидный план после " + attempt + " попыток.")));
        }

        Mono<String> llmResponseMono;
        if (attempt == 0) {
            llmResponseMono = draftPlan(goal, context);
        } else {
            llmResponseMono = correctPlan(goal, flawedPlan, errors);
        }

        return llmResponseMono
                .flatMap(response -> {
                    List<ComputableGraph.Node> draftPlan;
                    try {
                        draftPlan = parseWorkflow(response);
                    } catch (LlmJsonResponseParseException e) {
                        log.warn("Planner response could not be parsed as a workflow plan (attempt {}). Starting correction.", attempt + 1);
                        return generatePlanAttempt(goal, context, Collections.emptyList(), List.of(e.getMessage()), attempt + 1);
                    }
                    return validateOrCorrectPlan(goal, context, draftPlan, attempt);
                })
                .onErrorResume(error -> {
                    if (error instanceof ProcessingException && error.getMessage() != null
                            && error.getMessage().startsWith("Не удалось сгенерировать валидный план")) {
                        return Mono.error(error);
                    }
                    log.warn("Planner attempt failed or timed out (attempt {}). Starting correction.", attempt + 1, error);
                    return generatePlanAttempt(goal, context, safeFlawedPlan(flawedPlan), List.of(errorMessage(error)), attempt + 1);
                });
    }

    private Mono<List<ComputableGraph.Node>> validateOrCorrectPlan(String goal, Map<String, Object> context, List<ComputableGraph.Node> draftPlan, int attempt) {
        return planValidator.execute(new AgentContext(validationPayload(draftPlan, context)))
                .flatMap(validationResult -> {
                    boolean isValid = (boolean) validationResult.details().get("isValid");
                    if (isValid) {
                        log.info("Сгенерированный план успешно прошел валидацию (попытка {}).", attempt + 1);
                        return Mono.just(draftPlan);
                    } else {
                        log.warn("План не прошел валидацию (попытка {}). Запуск цикла коррекции...", attempt + 1);
                        List<String> validationErrors = (List<String>) validationResult.details().get("errors");
                        return generatePlanAttempt(goal, context, draftPlan, validationErrors, attempt + 1);
                    }
                });
    }

    private Mono<List<ComputableGraph.Node>> validateFallbackPlan(String goal, Map<String, Object> context, List<ComputableGraph.Node> fallbackPlan, int attempt) {
        log.warn("Planner did not produce a valid workflow after {} attempts. Using read-only explainer fallback.", attempt);
        return validateReadOnlyPlan(goal, context, fallbackPlan, "read-only explainer fallback")
                .onErrorMap(error -> new ProcessingException("Не удалось сгенерировать валидный план после " + attempt
                        + " попыток. Fallback plan rejected: " + errorMessage(error), error));
    }

    private Mono<List<ComputableGraph.Node>> validateReadOnlyPlan(String goal, Map<String, Object> context, List<ComputableGraph.Node> readOnlyPlan, String routeName) {
        log.info("Using {} for agent workflow goal '{}'.", routeName, goal);
        return planValidator.execute(new AgentContext(validationPayload(readOnlyPlan, context)))
                .flatMap(validationResult -> {
                    boolean isValid = (boolean) validationResult.details().get("isValid");
                    if (isValid) {
                        return Mono.just(readOnlyPlan);
                    }
                    List<String> validationErrors = (List<String>) validationResult.details().get("errors");
                    return Mono.error(new ProcessingException(routeName + " rejected by plan validator: " + validationErrors));
                });
    }

    private List<ComputableGraph.Node> safeFlawedPlan(List<ComputableGraph.Node> flawedPlan) {
        return flawedPlan == null ? Collections.emptyList() : flawedPlan;
    }

    private String errorMessage(Throwable error) {
        if (error == null) {
            return "Unknown planner error";
        }
        String message = error.getMessage();
        return message == null || message.isBlank() ? error.getClass().getSimpleName() : message;
    }

    private Optional<List<ComputableGraph.Node>> fallbackReadOnlyPlan(String goal, Map<String, Object> context) {
        if (hasExternalSideEffectIntent(goal)) {
            return Optional.empty();
        }
        return Optional.of(readOnlyExplainerPlan(goal, readOnlyTechnicalContext(Map.of(
                "mode", "AGENT",
                "fallbackReason", "Планировщик не смог построить валидный инструментальный план"
        ), context)));
    }

    private Optional<List<ComputableGraph.Node>> deterministicReadOnlyPlan(String goal, Map<String, Object> context) {
        if (!isAgentModeContext(context) || !isReadOnlyChecklistLikeRequest(goal) || hasExternalSideEffectIntent(goal)) {
            return Optional.empty();
        }
        return Optional.of(readOnlyChecklistPlan(goal, readOnlyTechnicalContext(Map.of(
                "mode", "AGENT",
                "route", "deterministic-checklist",
                "reason", "Чеклист является read-only генерацией ответа и не требует LLM-планирования или LLM-выполнения инструментов"
        ), context)));
    }

    private Map<String, Object> readOnlyTechnicalContext(Map<String, Object> routeContext, Map<String, Object> workflowContext) {
        Map<String, Object> technicalContext = new LinkedHashMap<>(routeContext);
        copyContextValue(workflowContext, technicalContext, "knowledgeContext");
        copyContextValue(workflowContext, technicalContext, "fileIds");
        copyContextValue(workflowContext, technicalContext, "knowledgePageIds");
        return technicalContext;
    }

    private void copyContextValue(Map<String, Object> source, Map<String, Object> target, String key) {
        if (source == null || !source.containsKey(key)) {
            return;
        }
        target.put(key, source.get(key));
    }

    private List<ComputableGraph.Node> readOnlyExplainerPlan(String goal, Map<String, Object> technicalContext) {
        return readOnlyPlan(goal, technicalContext, "explain-request", "explainer");
    }

    private List<ComputableGraph.Node> readOnlyChecklistPlan(String goal, Map<String, Object> technicalContext) {
        return readOnlyPlan(goal, technicalContext, "read-only-checklist", ReadOnlyChecklistAgent.NAME);
    }

    private List<ComputableGraph.Node> readOnlyPlan(String goal, Map<String, Object> technicalContext, String stepId, String agentName) {
        Map<String, Object> arguments = new LinkedHashMap<>();
        arguments.put("userQuestion", goal);
        arguments.put("technicalContext", technicalContext);
        return List.of(new ComputableGraph.Node(
                stepId,
                agentName,
                arguments,
                List.of()
        ));
    }

    private boolean hasExternalSideEffectIntent(String goal) {
        if (goal == null || goal.isBlank()) {
            return false;
        }
        String normalized = goal.toLowerCase(Locale.ROOT);
        return List.of(
                "jira",
                "confluence",
                "slack",
                "webhook",
                "deploy",
                "commit",
                "push",
                "merge",
                "pull request",
                "create issue",
                "open issue",
                "create ticket",
                "open ticket",
                "send email",
                "notify",
                "notification",
                "write file",
                "delete",
                "remove",
                "update database",
                "ci/cd",
                "pipeline"
        ).stream().anyMatch(normalized::contains);
    }

    private boolean hasControlledExecutionContext(Map<String, Object> context) {
        if (context == null || context.isEmpty()) {
            return false;
        }
        return truthy(context.get("dryRun"))
                || truthy(context.get("resumedAfterApproval"))
                || hasText(context.get("approvalId"));
    }

    private boolean isAgentModeContext(Map<String, Object> context) {
        if (context == null) {
            return false;
        }
        Object mode = context.get("mode");
        return mode != null && "AGENT".equalsIgnoreCase(String.valueOf(mode));
    }

    private boolean isReadOnlyChecklistLikeRequest(String goal) {
        if (goal == null || goal.isBlank()) {
            return false;
        }
        String normalized = goal.toLowerCase(Locale.ROOT);
        boolean explicitChecklistRequest = List.of(
                "checklist",
                "check-list",
                "test checklist",
                "qa checklist",
                "чеклист",
                "чек-лист",
                "список проверок",
                "план проверок"
        ).stream().anyMatch(normalized::contains);
        if (explicitChecklistRequest) {
            return true;
        }
        if (normalized.contains("smoke")) {
            return true;
        }
        return List.of(
                "sanity test",
                "sanity check",
                "release readiness",
                "acceptance checklist"
        ).stream().anyMatch(normalized::contains);
    }

    private boolean truthy(Object value) {
        return value instanceof Boolean bool ? bool : Boolean.parseBoolean(String.valueOf(value));
    }

    private boolean hasText(Object value) {
        return value != null && !String.valueOf(value).isBlank();
    }

    private Map<String, Object> validationPayload(List<ComputableGraph.Node> draftPlan, Map<String, Object> context) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("plan", draftPlan);
        payload.put(PlanValidatorAgent.WORKFLOW_CONTEXT_KEY, context == null ? Map.of() : context);
        return payload;
    }

    private Mono<String> draftPlan(String goal, Map<String, Object> context) {
        String availableToolsJson = toolRegistryService.getToolDescriptionsAsJson();
        try {
            PlannerPromptSanitizer.SanitizedPlannerInput sanitized = plannerPromptSanitizer.sanitize(goal, context);
            String contextAsJson = objectMapper.writeValueAsString(sanitized.context());
            String sanitizationReportJson = objectMapper.writeValueAsString(sanitized.report());
            return promptService.renderAsync("workflowPlannerPrompt", Map.of(
                    "goal", sanitized.goal(),
                    "tools", availableToolsJson,
                    "context", contextAsJson,
                    "sanitization_report", sanitizationReportJson
            )).flatMap(promptString -> llmClient.callChat(new Prompt(promptString), ModelCapability.BALANCED, true)
                    .timeout(PLANNER_LLM_TIMEOUT)
                    .map(tuple -> tuple.getT1()));
        } catch (JsonProcessingException e) {
            return Mono.error(new ProcessingException("Ошибка подготовки контекста для Workflow-планировщика.", e));
        }
    }

    private Mono<String> correctPlan(String goal, List<ComputableGraph.Node> flawedPlan, List<String> errors) {
        try {
            String sanitizedGoal = plannerPromptSanitizer.sanitize(goal, Map.of()).goal();
            String flawedPlanJson = objectMapper.writeValueAsString(flawedPlan);
            String errorsJson = objectMapper.writeValueAsString(errors);
            String availableToolsJson = toolRegistryService.getToolDescriptionsAsJson();
            return promptService.renderAsync("planCorrectionPrompt", Map.of(
                    "goal", sanitizedGoal,
                    "flawed_plan_json", flawedPlanJson,
                    "validation_errors_json", errorsJson,
                    "tools", availableToolsJson
            )).flatMap(promptString -> llmClient.callChat(new Prompt(promptString), ModelCapability.BALANCED, true)
                    .timeout(PLANNER_LLM_TIMEOUT)
                    .map(tuple -> tuple.getT1()));
        } catch (JsonProcessingException e) {
            return Mono.error(new ProcessingException("Ошибка подготовки контекста для коррекции плана.", e));
        }
    }

    private List<ComputableGraph.Node> parseWorkflow(String jsonResponse) {
        try {
            String cleanedJson = jsonExtractorUtil.extractJsonBlock(jsonResponse);
            if (cleanedJson.isEmpty()) {
                return Collections.emptyList();
            }

            JsonNode rootNode = objectMapper.readTree(cleanedJson);
            Optional<JsonNode> planNode = findWorkflowPlanArray(rootNode);
            if (planNode.isPresent()) {
                return toWorkflowNodes(planNode.get());
            }

            throw new LlmJsonResponseParseException("Ожидался JSON-массив или объект с ключом 'plan'/'steps', но получена иная структура.", null, jsonResponse);

        } catch (JsonProcessingException e) {
            throw new LlmJsonResponseParseException("Планировщик LLM вернул невалидный JSON-workflow.", e, jsonResponse);
        }
    }

    private Optional<JsonNode> findWorkflowPlanArray(JsonNode node) {
        if (node == null || node.isMissingNode() || node.isNull()) {
            return Optional.empty();
        }
        if (node.isArray()) {
            return Optional.of(node);
        }
        if (!node.isObject()) {
            return Optional.empty();
        }

        for (String fieldName : List.of("plan", "steps", "nodes", "workflow", "workflowPlan", "workflow_plan", "tasks", "actions")) {
            Optional<JsonNode> candidate = planArrayFrom(node.get(fieldName));
            if (candidate.isPresent()) {
                return candidate;
            }
        }

        Iterator<Map.Entry<String, JsonNode>> fields = node.fields();
        while (fields.hasNext()) {
            Optional<JsonNode> nested = planArrayFrom(fields.next().getValue());
            if (nested.isPresent()) {
                return nested;
            }
        }
        return Optional.empty();
    }

    private Optional<JsonNode> planArrayFrom(JsonNode node) {
        if (node == null || node.isMissingNode() || node.isNull()) {
            return Optional.empty();
        }
        if (node.isArray() && looksLikeWorkflowArray(node)) {
            return Optional.of(node);
        }
        if (node.isObject()) {
            return findWorkflowPlanArray(node);
        }
        return Optional.empty();
    }

    private boolean looksLikeWorkflowArray(JsonNode arrayNode) {
        if (!arrayNode.isArray() || arrayNode.isEmpty()) {
            return true;
        }
        JsonNode first = unwrapNode(arrayNode.get(0));
        return first.isObject()
                && (hasAny(first, "agentName", "agent_name", "agent", "toolName", "tool_name", "tool", "name")
                || hasAny(first, "id", "nodeId", "node_id", "stepId", "step_id"));
    }

    private List<ComputableGraph.Node> toWorkflowNodes(JsonNode planNode) {
        List<ComputableGraph.Node> nodes = new ArrayList<>();
        int index = 0;
        for (JsonNode rawNode : planNode) {
            JsonNode node = unwrapNode(rawNode);
            if (!node.isObject()) {
                throw new LlmJsonResponseParseException("Workflow step must be a JSON object.", null, rawNode.toString());
            }

            String agentName = firstText(node, "agentName", "agent_name", "agent", "toolName", "tool_name", "tool", "name");
            String id = firstText(node, "id", "nodeId", "node_id", "stepId", "step_id");
            Map<String, Object> arguments = firstMap(node, "arguments", "args", "input", "payload", "params", "parameters");
            List<String> dependencies = firstStringList(node, "dependencies", "dependsOn", "depends_on", "after");
            nodes.add(new ComputableGraph.Node(
                    normalizeStepId(id, agentName, index),
                    agentName,
                    arguments,
                    dependencies
            ));
            index++;
        }
        return nodes;
    }

    private JsonNode unwrapNode(JsonNode node) {
        if (node == null || !node.isObject()) {
            return node;
        }
        for (String fieldName : List.of("node", "step", "task", "action", "selectedNode", "selectedTool")) {
            JsonNode nested = node.get(fieldName);
            if (nested != null && nested.isObject()) {
                return nested;
            }
        }
        return node;
    }

    private String normalizeStepId(String id, String agentName, int index) {
        if (id != null && !id.isBlank()) {
            return id;
        }
        if (agentName != null && !agentName.isBlank()) {
            return agentName + "-" + (index + 1);
        }
        return "step-" + (index + 1);
    }

    private boolean hasAny(JsonNode node, String... fieldNames) {
        for (String fieldName : fieldNames) {
            if (node.has(fieldName)) {
                return true;
            }
        }
        return false;
    }

    private String firstText(JsonNode node, String... fieldNames) {
        for (String fieldName : fieldNames) {
            JsonNode value = node.get(fieldName);
            if (value != null && value.isTextual() && !value.asText().isBlank()) {
                return value.asText();
            }
        }
        return null;
    }

    private Map<String, Object> firstMap(JsonNode node, String... fieldNames) {
        for (String fieldName : fieldNames) {
            JsonNode value = node.get(fieldName);
            if (value != null && value.isObject()) {
                return objectMapper.convertValue(value, new TypeReference<>() {
                });
            }
        }
        return Map.of();
    }

    private List<String> firstStringList(JsonNode node, String... fieldNames) {
        for (String fieldName : fieldNames) {
            JsonNode value = node.get(fieldName);
            if (value == null || value.isMissingNode() || value.isNull()) {
                continue;
            }
            if (value.isArray()) {
                List<String> result = new ArrayList<>();
                for (JsonNode item : value) {
                    if (item.isTextual() && !item.asText().isBlank()) {
                        result.add(item.asText());
                    }
                }
                return result;
            }
            if (value.isTextual() && !value.asText().isBlank()) {
                return List.of(value.asText());
            }
        }
        return List.of();
    }
}
