package com.svedentsov.qa.tms.agent;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.agent.AgentCategory;
import com.svedentsov.qa.agent.AgentLevel;
import com.svedentsov.qa.agent.AgentMetadata;
import com.svedentsov.qa.shared.llm.UnifiedLlmClient;
import com.svedentsov.qa.shared.util.JsonExtractorUtil;
import com.svedentsov.qa.tms.agent.execution.StrategyResolver;
import com.svedentsov.qa.tms.agent.service.AgentCollaborationEventService;
import com.svedentsov.qa.tms.agent.skills.AgentSkillRegistry;
import com.svedentsov.qa.tms.agent.tools.AgentToolRegistry;
import com.svedentsov.qa.tms.application.service.BulkOperationService;
import org.springframework.stereotype.Component;

@Component
@AgentMetadata(
        name = "test-case-bulk-operations",
        description = "Plans and executes bulk operations for TMS test cases",
        level = AgentLevel.L3,
        category = AgentCategory.TESTING,
        tags = {"TESTING", "BULK", "TMS"}
)
public class TmsTestCaseBulkOperationsAliasAgent extends TmsBulkOperationsAgent {

    public TmsTestCaseBulkOperationsAliasAgent(
            AgentCollaborationEventService eventService,
            UnifiedLlmClient llmClient,
            ObjectMapper objectMapper,
            JsonExtractorUtil jsonExtractorUtil,
            AgentSkillRegistry skillRegistry,
            AgentToolRegistry toolRegistry,
            StrategyResolver strategyResolver,
            BulkOperationService bulkOperationService) {
        super(eventService, llmClient, objectMapper, jsonExtractorUtil, skillRegistry, toolRegistry, strategyResolver, bulkOperationService);
    }
}
