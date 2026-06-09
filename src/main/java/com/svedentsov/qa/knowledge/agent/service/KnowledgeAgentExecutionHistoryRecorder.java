package com.svedentsov.qa.knowledge.agent.service;

import com.svedentsov.qa.agent.AgentResult;
import com.svedentsov.qa.agent.history.AgentExecutionHistoryService;
import com.svedentsov.qa.knowledge.agent.catalog.KnowledgeAgentCatalog;
import com.svedentsov.qa.knowledge.agent.catalog.KnowledgeAgentDefinition;
import com.svedentsov.qa.knowledge.agent.skills.KnowledgeRequirementExtractionSkill;
import com.svedentsov.qa.knowledge.agent.skills.RequirementFragmentReviewSkill;
import com.svedentsov.qa.knowledge.decomposition.domain.KnowledgeDecompositionRun;
import com.svedentsov.qa.knowledge.domain.KnowledgePage;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

@Slf4j
@Service
@RequiredArgsConstructor
public class KnowledgeAgentExecutionHistoryRecorder {

    public static final String PIPELINE_NAME = "knowledge-analytics-decomposition";

    private final KnowledgeAgentCatalog agentCatalog;
    private final AgentExecutionHistoryService historyService;

    public Mono<Void> recordSuccessfulExtraction(
            KnowledgeDecompositionRun run,
            KnowledgePage page,
            Map<String, Object> config,
            KnowledgeRequirementExtractionSkill.Result extraction,
            RequirementFragmentReviewSkill.Result review) {

        int extractedCount = extraction == null ? 0 : extraction.fragments().size();
        int acceptedCount = review == null ? 0 : review.acceptedFragments().size();
        int skippedCount = review == null ? 0 : review.skippedCount();
        Map<String, Object> output = baseOutputPayload(extraction, review);
        output.put("outcome", "AGENTIC_EXTRACTION_COMPLETED");
        String summary = String.format(
                Locale.ROOT,
                "Knowledge decomposition agent completed: accepted %d of %d extracted fragments.",
                acceptedCount,
                extractedCount);

        return recordForEnabledAgents(run, page, config, AgentResult.Status.SUCCESS, summary, output, skippedCount);
    }

    public Mono<Void> recordExtractionFallback(
            KnowledgeDecompositionRun run,
            KnowledgePage page,
            Map<String, Object> config,
            KnowledgeRequirementExtractionSkill.Result extraction,
            RequirementFragmentReviewSkill.Result review,
            String reason) {

        Map<String, Object> output = baseOutputPayload(extraction, review);
        output.put("outcome", "AGENTIC_EXTRACTION_FALLBACK");
        output.put("fallbackReason", safe(reason));
        String summary = "Knowledge decomposition agent finished without accepted fragments; structural fallback was used.";

        return recordForEnabledAgents(run, page, config, AgentResult.Status.FAILURE, summary, output, 0);
    }

    public Mono<Void> recordExtractionFailure(
            KnowledgeDecompositionRun run,
            KnowledgePage page,
            Map<String, Object> config,
            String errorMessage) {

        Map<String, Object> output = new LinkedHashMap<>();
        output.put("outcome", "AGENTIC_EXTRACTION_FAILED");
        output.put("error", safe(errorMessage));
        String summary = "Knowledge decomposition agent failed; structural fallback was used.";

        return recordForEnabledAgents(run, page, config, AgentResult.Status.FAILURE, summary, output, 0);
    }

    private Mono<Void> recordForEnabledAgents(
            KnowledgeDecompositionRun run,
            KnowledgePage page,
            Map<String, Object> config,
            AgentResult.Status status,
            String summary,
            Map<String, Object> output,
            int skippedCount) {

        List<KnowledgeAgentDefinition> enabledAgents = agentCatalog.enabledAgentKeys(config).stream()
                .map(key -> agentCatalog.find(key)
                        .orElseGet(() -> unknownAgent(key)))
                .toList();

        if (enabledAgents.isEmpty()) {
            return Mono.empty();
        }

        return Flux.fromIterable(enabledAgents)
                .concatMap(agent -> recordOneAgent(run, page, agent, status, summary, output, skippedCount))
                .then()
                .onErrorResume(error -> {
                    log.warn("Could not record knowledge agent execution history for run {}: {}",
                            run == null ? null : run.getId(),
                            error.getMessage());
                    return Mono.empty();
                });
    }

