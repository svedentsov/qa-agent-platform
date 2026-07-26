package com.svedentsov.qa.scaffolding;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.agent.AgentCategory;
import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.agent.AgentLevel;
import com.svedentsov.qa.agent.AgentMetadata;
import com.svedentsov.qa.agent.AgentPipeline;
import com.svedentsov.qa.agent.AgentPipelineExecutionService;
import com.svedentsov.qa.agent.AgentResult;
import com.svedentsov.qa.agent.ToolAgent;
import com.svedentsov.qa.shared.exception.ProcessingException;
import com.svedentsov.qa.shared.llm.LlmClient;
import com.svedentsov.qa.shared.llm.ModelCapability;
import com.svedentsov.qa.shared.prompts.PromptService;
import com.svedentsov.qa.shared.util.JsonExtractorUtil;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

@Slf4j
@Component
@AgentMetadata(level = AgentLevel.L5, category = AgentCategory.STRATEGY, tags = {"orchestration", "governor", "delegation", "executive"})
@RequiredArgsConstructor
public class ExecutiveOrchestratorAgent implements ToolAgent {

    private static final String DEFAULT_PIPELINE = "executive-governor-pipeline";
    private static final String PLANNING_EVALUATION_KEY = "planningEvaluation";
    private static final Set<String> EXECUTIVE_PIPELINES = Set.of(
            DEFAULT_PIPELINE,
            "policy-and-safety-governor-pipeline",
            "architectural-evolution-pipeline"
    );

    private final ObjectProvider<List<AgentPipeline>> pipelinesProvider;
    private final ObjectProvider<AgentPipelineExecutionService> orchestratorProvider;
    private final LlmClient llmClient;
    private final PromptService promptService;
    private final ObjectMapper objectMapper;
    private final JsonExtractorUtil jsonExtractorUtil;

    private record PipelineChoice(String pipelineName, Map<String, Object> arguments) {
    }

    @Override
    public String getName() {
        return "executive-governor";
    }

    @Override
    public String getDescription() {
        return "Analyzes a business goal and delegates it to a bounded executive strategy workflow.";
    }

    @Override
    public boolean canHandle(AgentContext context) {
        return context.payload().containsKey("business_goal");
    }

    @Override
    public Mono<AgentResult> execute(AgentContext context) {
        String goal = text(context.payload().get("business_goal"), "Improve product quality");
        String availablePipelines = getAvailableL4Pipelines();

        Mono<PipelineChoice> choiceMono = parseBoolean(context.payload().get("useLlmSelection"))
                ? chooseWithLlm(goal, availablePipelines)
                : Mono.just(deterministicChoice(goal, context.payload()));

        return choiceMono.flatMap(choice -> {
            log.info("Executive governor selected pipeline '{}' for goal '{}'", choice.pipelineName(), goal);
            if (isDryRun(context.payload())) {
                return Mono.just(dryRunResult(goal, choice, availablePipelines));
            }
            if (parseBoolean(context.payload().get("invokePipeline"))) {
                AgentContext pipelineContext = new AgentContext(choice.arguments() != null ? choice.arguments() : Map.of());
                return orchestratorProvider.getObject().runPipeline(choice.pipelineName(), pipelineContext)
                        .map(results -> invokedPipelineResult(
                                goal,
                                choice,
                                availablePipelines,
                                results,
                                context.payload()
                        ));
            }
            return Mono.just(localDelegationResult(goal, choice, availablePipelines, context.payload()));
        });
    }

    private Mono<PipelineChoice> chooseWithLlm(String goal, String availablePipelines) {
        return promptService.renderAsync("zeusGovernorPrompt", Map.of(
                "business_goal", goal,
                "l4_pipelines", availablePipelines
        )).flatMap(promptString -> llmClient.callChat(new Prompt(promptString), ModelCapability.BALANCED, true))
                .map(tuple -> parseLlmResponse(tuple.getT1()));
    }

