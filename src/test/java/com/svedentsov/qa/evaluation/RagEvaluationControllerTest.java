package com.svedentsov.qa.evaluation;

import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.agent.AgentPipelineExecutionService;
import com.svedentsov.qa.agent.AgentResult;
import com.svedentsov.qa.evaluation.api.dto.FeedbackToTestRequest;
import com.svedentsov.qa.evaluation.model.EvaluationResult;
import com.svedentsov.qa.iam.security.PermissionDecisionService;
import com.svedentsov.qa.projects.application.ProjectAccessPolicy;
import com.svedentsov.qa.shared.security.RequestIdentity;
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
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class RagEvaluationControllerTest {

    @Mock
    private RagEvaluationService evaluationService;
    @Mock
    private AgentPipelineExecutionService orchestratorService;
    @Mock
    private ProjectAccessPolicy projectAccessPolicy;
    @Mock
    private PermissionDecisionService permissionDecisionService;

    @Test
    void evaluationRequiresProjectScopeAndReadPermission() {
        UUID projectId = UUID.randomUUID();
        when(projectAccessPolicy.requireProjectAccess(projectId, "RAG_EVALUATION_PROJECT_SCOPE"))
                .thenReturn(Mono.just(RequestIdentity.authenticated(
                        "user", "user", List.of(), List.of(), List.of(projectId.toString()), List.of())));
        when(permissionDecisionService.require("AGENTOPS_VIEW")).thenReturn(Mono.empty());
        EvaluationResult result = new EvaluationResult(1, 1, 1, 1, 1, 1, List.of(), Map.of());
        when(evaluationService.evaluate(projectId)).thenReturn(Mono.just(result));

        StepVerifier.create(controller().evaluate(projectId))
                .expectNext(result)
                .verifyComplete();

        verify(projectAccessPolicy).requireProjectAccess(projectId, "RAG_EVALUATION_PROJECT_SCOPE");
        verify(permissionDecisionService).require("AGENTOPS_VIEW");
        verify(evaluationService).evaluate(projectId);
    }

    @Test
    void feedbackConversionPassesOnlyIdentifiersToTheAgentPipeline() {
        UUID projectId = UUID.randomUUID();
        UUID feedbackId = UUID.randomUUID();
        when(projectAccessPolicy.requireProjectAccess(projectId, "RAG_EVALUATION_PROJECT_SCOPE"))
                .thenReturn(Mono.just(RequestIdentity.authenticated(
                        "user", "user", List.of(), List.of(), List.of(projectId.toString()), List.of())));
        when(permissionDecisionService.require("AGENTOPS_MANAGE")).thenReturn(Mono.empty());
        List<AgentResult> expected = List.of(new AgentResult(
                "feedback-to-golden-record", AgentResult.Status.SUCCESS, "done", Map.of()));
        when(orchestratorService.runPipeline(eq("feedback-to-test-pipeline"), any(AgentContext.class)))
                .thenReturn(Mono.just(expected));

        StepVerifier.create(controller().generateTestFromFeedback(
                        new FeedbackToTestRequest(projectId, feedbackId)))
                .expectNext(expected)
                .verifyComplete();

        ArgumentCaptor<AgentContext> context = ArgumentCaptor.forClass(AgentContext.class);
        verify(orchestratorService).runPipeline(eq("feedback-to-test-pipeline"), context.capture());
        assertThat(context.getValue().payload())
                .containsEntry("projectId", projectId)
                .containsEntry("feedbackId", feedbackId)
                .doesNotContainKey("feedbackItem")
                .doesNotContainKey("feedbackItems");
    }

    @Test
    void evaluationDoesNotRunWhenPermissionIsMissing() {
        UUID projectId = UUID.randomUUID();
        when(projectAccessPolicy.requireProjectAccess(projectId, "RAG_EVALUATION_PROJECT_SCOPE"))
                .thenReturn(Mono.just(RequestIdentity.authenticated(
                        "user", "user", List.of(), List.of(), List.of(projectId.toString()), List.of())));
        when(permissionDecisionService.require("AGENTOPS_VIEW"))
                .thenReturn(Mono.error(new IllegalStateException("denied")));
        doReturn(Mono.never()).when(evaluationService).evaluate(projectId);
        clearInvocations(evaluationService);

        StepVerifier.create(controller().evaluate(projectId))
                .expectErrorMessage("denied")
                .verify();

        verify(evaluationService, never()).evaluate(any(UUID.class));
    }

    private RagEvaluationController controller() {
        return new RagEvaluationController(
                evaluationService,
                orchestratorService,
                projectAccessPolicy,
                permissionDecisionService
        );
    }
}
