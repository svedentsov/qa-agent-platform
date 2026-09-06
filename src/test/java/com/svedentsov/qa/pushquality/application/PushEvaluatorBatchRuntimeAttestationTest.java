package com.svedentsov.qa.pushquality.application;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Mono;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static com.svedentsov.qa.pushquality.application.PushSemanticLlmSettingsPort.Match;

class PushEvaluatorBatchRuntimeAttestationTest {
    private final PushSemanticBatchReadPort batches=mock(PushSemanticBatchReadPort.class);
    private final PushSemanticOutputSchemaRegistry schemas=mock(PushSemanticOutputSchemaRegistry.class);
    private final PushSemanticBatchAccess access=mock(PushSemanticBatchAccess.class);
    private final PushEvaluatorTestDependencies expected=mock(PushEvaluatorTestDependencies.class);
    private final PushEvaluatorBatchRuntimeAttestation reader=new PushEvaluatorBatchRuntimeAttestation(batches,schemas);
    private final PushSemanticRuntimeContractReceipt receipt=new PushSemanticRuntimeContractReceipt(
        PushSemanticRuntimeContractReceipt.VERSION,Map.of("rubricVersion","r1","rubricDigest","a".repeat(64),
        "outputContractVersion","o1","effectiveOutputSchemaDigest","b".repeat(64),"securityPolicyDigest","c".repeat(64),
        "envelopeVersion","e1","evidenceCanonicalizerVersion","c1"),null);

    PushEvaluatorBatchRuntimeAttestationTest() {
        var project=UUID.randomUUID();
        when(access.projectId()).thenReturn(project); when(expected.projectId()).thenReturn(project);
        when(expected.runtimeContracts()).thenReturn(receipt.contracts());
        when(access.retentionDeadline()).thenReturn(Instant.now().plusSeconds(600));
    }
    @Test void absentReceiptDoesNotReadPrivateInput() {
        assertThat(reader.compare(access,null,expected).block()).isEqualTo(Match.UNKNOWN);
        verifyNoInteractions(batches,schemas);
    }
    @Test void knownMismatchWinsEvenAfterRetention() {
        when(expected.runtimeContracts()).thenReturn(Map.of("rubricVersion","different"));
        when(access.retentionDeadline()).thenReturn(Instant.EPOCH);
        assertThat(reader.compare(access,receipt,expected).block()).isEqualTo(Match.MISMATCH);
        verifyNoInteractions(batches,schemas);
    }
    @Test void expiredPrivateInputRemainsUnknown() {
        when(access.retentionDeadline()).thenReturn(Instant.EPOCH);
        assertThat(reader.compare(access,receipt,expected).block()).isEqualTo(Match.UNKNOWN);
        verifyNoInteractions(batches,schemas);
    }
    @Test void foreignProjectIsRejectedBeforePrivateRead() {
        when(expected.projectId()).thenReturn(UUID.randomUUID());
        assertThatThrownBy(()->reader.compare(access,receipt,expected).block()).hasMessage("CONTROL_RUNTIME_SCOPE_MISMATCH");
        verifyNoInteractions(batches,schemas);
    }
    @Test void missingInputIsUnknownButReadFailureIsNotHidden() {
        when(batches.read(access)).thenReturn(Mono.empty());
        assertThat(reader.compare(access,receipt,expected).block()).isEqualTo(Match.UNKNOWN);
        when(batches.read(access)).thenReturn(Mono.error(new IllegalStateException("denied")));
        assertThatThrownBy(()->reader.compare(access,receipt,expected).block()).hasMessage("denied");
        verifyNoInteractions(schemas);
    }
    @Test void differentCapabilityIsRejected() {
        var batch=mock(PrivateSemanticBatch.class);
        when(batch.access()).thenReturn(mock(PushSemanticBatchAccess.class));
        when(batches.read(access)).thenReturn(Mono.just(batch));
        assertThatThrownBy(()->reader.compare(access,receipt,expected).block()).hasMessage("CONTROL_BATCH_IDENTITY_CHANGED");
        verifyNoInteractions(schemas);
    }
    @Test void unconfirmedConfigurationCannotProduceItsOwnExpectedSchema() {
        var batch=mock(PrivateSemanticBatch.class);
        var input=mock(com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts.ConfigurableEvaluatorTaskInput.class);
        when(batch.access()).thenReturn(access); when(batch.taskInput()).thenReturn(input);
        when(batches.read(access)).thenReturn(Mono.just(batch));
        for(var result:java.util.List.of(Match.UNKNOWN,Match.MISMATCH)) {
            when(expected.compareRuntimeConfiguration(input.runtimeConfiguration())).thenReturn(result);
            assertThat(reader.compare(access,receipt,expected).block()).isEqualTo(result);
        }
        verifyNoInteractions(schemas);
    }
    @Test void confirmedConfigurationRequiresTheExactScopedSchema() {
        var batch=mock(PrivateSemanticBatch.class);
        var input=mock(com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts.ConfigurableEvaluatorTaskInput.class);
        var schema=mock(PushSemanticOutputSchemaRegistry.ScopedOutputSchema.class);
        when(batch.access()).thenReturn(access); when(batch.taskInput()).thenReturn(input);
        when(batches.read(access)).thenReturn(Mono.just(batch));
        when(expected.compareRuntimeConfiguration(input.runtimeConfiguration())).thenReturn(Match.MATCH);
        when(schemas.responseSchema(input)).thenReturn(schema);
        when(schema.schemaDigest()).thenReturn("b".repeat(64));
        assertThat(reader.compare(access,receipt,expected).block()).isEqualTo(Match.MATCH);
        when(schema.schemaDigest()).thenReturn("d".repeat(64));
        assertThat(reader.compare(access,receipt,expected).block()).isEqualTo(Match.MISMATCH);
    }
}