    private PipelineChoice deterministicChoice(String goal, Map<String, Object> payload) {
        String explicitPipeline = firstText(payload, "pipelineName", "pipeline_name", "selectedPipeline", "pipeline");
        String pipelineName = hasText(explicitPipeline) ? explicitPipeline : choosePipelineName(goal);

        Map<String, Object> arguments = new LinkedHashMap<>();
        arguments.put("businessGoal", goal);
        copyIfPresent(payload, arguments, "portfolioMetrics");
        copyIfPresent(payload, arguments, "criticalRisks");
        copyIfPresent(payload, arguments, "timeHorizon");
        copyIfPresent(payload, arguments, "projectIds");
        return new PipelineChoice(pipelineName, arguments);
    }

    private String choosePipelineName(String goal) {
        String normalized = goal == null ? "" : goal.toLowerCase();
        if (normalized.contains("policy") || normalized.contains("security") || normalized.contains("compliance")
                || normalized.contains("безопас") || normalized.contains("комплаен")) {
            return "policy-and-safety-governor-pipeline";
        }
        if (normalized.contains("architecture") || normalized.contains("архитект")) {
            return "architectural-evolution-pipeline";
        }
        return DEFAULT_PIPELINE;
    }

    private AgentResult dryRunResult(String goal, PipelineChoice choice, String availablePipelines) {
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("businessGoal", goal);
        details.put("selectedPipeline", choice.pipelineName());
        details.put("pipelineArguments", choice.arguments() != null ? choice.arguments() : Map.of());
        details.put("availablePipelines", availablePipelines);
        details.put("dryRun", true);
        return new AgentResult(
                getName(),
                AgentResult.Status.SUCCESS,
                "Dry run: pipeline selected but not invoked.",
                details
        );
    }

    private AgentResult localDelegationResult(
            String goal,
            PipelineChoice choice,
            String availablePipelines,
            Map<String, Object> payload
    ) {
        List<Map<String, Object>> initiatives = initiatives(goal, payload);
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("mode", "local-executive-delegation");
        details.put("businessGoal", goal);
        details.put("selectedPipeline", choice.pipelineName());
        details.put("pipelineArguments", choice.arguments() != null ? choice.arguments() : Map.of());
        details.put("availablePipelines", availablePipelines);
        details.put("initiatives", initiatives);
        details.put("delegationExecuted", true);
        details.put("invokePipeline", false);
        appendPlanValiditySignals(details, initiatives);
        appendExternalPlanningEvaluation(details, payload);

        return new AgentResult(
                getName(),
                AgentResult.Status.SUCCESS,
                "Executive governor completed: mode=local-executive-delegation, selectedPipeline=%s, initiatives=%d, topPriority=%s"
                        .formatted(choice.pipelineName(), initiatives.size(), initiatives.getFirst().get("title")),
                details
        );
    }

    private AgentResult invokedPipelineResult(
            String goal,
            PipelineChoice choice,
            String availablePipelines,
            List<AgentResult> results,
            Map<String, Object> payload
    ) {
        List<String> failedChildren = results.stream()
                .filter(result -> result.status() == AgentResult.Status.FAILURE)
                .map(result -> result.agentName() + ": " + result.summary())
                .toList();
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("mode", "pipeline-invocation");
        details.put("businessGoal", goal);
        details.put("selectedPipeline", choice.pipelineName());
        details.put("availablePipelines", availablePipelines);
        details.put("pipelineResults", results);
        details.put("failedChildren", failedChildren);
        appendPipelineExecutionSignals(details, choice.pipelineName(), results);
        appendExternalPlanningEvaluation(details, payload);

        if (!failedChildren.isEmpty() || results.isEmpty()) {
            return new AgentResult(
                    getName(),
                    AgentResult.Status.FAILURE,
                    "Executive governor pipeline failed: selectedPipeline=%s, failures=%s"
                            .formatted(choice.pipelineName(), failedChildren),
                    details
            );
        }
        return new AgentResult(
                getName(),
                AgentResult.Status.SUCCESS,
                "Executive governor pipeline completed: selectedPipeline=%s, resultCount=%d"
                        .formatted(choice.pipelineName(), results.size()),
                details
        );
    }

    private void appendPlanValiditySignals(
            Map<String, Object> details,
            List<Map<String, Object>> initiatives
    ) {
        details.put("planning_plan_count", 1);
        details.put(
                "planning_valid_plan_count",
                isStructurallyValidPlan(initiatives) ? 1 : 0
        );
    }

