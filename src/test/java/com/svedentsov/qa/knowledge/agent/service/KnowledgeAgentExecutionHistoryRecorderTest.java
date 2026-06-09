package com.svedentsov.qa.knowledge.agent.service;

import com.svedentsov.qa.agent.AgentResult;
import com.svedentsov.qa.agent.history.AgentExecutionHistory;
import com.svedentsov.qa.agent.history.AgentExecutionHistoryService;
import com.svedentsov.qa.knowledge.agent.catalog.KnowledgeAgentCatalog;
import com.svedentsov.qa.knowledge.agent.model.RequirementFragment;
import com.svedentsov.qa.knowledge.agent.skills.KnowledgeRequirementExtractionSkill;
import com.svedentsov.qa.knowledge.agent.skills.RequirementFragmentReviewSkill;
import com.svedentsov.qa.knowledge.decomposition.domain.KnowledgeDecompositionRun;
import com.svedentsov.qa.knowledge.domain.KnowledgePage;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class KnowledgeAgentExecutionHistoryRecorderTest {

    @Mock
    private AgentExecutionHistoryService historyService;

    private KnowledgeAgentExecutionHistoryRecorder recorder;

    @BeforeEach
    void setUp() {
        recorder = new KnowledgeAgentExecutionHistoryRecorder(new KnowledgeAgentCatalog(), historyService);
    }

    @Test
    void recordsOneHistoryEntryPerEnabledKnowledgeAgent() {
        UUID runId = UUID.randomUUID();
        UUID pageId = UUID.randomUUID();
        KnowledgeDecompositionRun run = KnowledgeDecompositionRun.builder()
                .id(runId)
                .sourceType(KnowledgeDecompositionRun.SOURCE_TYPE_PAGE)
                .sourceId(pageId)
                .runMode(KnowledgeDecompositionRun.RUN_MODE_PREVIEW)
                .previewOnly(true)
                .build();
        KnowledgePage page = KnowledgePage.builder()
                .id(pageId)
                .title("Payment analytics")
                .build();
        RequirementFragment fragment = new RequirementFragment(
                "req-0001-payments",
                "API_CONTRACT",
                "Create payment",
                "POST /api/payments creates a payment.",
                "FUNCTIONAL",
                "HIGH",
                0.91,
                0.84,
                0.76,
                "Concrete API contract",
                "POST /api/payments",
                "Payments / API",
                1,
                List.of("payments"),
                "hash-1");
        KnowledgeRequirementExtractionSkill.Result extraction =
                new KnowledgeRequirementExtractionSkill.Result(List.of(fragment), List.of(), 120, 80, 250);
        RequirementFragmentReviewSkill.Result review =
                new RequirementFragmentReviewSkill.Result(List.of(fragment), 0, List.of());

        when(historyService.startExecution(anyString(), anyMap(), eq(KnowledgeAgentExecutionHistoryRecorder.PIPELINE_NAME), eq(runId)))
                .thenAnswer(invocation -> Mono.just(AgentExecutionHistory.builder()
                        .id(UUID.randomUUID())
                        .agentName(invocation.getArgument(0))
                        .build()));
        when(historyService.completeExecution(any(UUID.class), any(AgentResult.class)))
                .thenAnswer(invocation -> Mono.just(AgentExecutionHistory.builder()
                        .id(invocation.getArgument(0))
                        .build()));

        StepVerifier.create(recorder.recordSuccessfulExtraction(
                        run,
                        page,
                        Map.of("agents", Map.of(
                                "apiContractSpecialist", true,
                                "testabilityScorer", true,
                                "riskPriorityScorer", false)),
                        extraction,
                        review))
                .verifyComplete();

        ArgumentCaptor<String> agentNameCaptor = ArgumentCaptor.forClass(String.class);
        verify(historyService, times(2)).startExecution(
                agentNameCaptor.capture(),
                anyMap(),
                eq(KnowledgeAgentExecutionHistoryRecorder.PIPELINE_NAME),
                eq(runId));
        verify(historyService, times(2)).completeExecution(any(UUID.class), any(AgentResult.class));

        assertThat(agentNameCaptor.getAllValues())
                .containsExactly("api-contract-specialist", "testability-scorer");
    }
}