    private Mono<?> recordOneAgent(
            KnowledgeDecompositionRun run,
            KnowledgePage page,
            KnowledgeAgentDefinition agent,
            AgentResult.Status status,
            String summary,
            Map<String, Object> output,
            int skippedCount) {

        Map<String, Object> inputPayload = inputPayload(run, page, agent);
        Map<String, Object> outputPayload = new LinkedHashMap<>(output);
        outputPayload.put("agentId", agent.id());
        outputPayload.put("agentConfigKey", agent.configKey());
        outputPayload.put("agentLevel", agent.level().name());
        outputPayload.put("agentOutput", agent.output());
        outputPayload.put("skippedFragmentCount", skippedCount);

        AgentResult result = new AgentResult(agent.id(), status, summary, outputPayload);
        UUID executionId = run == null ? null : run.getId();
        return historyService.startExecution(agent.id(), inputPayload, PIPELINE_NAME, executionId)
                .flatMap(history -> historyService.completeExecution(history.getId(), result));
    }

    private Map<String, Object> inputPayload(
            KnowledgeDecompositionRun run,
            KnowledgePage page,
            KnowledgeAgentDefinition agent) {

        Map<String, Object> input = new LinkedHashMap<>();
        put(input, "runId", run == null ? null : run.getId());
        put(input, "sourceType", run == null ? null : run.getSourceType());
        put(input, "sourceId", run == null ? null : run.getSourceId());
        put(input, "spaceId", run == null ? null : run.getSpaceId());
        put(input, "runMode", run == null ? null : run.getRunMode());
        put(input, "previewOnly", run == null ? null : run.getPreviewOnly());
        put(input, "documentTitle", page == null ? null : page.getTitle());
        input.put("agentId", agent.id());
        input.put("agentConfigKey", agent.configKey());
        input.put("agentLevel", agent.level().name());
        input.put("agentCategory", agent.category());
        input.put("agentPurpose", agent.purpose());
        return input;
    }

    private Map<String, Object> baseOutputPayload(
            KnowledgeRequirementExtractionSkill.Result extraction,
            RequirementFragmentReviewSkill.Result review) {

        Map<String, Object> output = new LinkedHashMap<>();
        output.put("extractedFragmentCount", extraction == null ? 0 : extraction.fragments().size());
        output.put("acceptedFragmentCount", review == null ? 0 : review.acceptedFragments().size());
        output.put("inputTokens", extraction == null ? 0L : extraction.inputTokens());
        output.put("outputTokens", extraction == null ? 0L : extraction.outputTokens());
        output.put("llmDurationMs", extraction == null ? 0L : extraction.llmDurationMs());
        output.put("extractionWarnings", extraction == null ? List.of() : extraction.errors());
        output.put("reviewWarnings", review == null ? List.of() : review.errors());
        return output;
    }

    private KnowledgeAgentDefinition unknownAgent(String key) {
        return new KnowledgeAgentDefinition(
                key,
                key,
                com.svedentsov.qa.knowledge.agent.catalog.KnowledgeAgentLevel.L3_SPECIALIST,
                "Specialist",
                key,
                "Configured knowledge decomposition specialist.",
                "Knowledge decomposition signal",
                "Apply configured specialist perspective.",
                false);
    }

    private void put(Map<String, Object> target, String key, Object value) {
        if (value != null) {
            target.put(key, value instanceof UUID ? value.toString() : value);
        }
    }

    private String safe(String value) {
        return value == null || value.isBlank() ? "Unknown" : value;
    }
}
