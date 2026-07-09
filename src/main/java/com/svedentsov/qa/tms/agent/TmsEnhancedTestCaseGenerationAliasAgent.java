package com.svedentsov.qa.tms.agent;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.agent.AgentCategory;
import com.svedentsov.qa.agent.AgentLevel;
import com.svedentsov.qa.agent.AgentMetadata;
import com.svedentsov.qa.agent.AgentResult;
import com.svedentsov.qa.shared.llm.UnifiedLlmClient;
import com.svedentsov.qa.shared.util.JsonExtractorUtil;
import com.svedentsov.qa.tms.agent.execution.StrategyResolver;
import com.svedentsov.qa.tms.agent.service.AgentCollaborationEventService;
import com.svedentsov.qa.tms.agent.skills.AgentSkill;
import com.svedentsov.qa.tms.agent.skills.AgentSkillRegistry;
import com.svedentsov.qa.tms.agent.skills.AgentSkillResult;
import com.svedentsov.qa.tms.agent.skills.DuplicateDetectionSkill;
import com.svedentsov.qa.tms.agent.skills.ReviewSkill;
import com.svedentsov.qa.tms.agent.tools.AgentTool;
import com.svedentsov.qa.tms.agent.tools.AgentToolRegistry;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

@Component
@AgentMetadata(
        name = "enhanced-test-case-generation",
        description = "Generates persisted TMS test cases, then runs review and duplicate checks",
        level = AgentLevel.L4,
        category = AgentCategory.TESTING,
        tags = {"TESTING", "GENERATION", "REVIEW", "DUPLICATE_CHECK", "TMS"}
)
public class TmsEnhancedTestCaseGenerationAliasAgent extends TmsGenerationAgent {

    public TmsEnhancedTestCaseGenerationAliasAgent(
            AgentCollaborationEventService eventService,
            UnifiedLlmClient llmClient,
            ObjectMapper objectMapper,
            JsonExtractorUtil jsonExtractorUtil,
            AgentSkillRegistry skillRegistry,
            AgentToolRegistry toolRegistry,
            StrategyResolver strategyResolver) {
        super(eventService, llmClient, objectMapper, jsonExtractorUtil, skillRegistry, toolRegistry, strategyResolver);
    }

    @Override
    protected Mono<AgentResult> doExecute(AgentContext context) {
        return super.doExecute(context)
                .flatMap(generationResult -> {
                    if (generationResult.status() == AgentResult.Status.FAILURE) {
                        return Mono.just(generationResult);
                    }

                    List<UUID> testCaseIds = extractTestCaseIds(generationResult);
                    if (testCaseIds.isEmpty()) {
                        return Mono.just(enhancedResult(generationResult, List.of(), null,
                                "Generation completed, but no persisted test-case IDs were returned."));
                    }

                    boolean includeReview = booleanValue(context.getInput("includeReview"), true);
                    boolean includeSimilarityCheck = booleanValue(context.getInput("includeSimilarityCheck"), true);
                    String requirements = firstNonBlank(
                            context.getInput("requirements"),
                            context.getInput("requirementsText"),
                            context.getInput("query"),
                            context.getInput("userQuery"),
                            context.getInput("question"),
                            context.getInput("task")
                    );

                    Mono<List<Map<String, Object>>> reviewResults = includeReview
                            ? Flux.fromIterable(testCaseIds)
                            .concatMap(testCaseId -> executeReview(testCaseId, requirements)
                                    .map(result -> skillResultMap(testCaseId, result)))
                            .collectList()
                            : Mono.just(List.of());

                    Mono<Map<String, Object>> duplicateResult = includeSimilarityCheck && testCaseIds.size() > 1
                            ? executeDuplicateCheck(testCaseIds, extractProjectId(context), similarityThreshold(context))
                            .map(this::skillResultMap)
                            : Mono.just(Map.of(
                            "skipped", true,
                            "reason", testCaseIds.size() > 1
                                    ? "includeSimilarityCheck=false"
                                    : "at least two generated test cases are required"
                    ));

                    return reviewResults.zipWith(duplicateResult)
                            .map(tuple -> enhancedResult(generationResult, tuple.getT1(), tuple.getT2(), null));
                });
    }

