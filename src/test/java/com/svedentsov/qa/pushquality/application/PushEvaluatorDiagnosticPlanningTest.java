package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.application.PushEvaluatorTestRunPort.*;
import com.svedentsov.qa.pushquality.application.PushSemanticStagePlanner.PlanningContext;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorExecutionContractContracts.TransportConfiguration;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.*;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts.SemanticContentItem;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.List;
import java.util.Map;

import static com.svedentsov.qa.pushquality.application.PushEvaluatorDiagnosticFixture.*;
import static com.svedentsov.qa.pushquality.application.PushSemanticBatchAccess.EvaluationSubjectType.BATCH_RUN;
import static com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts.SemanticTaskType.CONFIGURABLE_EVALUATOR_EXECUTE;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

/** Real planner, exact material/prompt compiler and runtime contract registry; zero provider calls. */
class PushEvaluatorDiagnosticPlanningTest {
    private static final Instant NOW=Instant.parse("2026-09-07T01:00:00Z");
    private static final SemanticContentItem CONTENT=new SemanticContentItem(id(18).toString(),"d".repeat(64),"Title","Description",List.of());
    private final PushEvaluatorDiagnosticFixture fixture=new PushEvaluatorDiagnosticFixture();
    private final PushSemanticBatchService batches=mock(PushSemanticBatchService.class);
    private final PushSemanticStagePlanner planner=new PushSemanticStagePlanner(batches,new PushSemanticPromptEnvelopeFactory(fixture.contracts),fixture.contracts);

    @ParameterizedTest @EnumSource(ExecutionMechanism.class)
    void savedMaterialReachesRealPlannerWithoutPretendingToBeProfile(ExecutionMechanism mechanism) {
        var runtime=runtime(mechanism); var context=context(runtime,true);
        var selection=new PushConfigurableEvaluatorSelector().selectMaterial(runtime.material(),CONTENT,PushEvaluatorProjectReferenceResolver.ResolvedReferences.empty());
        var calls=mechanism==ExecutionMechanism.LLM?selection.calls():List.<com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts.ConfigurableEvaluatorTaskInput>of();
        var budget=PushSemanticPlanningBudget.forProfileRun(NOW,1,1);
        var plan=planner.planConfigurableEvaluatorStages(context,CONTENT,calls,budget,NOW);
        assertThat(plan.calls()).hasSize(mechanism==ExecutionMechanism.LLM?1:0);
        assertThat(plan.unprocessed()).isEmpty();
        assertThat(budget.snapshot().runCalls()).isEqualTo(mechanism==ExecutionMechanism.LLM?1:0);
        if (mechanism==ExecutionMechanism.LLM) {
            assertThat(plan.calls().getFirst().maxOutputTokens()).isEqualTo(12288);
            assertThat(plan.calls().getFirst().batchCommand().versions()).isEqualTo(runtime.taskVersions());
        }
        verifyNoInteractions(batches);
    }

    @Test void evaluatorVersionLookingStringWithoutSavedMaterialDoesNotBypassCanonicalChecks() {
        var runtime=runtime(ExecutionMechanism.LLM); var budget=PushSemanticPlanningBudget.forProfileRun(NOW,1,1);
        var selection=new PushConfigurableEvaluatorSelector().selectMaterial(runtime.material(),CONTENT,PushEvaluatorProjectReferenceResolver.ResolvedReferences.empty());
        assertThatThrownBy(()->planner.planConfigurableEvaluatorStages(context(runtime,false),CONTENT,selection.calls(),budget,NOW))
            .hasMessageContaining("versions are not canonical");
        assertThat(budget.snapshot().runCalls()).isZero(); verifyNoInteractions(batches);
    }

    @Test void changedSavedMaterialScopeIsRejectedBeforeBudgetOrBatchMaterialization() {
        var runtime=runtime(ExecutionMechanism.LLM);
        assertThatThrownBy(()->new PlanningContext(id(90),runtime.runId(),BATCH_RUN,runtime.runId(),runtime.dependencies().fingerprint(),
            Map.of(CONFIGURABLE_EVALUATOR_EXECUTE,runtime.taskVersions()),runtime.retentionDeadline(),runtime.material().executionPlan(),Map.of(),runtime.material(),Map.of()))
            .hasMessageContaining("planning scope changed");
        verifyNoInteractions(batches);
    }

    @Test void deterministicMaterialCannotAcquireModelCallEvenWithAnInferenceManifest() {
        var runtime=runtime(ExecutionMechanism.DETERMINISTIC);
        var selected=new PushConfigurableEvaluatorSelector().selectMaterial(runtime.material(),CONTENT,PushEvaluatorProjectReferenceResolver.ResolvedReferences.empty());
        var version=selected.calls().getFirst().evaluatorVersion();
        var ctx=context(runtime,true).withResolvedInference(Map.of(version,PushSemanticResolvedInferenceManifest.resolve(CONFIGURABLE_EVALUATOR_EXECUTE,ModelConfiguration.DEFAULT)));
        var budget=PushSemanticPlanningBudget.forProfileRun(NOW,1,1);
        assertThatThrownBy(()->planner.planConfigurableEvaluatorStages(ctx,CONTENT,selected.calls(),budget,NOW)).hasMessageContaining("planning input changed");
        assertThat(budget.snapshot().runCalls()).isZero(); verifyNoInteractions(batches);
    }

    private PlanningContext context(PushEvaluatorTestRuntimeSnapshot runtime,boolean material) {
        var versions=runtime.taskVersions();
        Map<String,PushSemanticResolvedInferenceManifest.Manifest> inference=runtime.dependencies().inference()==null?Map.of():
            Map.of(versions.evaluationProfileVersion(),runtime.dependencies().inference());
        return new PlanningContext(PROJECT,runtime.runId(),BATCH_RUN,runtime.runId(),runtime.dependencies().fingerprint(),Map.of(CONFIGURABLE_EVALUATOR_EXECUTE,versions),
            runtime.retentionDeadline(),runtime.material().executionPlan(),inference,material?runtime.material():null,Map.of());
    }

    private PushEvaluatorTestRuntimeSnapshot runtime(ExecutionMechanism mechanism) {
        when(fixture.version.runtimeConfiguration()).thenReturn(mechanism==ExecutionMechanism.LLM?RuntimeConfiguration.DEFAULT_LLM:RuntimeConfiguration.DEFAULT_DETERMINISTIC);
        var material=fixture.material(); var references=new PushEvaluatorProjectReferenceResolver(mock(PushProjectDictionaryPort.class));
        var probe=mock(PushSemanticOllamaCapabilityProbe.class);
        when(probe.probe()).thenReturn(Mono.just(new PushSemanticOllamaCapabilityProbe.CapabilityDecision(PushSemanticOllamaCapabilityProbe.PROFILE_VERSION,true,List.of(),"d".repeat(64))));
        var transport=mock(PushSemanticTransportConfigurationPort.class);
        when(transport.current()).thenReturn(new TransportConfiguration("push-semantic-http-transport-v1",180000,10000,262144));
        var deps=fixture.dependencies(references,probe,transport).capture(material,fixture.version).block();
        var job=new Job(id(30),PROJECT,DATASET,REVISION,material,deps,"a".repeat(64),"CALIBRATION",SelectionMode.SELECTED,null,1,1,Status.PREPARING,1,"fixture",NOW,NOW,null);
        return PushEvaluatorTestRuntimeSnapshot.freeze(job,fixture.contracts,NOW,NOW.plusSeconds(3600));
    }
}
