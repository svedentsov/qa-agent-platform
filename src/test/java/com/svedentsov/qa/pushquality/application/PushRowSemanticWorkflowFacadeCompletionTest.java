package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.application.PushConfigurableEvaluatorExecutionService.EvaluationResult;
import com.svedentsov.qa.pushquality.application.PushConfigurableEvaluatorSelector.Selection;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.ProfileRuntimeSnapshot;
import com.svedentsov.qa.pushquality.domain.PushEvaluationQueryContracts.SemanticState;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorProfileContracts.EvaluatorBinding;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorProfileContracts.EvaluatorPromptLineage;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorProfileContracts.Publication;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorProfileContracts.RuntimeConfiguration;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorScoringContracts.EvaluationApplicability;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorScoringContracts.SemanticAuthority;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorScoringContracts.SemanticEvaluation;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorScoringContracts.SemanticFamilyObservation;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorScoringContracts.SemanticFamilyStatus;
import com.svedentsov.qa.pushquality.domain.PushRowDetailContracts.SemanticCachePolicy;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorResultContracts.EvaluatorResultStatus;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts.EvaluatorRuleCode;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts.EvaluatorRuleGroup;
import com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts.SemanticTaskType;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class PushRowSemanticWorkflowFacadeCompletionTest {

    @Test
    void missingEvaluatorAttemptsCannotBecomeACompletedSemanticResult() {
        String evaluatorCode = "CHECK_TITLE";
        EvaluatorRuleGroup group = EvaluatorRuleGroup.valueOf("CUSTOM");
        EvaluatorRuleCode rule = EvaluatorRuleCode.of(
                evaluatorCode,
                group
        );
        EvaluatorBinding binding = new EvaluatorBinding(
                evaluatorCode,
                group.name(),
                SemanticTaskType.CONFIGURABLE_EVALUATOR_EXECUTE,
                UUID.fromString(
                        "10000000-0000-0000-0000-000000000001"
                ),
                1,
                "a".repeat(64)
        );

        Publication publication = mock(Publication.class);
        RuntimeConfiguration runtime = mock(RuntimeConfiguration.class);
        EvaluatorPromptLineage lineage = mock(EvaluatorPromptLineage.class);
        ProfileRuntimeSnapshot profile = mock(ProfileRuntimeSnapshot.class);
        PushSemanticEvaluationRequest request = mock(
                PushSemanticEvaluationRequest.class
        );
        Selection selection = mock(Selection.class);

        when(profile.evaluatorPublication()).thenReturn(publication);
        when(publication.bindings()).thenReturn(List.of(binding));
        when(publication.runtimeConfiguration()).thenReturn(runtime);
        when(runtime.evaluatorPromptLineage()).thenReturn(lineage);
        when(lineage.matchesBindings(List.of(binding))).thenReturn(true);
        when(lineage.promptVersion()).thenReturn("evaluator-prompt-v1");
        when(selection.applicability()).thenReturn(
                EvaluationApplicability.APPLICABLE
        );
        when(selection.enabledRuleCodes()).thenReturn(Set.of(evaluatorCode));
        when(request.semanticCachePolicy()).thenReturn(
                SemanticCachePolicy.ALLOW_REUSE
        );
        when(request.modelCapabilityProfileVersion()).thenReturn("model-v1");
        when(request.modelFingerprint()).thenReturn("b".repeat(64));

        SemanticFamilyObservation failed = new SemanticFamilyObservation(
                group,
                List.of(rule),
                SemanticFamilyStatus.FAILED,
                null
        );
        EvaluationResult execution = new EvaluationResult(
                new SemanticEvaluation(
                        SemanticAuthority.DECISION_ELIGIBLE,
                        List.of(failed)
                ),
                null,
                List.of()
        );

        var completion = PushRowSemanticWorkflowFacade.completed(
                request,
                profile,
                selection,
                execution
        );

        assertThat(completion.state()).isEqualTo(SemanticState.PARTIAL);
        assertThat(completion.failureCode()).isEqualTo(
                PushRowSemanticWorkflowFacade
                        .EVALUATOR_EXECUTION_INCOMPLETE
        );
        assertThat(completion.latestSemanticExecutionId()).isNull();
        assertThat(completion.freshVerificationRequired()).isTrue();
        assertThat(completion.reviewRequired()).isTrue();
        assertThat(completion.evaluatorResults()).singleElement()
                .satisfies(result -> {
                    assertThat(result.evaluatorCode())
                            .isEqualTo(evaluatorCode);
                    assertThat(result.status())
                            .isEqualTo(EvaluatorResultStatus.FAILED);
                    assertThat(result.safeSummaryCode())
                            .isEqualTo("EVALUATOR_EXECUTION_FAILED");
                });
    }
}