    private boolean isStructurallyValidPlan(List<Map<String, Object>> initiatives) {
        if (initiatives == null || initiatives.isEmpty()) {
            return false;
        }
        return initiatives.stream().allMatch(initiative -> {
            if (initiative == null
                    || !hasText(String.valueOf(initiative.getOrDefault("title", "")))
                    || !hasText(String.valueOf(initiative.getOrDefault("priority", "")))
                    || !hasText(String.valueOf(initiative.getOrDefault("rationale", "")))) {
                return false;
            }
            Object rawSteps = initiative.get("nextSteps");
            return rawSteps instanceof List<?> steps
                    && !steps.isEmpty()
                    && steps.stream().allMatch(step -> step != null && hasText(step.toString()));
        });
    }

    private void appendPipelineExecutionSignals(
            Map<String, Object> details,
            String pipelineName,
            List<AgentResult> results
    ) {
        int plannedSteps = pipelinesProvider.getIfAvailable(List::of).stream()
                .filter(pipeline -> Objects.equals(pipeline.getName(), pipelineName))
                .findFirst()
                .map(AgentPipeline::getStages)
                .orElse(List.of())
                .stream()
                .mapToInt(List::size)
                .sum();
        if (plannedSteps > 0) {
            long completedSteps = results.stream()
                    .filter(result -> result.status() == AgentResult.Status.SUCCESS)
                    .count();
            details.put("planning_planned_step_count", plannedSteps);
            details.put("planning_completed_step_count", Math.min(completedSteps, plannedSteps));
        }

        boolean validPlan = results.stream().anyMatch(result ->
                result.status() == AgentResult.Status.SUCCESS
                        && result.details() != null
                        && result.details().get("portfolioStrategyReport") != null
        );
        details.put("planning_plan_count", 1);
        details.put("planning_valid_plan_count", validPlan ? 1 : 0);
    }

    private void appendExternalPlanningEvaluation(
            Map<String, Object> details,
            Map<String, Object> payload
    ) {
        Map<String, Object> evaluation = normalizedMap(payload.get(PLANNING_EVALUATION_KEY));
        if (evaluation.isEmpty()) {
            details.put(
                    "planningMetricEvidencePolicy",
                    "plan_structure_and_actual_pipeline_trace_only_external_judgements_missing_as_no_data"
            );
            return;
        }

        List<EvaluationSignalPair> pairs = List.of(
                new EvaluationSignalPair(
                        "alignedActions",
                        "actions",
                        "planning_aligned_action_count",
                        "planning_evaluated_action_count"
                ),
                new EvaluationSignalPair(
                        "satisfiedConstraints",
                        "constraints",
                        "planning_satisfied_constraint_count",
                        "planning_evaluated_constraint_count"
                ),
                new EvaluationSignalPair(
                        "consistentRationales",
                        "judgedCases",
                        "planning_consistent_rationale_count",
                        "planning_judged_case_count"
                ),
                new EvaluationSignalPair(
                        "correctedErrors",
                        "detectedErrors",
                        "planning_corrected_error_count",
                        "planning_detected_error_count"
                ),
                new EvaluationSignalPair(
                        "completedSteps",
                        "plannedSteps",
                        "planning_completed_step_count",
                        "planning_planned_step_count"
                ),
                new EvaluationSignalPair(
                        "redundantSteps",
                        "totalSteps",
                        "planning_redundant_step_count",
                        "planning_evaluated_step_count"
                )
        );

        boolean hasEvaluationCounts = pairs.stream().anyMatch(pair ->
                evaluation.containsKey(pair.numeratorField())
                        || evaluation.containsKey(pair.denominatorField())
        );
        if (!hasEvaluationCounts) {
            throw new IllegalArgumentException(
                    "planningEvaluation must contain at least one complete evaluated count pair"
            );
        }

        String evaluator = requiredEvaluationText(evaluation, "evaluator");
        String evidenceId = requiredEvaluationText(evaluation, "evidenceId");
        String evaluatedAt = requiredEvaluationText(evaluation, "evaluatedAt");
        for (EvaluationSignalPair pair : pairs) {
            appendEvaluatedPair(details, evaluation, pair);
        }
        details.put("planningEvaluationSource", evaluator);
        details.put("planningEvaluationEvidenceId", evidenceId);
        details.put("planningEvaluationObservedAt", evaluatedAt);
        details.put(
                "planningMetricEvidencePolicy",
                "plan_structure_and_actual_pipeline_trace_plus_validated_external_judgement"
        );
    }

