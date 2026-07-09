package com.svedentsov.qa.tms.agent;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.agent.AgentLevel;
import com.svedentsov.qa.shared.llm.UnifiedLlmClient;
import com.svedentsov.qa.shared.util.JsonExtractorUtil;
import com.svedentsov.qa.tms.agent.core.AgentDomain;
import com.svedentsov.qa.tms.agent.core.AgentMode;
import com.svedentsov.qa.tms.agent.core.TmsAgentConfiguration;
import com.svedentsov.qa.tms.agent.execution.StrategyResolver;
import com.svedentsov.qa.tms.agent.service.AgentCollaborationEventService;
import com.svedentsov.qa.tms.agent.skills.AgentSkillRegistry;
import com.svedentsov.qa.tms.agent.skills.TestCaseEnrichmentSkill;
import com.svedentsov.qa.tms.agent.tools.AgentToolRegistry;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.UUID;

/**
 * TMS agent for enriching existing test-cases.
 *
 * The old checklist-draft detail mode was removed with the standalone Drafts UI.
 * Draft test-cases are now regular test_cases rows with status DRAFT and are
 * created from the test-case list or by agents.
 */
@Slf4j
@Component
public class TmsDetailAgent extends UnifiedTmsAgent {

    public static final String PROJECT_ID_KEY = "projectId";
    public static final String TEST_CASE_IDS_KEY = "testCaseIds";
    private static final String TEST_CASE_ID_KEY = "testCaseId";

    public TmsDetailAgent(
            AgentCollaborationEventService eventService,
            UnifiedLlmClient llmClient,
            ObjectMapper objectMapper,
            JsonExtractorUtil jsonExtractorUtil,
            AgentSkillRegistry skillRegistry,
            AgentToolRegistry toolRegistry,
            StrategyResolver strategyResolver) {
        super(eventService, llmClient, objectMapper, jsonExtractorUtil, skillRegistry, toolRegistry,
                TmsAgentConfiguration.builder()
                        .domain(AgentDomain.GENERATION)
                        .name("test-detail")
                        .promptTemplateName("test-case-enrichment")
                        .description("Enriches existing test-cases with detailed steps and expected results.")
                        .level(AgentLevel.L3)
                        .categories(List.of("TESTING", "GENERATION"))
                        .skills(List.of(TestCaseEnrichmentSkill.NAME))
                        .defaultMode(AgentMode.SINGLE)
                        .enrichmentConfig(TmsAgentConfiguration.EnrichmentConfig.builder()
                                .adaptiveEnabled(true)
                                .ragEnabled(true)
                                .examplesEnabled(true)
                                .historyEnabled(false)
                                .build())
                        .executionConfig(TmsAgentConfiguration.ExecutionConfig.defaultConfig())
                        .build(),
                strategyResolver);
    }

    @Override
    public boolean canHandle(AgentContext context) {
        if (super.canHandle(context)) {
            return true;
        }
        return context.payload().containsKey(TEST_CASE_IDS_KEY)
                || context.payload().containsKey(TEST_CASE_ID_KEY);
    }

    @Override
    public Object createSkillContext(
            String skillName,
            AgentContext context,
            UUID testCaseId,
            UUID projectId) {

        return createTestCaseEnrichmentContext(context, testCaseId, projectId);
    }

    private Object createTestCaseEnrichmentContext(AgentContext context, UUID testCaseId, UUID projectId) {
        List<UUID> testCaseIds = resolveTestCaseIds(context, testCaseId);
        UUID resolvedProjectId = resolveProjectId(context, projectId);

        log.info("TmsDetailAgent: enrichment mode for {} test-cases (projectId={})",
                testCaseIds.size(), resolvedProjectId);

        return TestCaseEnrichmentSkill.Context.fromIdsWithProject(testCaseIds, resolvedProjectId);
    }

    @SuppressWarnings("unchecked")
    private List<UUID> resolveTestCaseIds(AgentContext context, UUID extractedTestCaseId) {
        Object rawIds = context.payload().get(TEST_CASE_IDS_KEY);
        if (rawIds instanceof List<?> values && !values.isEmpty()) {
            return values.stream()
                    .map(String::valueOf)
                    .map(UUID::fromString)
                    .toList();
        }

        if (extractedTestCaseId != null) {
            return List.of(extractedTestCaseId);
        }

        Object rawId = context.payload().get(TEST_CASE_ID_KEY);
        if (rawId != null && !String.valueOf(rawId).isBlank()) {
            return List.of(UUID.fromString(String.valueOf(rawId)));
        }

        throw new IllegalArgumentException("testCaseIds or testCaseId is required for test-case-detail-generator");
    }

    private UUID resolveProjectId(AgentContext context, UUID extractedProjectId) {
        if (extractedProjectId != null) {
            return extractedProjectId;
        }
        Object rawProjectId = context.payload().get(PROJECT_ID_KEY);
        if (rawProjectId == null || String.valueOf(rawProjectId).isBlank()) {
            return null;
        }
        return UUID.fromString(String.valueOf(rawProjectId));
    }
}
