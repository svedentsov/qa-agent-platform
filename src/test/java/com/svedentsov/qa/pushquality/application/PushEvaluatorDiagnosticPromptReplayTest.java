package com.svedentsov.qa.pushquality.application;

import com.fasterxml.jackson.databind.json.JsonMapper;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorExecutionContractContracts.TransportConfiguration;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.*;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts.*;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts.*;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.List;

import static com.svedentsov.qa.pushquality.application.PushEvaluatorDiagnosticFixture.*;
import static com.svedentsov.qa.pushquality.application.PushSemanticBatchAccess.EvaluationSubjectType.BATCH_RUN;
import static com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts.SemanticTaskType.CONFIGURABLE_EVALUATOR_EXECUTE;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class PushEvaluatorDiagnosticPromptReplayTest {
    private final PushEvaluatorDiagnosticFixture fixture=new PushEvaluatorDiagnosticFixture();
    private final PushProfileRunPromptPort runs=mock(PushProfileRunPromptPort.class);
    private final PushProfileRunPromptMaterialResolver resolver=new PushProfileRunPromptMaterialResolver(runs,fixture.lineage,
        mock(PushGlobalEvaluatorPromptMaterialResolver.class));
    private final Instant now=Instant.parse("2026-09-07T00:00:00.123456789Z");

    @Test void roundTripKeepsExactPinsAndNeverAddsProfileOrPrivateText() throws Exception {
        var runtime=runtime(); var mapper=JsonMapper.builder().findAndAddModules().build();
        String json=mapper.writeValueAsString(runtime);
        var restored=mapper.readValue(json,PushEvaluatorTestRuntimeSnapshot.class);
        assertThat(restored).isEqualTo(runtime);
        assertThat(restored.startedAt().getNano()).isEqualTo(123456000);
        assertThat(restored.taskVersions().evaluationProfileVersion()).isEqualTo("evaluator-version:"+VERSION+":1");
        assertThat(restored.taskVersions().promptDigest()).isEqualTo(runtime.material().promptLineage().promptDigest());
        assertThat(json).doesNotContain(PROMPT,"rawInstruction","profileId","publicationId","oracle");
        assertThat(runtime.toString()).doesNotContain(PROMPT);
    }

    @Test void providerResolvesExactSavedVersionFromDiagnosticSource() {
        var runtime=runtime(); var access=access(runtime); var batch=batch(runtime,CODE);
        source(runtime);
        var instruction=resolver.resolve(access,batch).block();
        assertThat(instruction.rawInstruction()).isEqualTo(PROMPT);
        assertThat(instruction.modelConfiguration()).isEqualTo(fixture.version.modelConfiguration());
        assertThat(instruction.versionBinding()).isEqualTo(runtime.material().bindings().getFirst().promptVersion());
        verify(runs).findSource(PROJECT,runtime.runId(),CONFIGURABLE_EVALUATOR_EXECUTE,runtime.dependencies().fingerprint());
    }

    @Test void unavailableSnapshotDoesNotFallbackToGlobalOrProfile() {
        var runtime=runtime(); clearInvocations(fixture.catalog);
        when(runs.findSource(any(),any(),any(),any())).thenReturn(Mono.empty());
        assertThatThrownBy(()->resolver.resolve(access(runtime),batch(runtime,CODE)).block()).hasMessage("Exact run prompt lineage is unavailable");
        verifyNoInteractions(fixture.catalog);
    }

    @Test void changedSelectedEvaluatorOrCoordinateFailsBeforePromptLookup() {
        var runtime=runtime(); source(runtime); clearInvocations(fixture.catalog);
        assertThatThrownBy(()->resolver.resolve(access(runtime),batch(runtime,"CHECK_POLITENESS")).block()).hasMessage("Exact diagnostic evaluator input is unavailable");
        var batch=batch(runtime,CODE); var input=(ConfigurableEvaluatorTaskInput)batch.taskInput();
        when(batch.taskInput()).thenReturn(new ConfigurableEvaluatorTaskInput(input.evaluatorGroup(),"evaluator-version:"+id(99)+":1",input.items(),
            null,
            com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.RuntimeConfiguration.DEFAULT_LLM));
        assertThatThrownBy(()->resolver.resolve(access(runtime),batch).block()).hasMessage("Exact diagnostic evaluator input is unavailable");
        verifyNoInteractions(fixture.catalog);
    }

    @Test void differentProjectRunRetentionOrTaskPinsNeverResolvePrompt() {
        var runtime=runtime(); source(runtime); clearInvocations(fixture.catalog);
        var access=access(runtime); when(access.projectId()).thenReturn(id(99));
        assertThatThrownBy(()->resolver.resolve(access,batch(runtime,CODE)).block()).hasMessage("Batch belongs to another run prompt source");
        when(access.projectId()).thenReturn(PROJECT); when(access.runId()).thenReturn(id(99));
        assertThatThrownBy(()->resolver.resolve(access,batch(runtime,CODE)).block()).hasMessage("Batch belongs to another run prompt source");
        when(access.runId()).thenReturn(runtime.runId()); when(access.retentionDeadline()).thenReturn(runtime.retentionDeadline().plusSeconds(1));
        assertThatThrownBy(()->resolver.resolve(access,batch(runtime,CODE)).block()).hasMessage("Diagnostic batch pins changed");
        when(access.retentionDeadline()).thenReturn(runtime.retentionDeadline()); when(access.versions()).thenReturn(null);
        assertThatThrownBy(()->resolver.resolve(access,batch(runtime,CODE)).block()).hasMessage("Diagnostic batch pins changed");
        verifyNoInteractions(fixture.catalog);
    }

    @Test void tamperedRuntimeRubricAndModelAreRejectedDuringDeserialize() throws Exception {
        var runtime=runtime(); var mapper=JsonMapper.builder().findAndAddModules().build();
        for(String field:List.of("rubricVersion","rubricDigest","modelFingerprint","promptDigest","outputSchemaDigest")) {
            var tree=mapper.valueToTree(runtime);
            ((com.fasterxml.jackson.databind.node.ObjectNode)tree.get("taskVersions")).put(field,
                field.endsWith("Version")?"changed-v1":"9".repeat(64));
            assertThatThrownBy(()->mapper.treeToValue(tree,PushEvaluatorTestRuntimeSnapshot.class)).hasMessageContaining("Diagnostic task pins");
        }
    }

    @Test void changedSavedPromptFailsClosedEvenIfVersionIdStillExists() {
        var runtime=runtime(); source(runtime);
        when(fixture.version.compiledPrompt()).thenReturn("CHANGED_PRIVATE_PROMPT");
        // Recreate the provider reader after restart; a warm immutable cache may
        // legitimately retain the original saved material.
        var restarted=new PushProfileRunPromptMaterialResolver(runs,new PushEvaluatorPromptLineageCompiler(
            new PushGlobalEvaluatorPromptMaterialResolver(fixture.catalog,fixture.compiler)),mock(PushGlobalEvaluatorPromptMaterialResolver.class));
        assertThatThrownBy(()->restarted.resolve(access(runtime),batch(runtime,CODE)).block())
            .isInstanceOf(IllegalStateException.class).hasMessageNotContaining("CHANGED_PRIVATE_PROMPT");
    }

    @Test void deterministicSnapshotHasNoObservedModelOrProviderInstruction() {
        when(fixture.version.runtimeConfiguration()).thenReturn(RuntimeConfiguration.DEFAULT_DETERMINISTIC);
        var runtime=runtime(); source(runtime);
        assertThat(runtime.dependencies().inference()).isNull(); assertThat(runtime.dependencies().capability()).isNull();
        assertThat(runtime.taskVersions().modelCapabilityProfileVersion()).isEqualTo("NOT_USED");
        assertThatThrownBy(()->resolver.resolve(access(runtime),batch(runtime,CODE)).block()).hasMessage("Exact diagnostic evaluator input is unavailable");
    }

    private PushEvaluatorTestRuntimeSnapshot runtime() {
        var material=fixture.material(); var binding=material.bindings().getFirst(); boolean llm=binding.executionConfiguration().mechanism()==ExecutionMechanism.LLM;
        var dependencies=new PushEvaluatorTestDependencies(PushEvaluatorTestDependencies.VERSION,PROJECT,VERSION,
            PushEvaluatorTestDependencies.materialFingerprint(material),binding.executionConfiguration().mechanism(),
            llm?PushSemanticResolvedInferenceManifest.resolve(CONFIGURABLE_EVALUATOR_EXECUTE,fixture.version.modelConfiguration()):null,
            llm?new TransportConfiguration("push-semantic-http-transport-v1",180000,10000,262144):null,
            llm?new PushEvaluatorTestDependencies.Capability("cap-v1","d".repeat(64)):null,List.of(),
            PushEvaluatorTestDependencyResolver.runtimeContracts(binding,fixture.contracts),null);
        var job=new PushEvaluatorTestRunPort.Job(id(20),PROJECT,DATASET,REVISION,material,dependencies,"1".repeat(64),"CALIBRATION",
            PushEvaluatorTestRunPort.SelectionMode.SELECTED,null,1,1,PushEvaluatorTestRunPort.Status.PREPARING,0,"actor",now,now,null);
        return PushEvaluatorTestRuntimeSnapshot.freeze(job,fixture.contracts,now,now.plusSeconds(3600));
    }
    private void source(PushEvaluatorTestRuntimeSnapshot runtime) {
        when(runs.findSource(any(),any(),any(),any())).thenReturn(Mono.just(new PushRunPromptSource(PROJECT,runtime.runId(),runtime.dependencies().fingerprint(),null,runtime)));
    }
    private PushSemanticBatchAccess access(PushEvaluatorTestRuntimeSnapshot runtime) {
        var access=mock(PushSemanticBatchAccess.class);
        when(access.projectId()).thenReturn(PROJECT); when(access.runId()).thenReturn(runtime.runId());
        when(access.taskType()).thenReturn(CONFIGURABLE_EVALUATOR_EXECUTE); when(access.evaluationSubjectType()).thenReturn(BATCH_RUN);
        when(access.evaluationSubjectId()).thenReturn(runtime.runId()); when(access.configFingerprint()).thenReturn(runtime.dependencies().fingerprint());
        when(access.versions()).thenReturn(runtime.taskVersions()); when(access.retentionDeadline()).thenReturn(runtime.retentionDeadline());
        return access;
    }
    private PrivateSemanticBatch batch(PushEvaluatorTestRuntimeSnapshot runtime,String code) {
        var content=new SemanticContentItem("row-1","1".repeat(64),"Title","Body",List.of(),List.of());
        var group=EvaluatorRuleGroup.valueOf("STYLE");
        var item=new ConfigurableEvaluatorItem("evaluator:"+code.toLowerCase(),content.contentHash(),EvaluatorRuleCode.of(code,group),content,
            List.of(new EvidenceSpan(SemanticContentField.TITLE,0,5,"Title")));
        var input=new ConfigurableEvaluatorTaskInput(group,"evaluator-version:"+VERSION+":1",List.of(item),null,
            runtime.material().bindings().getFirst().executionConfiguration());
        var batch=mock(PrivateSemanticBatch.class); when(batch.taskInput()).thenReturn(input); return batch;
    }
}