    @SuppressWarnings("unchecked")
    private Mono<AgentSkillResult> executeReview(UUID testCaseId, String requirements) {
        AgentSkill<?> skill = skillRegistry.getSkill(ReviewSkill.NAME);
        if (skill == null) {
            return Mono.just(AgentSkillResult.failure(ReviewSkill.NAME, "Review skill is not registered"));
        }
        return ((AgentSkill<ReviewSkill.Context>) skill).execute(
                new ReviewSkill.Context(testCaseId, requirements, true),
                skillRegistry.getToolsForSkill(ReviewSkill.NAME)
        );
    }

    @SuppressWarnings("unchecked")
    private Mono<AgentSkillResult> executeDuplicateCheck(List<UUID> testCaseIds, UUID projectId, double threshold) {
        AgentSkill<?> skill = skillRegistry.getSkill(DuplicateDetectionSkill.NAME);
        if (skill == null) {
            return Mono.just(AgentSkillResult.failure(DuplicateDetectionSkill.NAME, "Duplicate detection skill is not registered"));
        }
        Map<String, AgentTool<?, ?>> tools = skillRegistry.getToolsForSkill(DuplicateDetectionSkill.NAME);
        return ((AgentSkill<DuplicateDetectionSkill.Context>) skill).execute(
                DuplicateDetectionSkill.Context.withSession(testCaseIds, projectId, threshold, true, UUID.randomUUID()),
                tools
        );
    }

    private AgentResult enhancedResult(
            AgentResult generationResult,
            List<Map<String, Object>> reviewResults,
            Map<String, Object> duplicateResult,
            String warning) {
        List<UUID> testCaseIds = extractTestCaseIds(generationResult);
        List<String> statuses = extractStatuses(generationResult);

        Map<String, Object> details = new LinkedHashMap<>();
        details.put("testCaseIds", testCaseIds);
        details.put("statuses", statuses);
        details.put("generatedCount", testCaseIds.size());
        details.put("generation", generationResult.details());
        details.put("reviewResults", reviewResults == null ? List.of() : reviewResults);
        details.put("duplicateCheck", duplicateResult == null ? Map.of() : duplicateResult);
        details.put("includeReview", reviewResults != null && !reviewResults.isEmpty());
        details.put("includeSimilarityCheck", duplicateResult != null && !Boolean.TRUE.equals(duplicateResult.get("skipped")));
        if (warning != null && !warning.isBlank()) {
            details.put("warning", warning);
        }

        String summary = "Enhanced generation completed: generated=" + testCaseIds.size()
                + ", reviewed=" + (reviewResults == null ? 0 : reviewResults.size())
                + ", duplicateCheck=" + (duplicateResult == null || Boolean.TRUE.equals(duplicateResult.get("skipped")) ? "skipped" : "completed");

        AgentResult.Status status = hasFailed(reviewResults, duplicateResult)
                ? AgentResult.Status.FAILURE
                : AgentResult.Status.SUCCESS;
        return new AgentResult(getAgentName(), status, summary, details);
    }

    private boolean hasFailed(List<Map<String, Object>> reviewResults, Map<String, Object> duplicateResult) {
        boolean reviewFailed = reviewResults != null && reviewResults.stream()
                .anyMatch(result -> Boolean.FALSE.equals(result.get("success")));
        boolean duplicateFailed = duplicateResult != null
                && !Boolean.TRUE.equals(duplicateResult.get("skipped"))
                && Boolean.FALSE.equals(duplicateResult.get("success"));
        return reviewFailed || duplicateFailed;
    }

    private Map<String, Object> skillResultMap(UUID testCaseId, AgentSkillResult result) {
        Map<String, Object> data = skillResultMap(result);
        data.put("testCaseId", testCaseId);
        return data;
    }

