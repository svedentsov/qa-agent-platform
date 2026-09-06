package com.svedentsov.qa.pushquality.application;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Mono;
import java.util.Map;
import java.util.UUID;
import static org.mockito.Mockito.*;
import static org.assertj.core.api.Assertions.*;
import static com.svedentsov.qa.pushquality.application.PushSemanticLlmSettingsPort.Match.*;

class PushEvaluatorControlBatchVersionsReaderTest {
    private final UUID project=UUID.randomUUID(),run=UUID.randomUUID(),batch=UUID.randomUUID();
    private final PushSemanticBatchService batches=mock(PushSemanticBatchService.class);
    private final PushSemanticBatchAccess access=mock(PushSemanticBatchAccess.class);
    private final PushEvaluatorTestDependencies expected=mock(PushEvaluatorTestDependencies.class);
    private final PushEvaluatorBatchRuntimeAttestation runtime=mock(PushEvaluatorBatchRuntimeAttestation.class);
    private final PushEvaluatorControlBatchVersionsReader reader=new PushEvaluatorControlBatchVersionsReader(batches,runtime);
    private final PushSemanticBatchVersions saved=new PushSemanticBatchVersions("profile-1","prompt-1","a".repeat(64),
        "rubric-1","b".repeat(64),"schema-1","c".repeat(64),"capability-1","d".repeat(64),"sanitizer-1","reference-1",null);
    private final PushSemanticAttemptSettingsReader.Result source=new PushSemanticAttemptSettingsReader.Result(
        PushSemanticAttemptSettingsReader.Origin.CACHE_SOURCE,new PushSemanticLlmSettingsPort.Settings(project,run,batch,
            UUID.randomUUID(),"CONFIGURABLE_EVALUATOR_EXECUTE","model",null,null));

    @BeforeEach void setup() {
        when(expected.projectId()).thenReturn(project);
        when(expected.capability()).thenReturn(new PushEvaluatorTestDependencies.Capability("capability-1","d".repeat(64)));
        when(expected.runtimeContracts()).thenReturn(Map.of("rubricVersion","rubric-1","rubricDigest","b".repeat(64),
            "outputContractVersion","schema-1","baseOutputSchemaDigest","c".repeat(64),"batchSanitizerVersion","sanitizer-1"));
        when(batches.findBatchAccess(project,batch)).thenReturn(Mono.just(access));
        when(access.projectId()).thenReturn(project); when(access.runId()).thenReturn(run);
        when(access.semanticBatchId()).thenReturn(batch); when(access.versions()).thenReturn(saved);
        when(runtime.compare(access,source.physical().runtimeReceipt(),expected)).thenReturn(Mono.just(MATCH));
    }
    @Test void exactPhysicalSourcePinsMatch() {
        assertThat(reader.read(source,expected).block()).isEqualTo(MATCH);
        verify(batches).findBatchAccess(project,batch);
    }
    @Test void changedModelRuntimeIsMismatch() {
        when(expected.capability()).thenReturn(new PushEvaluatorTestDependencies.Capability("capability-1","e".repeat(64)));
        assertThat(reader.read(source,expected).block()).isEqualTo(MISMATCH);
    }
    @Test void eachRecordedContractIsCompared() {
        var baseline=expected.runtimeContracts();
        for(var key:baseline.keySet()) {
            var altered=new java.util.HashMap<>(baseline); altered.put(key,"different");
            when(expected.runtimeContracts()).thenReturn(altered);
            assertThat(reader.read(source,expected).block()).as(key).isEqualTo(MISMATCH);
        }
    }
    @Test void missingContractIsUnknownNotCurrentDefault() {
        when(expected.runtimeContracts()).thenReturn(Map.of());
        assertThat(reader.read(source,expected).block()).isEqualTo(UNKNOWN);
    }
    @Test void missingMetadataIsUnknownAndStorageFailurePropagates() {
        when(batches.findBatchAccess(project,batch)).thenReturn(Mono.empty());
        assertThat(reader.read(source,expected).block()).isEqualTo(UNKNOWN);
        var failure=new IllegalStateException("storage unavailable");
        when(batches.findBatchAccess(project,batch)).thenReturn(Mono.error(failure));
        assertThatThrownBy(()->reader.read(source,expected).block()).isSameAs(failure);
    }
    @Test void foreignSavedRunCannotBeCompared() {
        when(access.runId()).thenReturn(UUID.randomUUID());
        assertThatThrownBy(()->reader.read(source,expected).block()).hasMessage("CONTROL_BATCH_VERSIONS_SCOPE_MISMATCH");
    }
    @Test void missingRuntimeReceiptCannotQualifyMatchingPins() {
        when(runtime.compare(access,null,expected)).thenReturn(Mono.just(UNKNOWN));
        assertThat(reader.read(source,expected).block()).isEqualTo(UNKNOWN);
    }
    @Test void runtimeMismatchWinsOverUnknownPins() {
        when(expected.runtimeContracts()).thenReturn(Map.of());
        when(runtime.compare(access,null,expected)).thenReturn(Mono.just(MISMATCH));
        assertThat(reader.read(source,expected).block()).isEqualTo(MISMATCH);
    }
    @Test void pinMismatchDoesNotReadPrivateRuntimeInput() {
        when(expected.capability()).thenReturn(new PushEvaluatorTestDependencies.Capability("other","d".repeat(64)));
        assertThat(reader.read(source,expected).block()).isEqualTo(MISMATCH);
        verifyNoInteractions(runtime);
    }
    @Test void runtimeReadFailuresPropagate() {
        when(runtime.compare(access,null,expected)).thenReturn(Mono.error(new IllegalStateException("denied")));
        assertThatThrownBy(()->reader.read(source,expected).block()).hasMessage("denied");
    }
}
