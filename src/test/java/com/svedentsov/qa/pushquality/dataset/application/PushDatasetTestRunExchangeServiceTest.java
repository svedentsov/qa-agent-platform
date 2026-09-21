package com.svedentsov.qa.pushquality.dataset.application;

import com.svedentsov.qa.iam.security.PermissionDecisionService;
import com.svedentsov.qa.pushquality.application.PushProjectScopeAuthorizer;
import com.svedentsov.qa.pushquality.application.PushScoreExplanationService;
import com.svedentsov.qa.pushquality.application.port.identity.PushActor;
import com.svedentsov.qa.pushquality.dataset.application.PushDatasetTestRunPort.GoldenEvaluatorTraceBinding;
import com.svedentsov.qa.pushquality.domain.PushScoreExplanationContracts.SemanticExchange;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.util.Optional;
import java.util.UUID;

import static com.svedentsov.qa.iam.domain.IamPermissionCatalog.PUSH_QUALITY_DATASET_READ;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

class PushDatasetTestRunExchangeServiceTest {

    @Test
    void authorizesDatasetReadAndDelegatesOnlyTheExactResolvedLineage() {
        UUID projectId = UUID.randomUUID();
        UUID runId = UUID.randomUUID();
        UUID itemId = UUID.randomUUID();
        UUID operationalRunId = UUID.randomUUID();
        UUID rowId = UUID.randomUUID();
        UUID rowEvaluationId = UUID.randomUUID();
        UUID stageAttemptId = UUID.randomUUID();
        UUID evaluatorVersionId = UUID.randomUUID();
        String evaluatorCode = "TOV_POSITIONING_CLAIM";
        GoldenEvaluatorTraceBinding binding = new GoldenEvaluatorTraceBinding(
            projectId, runId, itemId, operationalRunId, rowId,
            rowEvaluationId, stageAttemptId, evaluatorCode, evaluatorVersionId,
            7
        );
        SemanticExchange exchange = mock(SemanticExchange.class);
        PushProjectScopeAuthorizer projects = mock(
            PushProjectScopeAuthorizer.class
        );
        PermissionDecisionService permissions = mock(
            PermissionDecisionService.class
        );
        PushDatasetTestRunPort runs = mock(PushDatasetTestRunPort.class);
        PushScoreExplanationService explanations = mock(
            PushScoreExplanationService.class
        );
        when(projects.requireProjectAccess(projectId)).thenReturn(Mono.just(
            new PushActor("actor", Optional.of("actor"), PushActor.TrustLevel.AUTHENTICATED)
        ));
        when(permissions.require(PUSH_QUALITY_DATASET_READ))
            .thenReturn(Mono.empty());
        when(runs.findGoldenEvaluatorTraceBinding(
            projectId, runId, itemId, evaluatorCode
        )).thenReturn(Mono.just(binding));
        when(explanations.exchange(
            operationalRunId, rowId, rowEvaluationId, stageAttemptId
        )).thenReturn(Mono.just(exchange));

        StepVerifier.create(new PushDatasetTestRunExchangeService(
                projects, permissions, runs, explanations
            ).exchange(projectId, runId, itemId, evaluatorCode))
            .expectNext(exchange)
            .verifyComplete();

        verify(permissions).require(PUSH_QUALITY_DATASET_READ);
        verify(projects).requireProjectAccess(projectId);
        verify(explanations).exchange(
            operationalRunId, rowId, rowEvaluationId, stageAttemptId
        );
    }

    @Test
    void rejectsInvalidEvaluatorCodeAfterProjectAndDatasetAuthorization() {
        UUID projectId = UUID.randomUUID();
        UUID runId = UUID.randomUUID();
        UUID itemId = UUID.randomUUID();
        PushProjectScopeAuthorizer projects = mock(
            PushProjectScopeAuthorizer.class
        );
        PermissionDecisionService permissions = mock(
            PermissionDecisionService.class
        );
        PushDatasetTestRunPort runs = mock(PushDatasetTestRunPort.class);
        PushScoreExplanationService explanations = mock(
            PushScoreExplanationService.class
        );
        when(projects.requireProjectAccess(projectId)).thenReturn(Mono.just(
            new PushActor("actor", Optional.of("actor"), PushActor.TrustLevel.AUTHENTICATED)
        ));
        when(permissions.require(PUSH_QUALITY_DATASET_READ))
            .thenReturn(Mono.empty());

        StepVerifier.create(new PushDatasetTestRunExchangeService(
                projects, permissions, runs, explanations
            ).exchange(projectId, runId, itemId, "invalid-code"))
            .expectErrorSatisfies(error -> assertThat(error)
                .hasMessage("PUSH_DATASET_EVALUATOR_CODE_INVALID"))
            .verify();

        verify(projects).requireProjectAccess(projectId);
        verify(permissions).require(PUSH_QUALITY_DATASET_READ);
        verify(runs, never()).findGoldenEvaluatorTraceBinding(
            projectId, runId, itemId, "invalid-code"
        );
        verify(explanations, never()).exchange(
            org.mockito.ArgumentMatchers.any(),
            org.mockito.ArgumentMatchers.any(),
            org.mockito.ArgumentMatchers.any(),
            org.mockito.ArgumentMatchers.any()
        );
    }

    @Test
    void hidesARepositoryBindingThatDoesNotMatchTheRequestedScope() {
        UUID projectId = UUID.randomUUID();
        UUID runId = UUID.randomUUID();
        UUID itemId = UUID.randomUUID();
        UUID otherItemId = UUID.randomUUID();
        String evaluatorCode = "TOV_POSITIONING_CLAIM";
        PushProjectScopeAuthorizer projects = mock(
            PushProjectScopeAuthorizer.class
        );
        PermissionDecisionService permissions = mock(
            PermissionDecisionService.class
        );
        PushDatasetTestRunPort runs = mock(PushDatasetTestRunPort.class);
        PushScoreExplanationService explanations = mock(
            PushScoreExplanationService.class
        );
        when(projects.requireProjectAccess(projectId)).thenReturn(Mono.just(
            new PushActor("actor", Optional.of("actor"), PushActor.TrustLevel.AUTHENTICATED)
        ));
        when(permissions.require(PUSH_QUALITY_DATASET_READ))
            .thenReturn(Mono.empty());
        when(runs.findGoldenEvaluatorTraceBinding(
            projectId, runId, itemId, evaluatorCode
        )).thenReturn(Mono.just(new GoldenEvaluatorTraceBinding(
            projectId, runId, otherItemId, UUID.randomUUID(), UUID.randomUUID(),
            UUID.randomUUID(), UUID.randomUUID(), evaluatorCode,
            UUID.randomUUID(), 7
        )));

        StepVerifier.create(new PushDatasetTestRunExchangeService(
                projects, permissions, runs, explanations
            ).exchange(projectId, runId, itemId, evaluatorCode))
            .expectErrorSatisfies(error -> {
                assertThat(error).hasMessage("PUSH_DATASET_GOLDEN_TRACE_NOT_FOUND");
            })
            .verify();

        verify(explanations, never()).exchange(
            org.mockito.ArgumentMatchers.any(),
            org.mockito.ArgumentMatchers.any(),
            org.mockito.ArgumentMatchers.any(),
            org.mockito.ArgumentMatchers.any()
        );
    }
}