    private void appendEvaluatedPair(
            Map<String, Object> details,
            Map<String, Object> evaluation,
            EvaluationSignalPair pair
    ) {
        boolean hasNumerator = evaluation.containsKey(pair.numeratorField());
        boolean hasDenominator = evaluation.containsKey(pair.denominatorField());
        if (!hasNumerator && !hasDenominator) {
            return;
        }
        if (hasNumerator != hasDenominator) {
            throw new IllegalArgumentException(
                    "planningEvaluation fields %s and %s must be provided together"
                            .formatted(pair.numeratorField(), pair.denominatorField())
            );
        }

        int numerator = nonNegativeCount(evaluation.get(pair.numeratorField()), pair.numeratorField());
        int denominator = nonNegativeCount(evaluation.get(pair.denominatorField()), pair.denominatorField());
        if (numerator > denominator) {
            throw new IllegalArgumentException(
                    "planningEvaluation.%s cannot exceed %s"
                            .formatted(pair.numeratorField(), pair.denominatorField())
            );
        }
        if (denominator == 0) {
            return;
        }
        putConsistentSignal(details, pair.numeratorSignal(), numerator);
        putConsistentSignal(details, pair.denominatorSignal(), denominator);
    }

    private void putConsistentSignal(Map<String, Object> details, String signalCode, int value) {
        Object existing = details.get(signalCode);
        if (existing instanceof Number number && number.longValue() != value) {
            throw new IllegalArgumentException(
                    "planningEvaluation conflicts with actual execution signal " + signalCode
            );
        }
        details.put(signalCode, value);
    }

    private int nonNegativeCount(Object value, String fieldName) {
        try {
            long parsed = value instanceof Number number
                    ? number.longValue()
                    : Long.parseLong(String.valueOf(value).trim());
            if (parsed < 0 || parsed > Integer.MAX_VALUE) {
                throw new IllegalArgumentException();
            }
            return (int) parsed;
        } catch (RuntimeException error) {
            throw new IllegalArgumentException(
                    "planningEvaluation." + fieldName + " must be a non-negative integer",
                    error
            );
        }
    }

    private String requiredEvaluationText(Map<String, Object> evaluation, String fieldName) {
        Object value = evaluation.get(fieldName);
        String text = value == null ? "" : value.toString().trim();
        if (text.isEmpty()) {
            throw new IllegalArgumentException(
                    "planningEvaluation." + fieldName + " is required"
            );
        }
        return text;
    }

    private Map<String, Object> normalizedMap(Object value) {
        if (!(value instanceof Map<?, ?> raw)) {
            return Map.of();
        }
        Map<String, Object> result = new LinkedHashMap<>();
        raw.forEach((key, nestedValue) -> {
            if (key != null) {
                result.put(key.toString(), nestedValue);
            }
        });
        return result;
    }

    private record EvaluationSignalPair(
            String numeratorField,
            String denominatorField,
            String numeratorSignal,
            String denominatorSignal
    ) {
    }

    private List<Map<String, Object>> initiatives(String goal, Map<String, Object> payload) {
        List<String> risks = riskTexts(payload.get("portfolioMetrics"));
        if (risks.isEmpty()) {
            risks = riskTexts(payload.get("criticalRisks"));
        }
        if (risks.isEmpty()) {
            risks = List.of("quality risk", "delivery risk");
        }

        List<Map<String, Object>> initiatives = new ArrayList<>();
        initiatives.add(initiative(
                "Stabilize highest-risk quality area",
                "P0",
                "Address " + risks.getFirst(),
                List.of("assign owner", "define success metric", "run regression evidence review")
        ));
        initiatives.add(initiative(
                "Expand executable coverage",
                "P1",
                "Convert goal into focused agent-backed test coverage: " + goal,
                List.of("map requirements", "generate/update tests", "attach trace evidence")
        ));
        initiatives.add(initiative(
                "Create weekly executive quality checkpoint",
                "P2",
                "Keep portfolio risks visible until the next planning review.",
                List.of("collect metrics", "review failing trends", "publish decision log")
        ));
        return initiatives;
    }