    private Map<String, Object> skillResultMap(AgentSkillResult result) {
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("skillName", result == null ? null : result.getSkillName());
        data.put("success", result != null && result.isSuccess());
        if (result != null && result.getData() != null) {
            data.putAll(result.getData());
        }
        if (result != null && result.getErrorMessage() != null) {
            data.put("error", result.getErrorMessage());
        }
        return data;
    }

    private List<UUID> extractTestCaseIds(AgentResult result) {
        LinkedHashSet<UUID> ids = new LinkedHashSet<>();
        collectUuidValues(result == null ? null : result.details(), "testCaseIds", ids);
        return new ArrayList<>(ids);
    }

    private List<String> extractStatuses(AgentResult result) {
        LinkedHashSet<String> statuses = new LinkedHashSet<>();
        collectStringValues(result == null ? null : result.details(), "statuses", statuses);
        return new ArrayList<>(statuses);
    }

    private void collectUuidValues(Object value, String targetKey, Set<UUID> collector) {
        if (value instanceof AgentSkillResult skillResult) {
            collectUuidValues(skillResult.getData(), targetKey, collector);
            return;
        }
        if (value instanceof Map<?, ?> map) {
            map.forEach((key, nestedValue) -> {
                if (targetKey.equals(String.valueOf(key))) {
                    addUuidValues(nestedValue, collector);
                }
                collectUuidValues(nestedValue, targetKey, collector);
            });
            return;
        }
        if (value instanceof Iterable<?> iterable) {
            for (Object item : iterable) {
                collectUuidValues(item, targetKey, collector);
            }
        }
    }

    private void collectStringValues(Object value, String targetKey, Set<String> collector) {
        if (value instanceof AgentSkillResult skillResult) {
            collectStringValues(skillResult.getData(), targetKey, collector);
            return;
        }
        if (value instanceof Map<?, ?> map) {
            map.forEach((key, nestedValue) -> {
                if (targetKey.equals(String.valueOf(key))) {
                    addStringValues(nestedValue, collector);
                }
                collectStringValues(nestedValue, targetKey, collector);
            });
            return;
        }
        if (value instanceof Iterable<?> iterable) {
            for (Object item : iterable) {
                collectStringValues(item, targetKey, collector);
            }
        }
    }

    private void addUuidValues(Object value, Set<UUID> collector) {
        if (value instanceof Iterable<?> iterable) {
            for (Object item : iterable) {
                addUuidValues(item, collector);
            }
            return;
        }
        if (value instanceof UUID uuid) {
            collector.add(uuid);
            return;
        }
        if (value instanceof String text && !text.isBlank()) {
            try {
                collector.add(UUID.fromString(text.trim()));
            } catch (IllegalArgumentException ignored) {
            }
        }
    }

    private void addStringValues(Object value, Set<String> collector) {
        if (value instanceof Iterable<?> iterable) {
            for (Object item : iterable) {
                addStringValues(item, collector);
            }
            return;
        }
        if (value != null && !String.valueOf(value).isBlank()) {
            collector.add(String.valueOf(value));
        }
    }

    private boolean booleanValue(Object value, boolean defaultValue) {
        if (value instanceof Boolean bool) {
            return bool;
        }
        if (value instanceof String text && !text.isBlank()) {
            return Boolean.parseBoolean(text.trim());
        }
        return defaultValue;
    }

    private double similarityThreshold(AgentContext context) {
        Object value = context.getInput("similarityThreshold");
        if (value instanceof Number number) {
            return number.doubleValue();
        }
        if (value instanceof String text && !text.isBlank()) {
            try {
                return Double.parseDouble(text.trim());
            } catch (NumberFormatException ignored) {
            }
        }
        return 0.7d;
    }

    private String firstNonBlank(Object... values) {
        if (values == null) {
            return "";
        }
        for (Object value : values) {
            if (value != null && !String.valueOf(value).isBlank()) {
                return String.valueOf(value);
            }
        }
        return "";
    }
}
