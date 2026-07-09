package com.svedentsov.qa.tms.agent;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.agent.AgentResult;
import com.svedentsov.qa.shared.llm.UnifiedLlmClient;
import com.svedentsov.qa.shared.security.RequestIdentity;
import com.svedentsov.qa.shared.util.JsonExtractorUtil;
import com.svedentsov.qa.tms.agent.execution.StrategyResolver;
import com.svedentsov.qa.tms.agent.service.AgentCollaborationEventService;
import com.svedentsov.qa.tms.agent.skills.AgentSkillRegistry;
import com.svedentsov.qa.tms.agent.tools.AgentToolRegistry;
import com.svedentsov.qa.tms.api.dto.BulkOperationDto.BulkOperationRequest;
import com.svedentsov.qa.tms.api.dto.BulkOperationDto.BulkOperationResponse;
import com.svedentsov.qa.tms.application.service.BulkOperationService;
import com.svedentsov.qa.tms.domain.integration.entity.TestCaseBulkOperation;
import com.svedentsov.qa.tms.domain.integration.model.BulkOperationResult;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class TmsBulkOperationsAgentTest {

    private static final UUID PROJECT_ID = UUID.fromString("798dd840-b2a0-48dc-b2e7-aa141400e1ca");
    private static final UUID FIRST_TEST_CASE_ID = UUID.fromString("0d9b9a7e-4c99-4ee1-b5f6-0f0ac90a6b61");
    private static final UUID SECOND_TEST_CASE_ID = UUID.fromString("72030d0e-751f-4d6b-a578-77b7290b1b71");
    private static final UUID OPERATION_ID = UUID.fromString("40f3e2d2-0995-4b0c-9d5d-e8dcfb21a2a7");

    private final AgentSkillRegistry skillRegistry = mock(AgentSkillRegistry.class);
    private final BulkOperationService bulkOperationService = mock(BulkOperationService.class);
    private final TmsBulkOperationsAgent agent = new TmsBulkOperationsAgent(
            mock(AgentCollaborationEventService.class),
            mock(UnifiedLlmClient.class),
            new ObjectMapper(),
            mock(JsonExtractorUtil.class),
            skillRegistry,
            mock(AgentToolRegistry.class),
            mock(StrategyResolver.class),
            bulkOperationService
    );

    @Test
    void priorityChangeUsesBulkOperationServiceForRealMutation() {
        BulkOperationResponse response = new BulkOperationResponse(
                OPERATION_ID,
                PROJECT_ID,
                "user-42",
                TestCaseBulkOperation.OperationType.PRIORITY_CHANGE,
                2,
                2,
                2,
                0,
                TestCaseBulkOperation.Status.COMPLETED,
                List.of(),
                null,
                null
        );
        when(bulkOperationService.executeBulkOperation(eq(PROJECT_ID), any(BulkOperationRequest.class), eq("user-42")))
                .thenReturn(Mono.just(response));

        StepVerifier.create(agent.doExecute(new AgentContext(payload(false)))
                        .contextWrite(context -> context.put(
                                RequestIdentity.CONTEXT_KEY,
                                new RequestIdentity("igor", "user-42", List.of(), List.of())
                        )))
                .assertNext(result -> {
                    assertThat(result.status()).isEqualTo(AgentResult.Status.SUCCESS);
                    assertThat(result.summary()).isEqualTo("Bulk operation PRIORITY_CHANGE completed for 2 test cases: 2 succeeded, 0 failed.");
                    BulkOperationResult bulkResult = (BulkOperationResult) result.details().get("bulkOperationResult");
                    assertThat(bulkResult.metadata()).containsEntry("fallback", false);
                    assertThat(bulkResult.metadata()).containsEntry("operationId", String.valueOf(OPERATION_ID));
                })
                .verifyComplete();

        ArgumentCaptor<BulkOperationRequest> requestCaptor = ArgumentCaptor.forClass(BulkOperationRequest.class);
        verify(bulkOperationService).executeBulkOperation(eq(PROJECT_ID), requestCaptor.capture(), eq("user-42"));
        BulkOperationRequest request = requestCaptor.getValue();
        assertThat(request.operationType()).isEqualTo(TestCaseBulkOperation.OperationType.PRIORITY_CHANGE);
        assertThat(request.targetIds()).containsExactly(FIRST_TEST_CASE_ID, SECOND_TEST_CASE_ID);
        assertThat(request.operationConfig()).containsEntry("priority", "HIGH");
        verify(skillRegistry, never()).hasSkill("BulkPriorityChangeSkill");
    }

    @Test
    void dryRunKeepsNonMutatingFallback() {
        StepVerifier.create(agent.doExecute(new AgentContext(payload(true))))
                .assertNext(result -> {
                    assertThat(result.status()).isEqualTo(AgentResult.Status.SUCCESS);
                    assertThat(result.summary()).isEqualTo("Bulk operation PRIORITY_CHANGE prepared for 2 test cases.");
                    BulkOperationResult bulkResult = (BulkOperationResult) result.details().get("bulkOperationResult");
                    assertThat(bulkResult.metadata()).containsEntry("fallback", true);
                    assertThat(bulkResult.metadata()).containsEntry("dryRun", true);
                })
                .verifyComplete();

        verify(bulkOperationService, never()).executeBulkOperation(any(), any(), any());
    }

    private Map<String, Object> payload(boolean dryRun) {
        return Map.of(
                TmsBulkOperationsAgent.OPERATION_TYPE_KEY, "PRIORITY_CHANGE",
                TmsBulkOperationsAgent.TARGET_VALUE_KEY, "HIGH",
                "projectId", String.valueOf(PROJECT_ID),
                TmsBulkOperationsAgent.TEST_CASES_KEY, List.of(
                        Map.of("id", String.valueOf(FIRST_TEST_CASE_ID), "projectId", String.valueOf(PROJECT_ID)),
                        Map.of("id", String.valueOf(SECOND_TEST_CASE_ID), "projectId", String.valueOf(PROJECT_ID))
                ),
                TmsBulkOperationsAgent.OPTIONS_KEY, Map.of("dryRun", dryRun)
        );
    }
}