    @SuppressWarnings("unchecked")
    private List<String> riskTexts(Object raw) {
        if (raw instanceof Map<?, ?> map) {
            Object risks = map.get("criticalRisks");
            if (risks instanceof List<?> list) {
                return list.stream().map(String::valueOf).filter(this::hasText).toList();
            }
        }
        if (raw instanceof List<?> list) {
            return list.stream().map(String::valueOf).filter(this::hasText).toList();
        }
        return List.of();
    }

    private Map<String, Object> initiative(String title, String priority, String rationale, List<String> nextSteps) {
        Map<String, Object> initiative = new LinkedHashMap<>();
        initiative.put("title", title);
        initiative.put("priority", priority);
        initiative.put("rationale", rationale);
        initiative.put("nextSteps", nextSteps);
        return initiative;
    }

    private PipelineChoice parseLlmResponse(String jsonResponse) {
        try {
            String cleanedJson = jsonExtractorUtil.extractJsonBlock(jsonResponse);
            JsonNode node = unwrapChoiceNode(objectMapper.readTree(cleanedJson));
            String pipelineName = firstText(node, "pipelineName", "pipeline_name", "selectedPipeline", "pipeline");
            JsonNode argumentsNode = firstNode(node, "arguments", "args", "payload", "context");
            Map<String, Object> arguments = argumentsNode == null || argumentsNode.isNull()
                    ? Map.of()
                    : objectMapper.convertValue(argumentsNode, new TypeReference<>() {
                    });
            if (pipelineName == null || pipelineName.isBlank()) {
                return objectMapper.readValue(node.toString(), new TypeReference<>() {
                });
            }
            return new PipelineChoice(pipelineName, arguments);
        } catch (JsonProcessingException | IllegalArgumentException e) {
            throw new ProcessingException("ExecutiveOrchestratorAgent LLM returned invalid JSON.", e);
        }
    }

    private JsonNode unwrapChoiceNode(JsonNode root) {
        if (root == null || root.isNull()) {
            throw new ProcessingException("ExecutiveOrchestratorAgent LLM returned empty JSON.");
        }
        if (root.isArray() && !root.isEmpty()) {
            return root.get(0);
        }
        for (String field : List.of("choice", "pipelineChoice", "delegation", "result")) {
            JsonNode node = root.get(field);
            if (node != null && node.isObject()) {
                return node;
            }
        }
        return root;
    }

    private JsonNode firstNode(JsonNode node, String... fieldNames) {
        for (String fieldName : fieldNames) {
            JsonNode value = node.get(fieldName);
            if (value != null) {
                return value;
            }
        }
        return null;
    }

    private String firstText(JsonNode node, String... fieldNames) {
        JsonNode value = firstNode(node, fieldNames);
        return value != null && !value.isNull() ? value.asText() : null;
    }

    private String firstText(Map<String, Object> payload, String... fieldNames) {
        for (String fieldName : fieldNames) {
            Object value = payload.get(fieldName);
            if (value instanceof String text && hasText(text)) {
                return text;
            }
        }
        return "";
    }

    private void copyIfPresent(Map<String, Object> source, Map<String, Object> target, String key) {
        if (source.containsKey(key)) {
            target.put(key, source.get(key));
        }
    }

    private boolean isDryRun(Map<String, Object> payload) {
        return parseBoolean(payload.get("dryRun"));
    }

    private boolean parseBoolean(Object value) {
        return value instanceof Boolean bool ? bool : Boolean.parseBoolean(String.valueOf(value));
    }

    private String getAvailableL4Pipelines() {
        return pipelinesProvider.getIfAvailable(List::of).stream()
                .filter(pipeline -> EXECUTIVE_PIPELINES.contains(pipeline.getName()))
                .map(AgentPipeline::getName)
                .sorted()
                .collect(Collectors.joining(", "));
    }

    private String text(Object value, String fallback) {
        return value == null || String.valueOf(value).isBlank() ? fallback : String.valueOf(value).trim();
    }

    private boolean hasText(String value) {
        return value != null && !value.isBlank();
    }
}
