package com.svedentsov.qa.pushquality.application;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Mono;
import java.util.List;
import java.util.UUID;
import static com.svedentsov.qa.pushquality.application.PushSemanticLlmSettingsPort.Match.*;
import static com.svedentsov.qa.pushquality.application.PushSemanticAttemptSettingsReader.Origin.*;
import static com.svedentsov.qa.pushquality.application.PushSemanticBatchAccess.EvaluationSubjectType.*;
import static com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts.SemanticTaskType.CONFIGURABLE_EVALUATOR_EXECUTE;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class PushEvaluatorControlReferenceReaderTest {
    private final UUID project=UUID.randomUUID(), run=UUID.randomUUID(), batch=UUID.randomUUID(), attempt=UUID.randomUUID();
    private final PushSemanticBatchService batches=mock(PushSemanticBatchService.class);
    private final PushEvaluatorBatchReferenceAttestation comparator=mock(PushEvaluatorBatchReferenceAttestation.class);
    private final PushSemanticBatchAccess access=mock(PushSemanticBatchAccess.class);
    private final PushEvaluatorTestDependencies expected=mock(PushEvaluatorTestDependencies.class);
    private final PushEvaluatorControlReferenceReader reader=new PushEvaluatorControlReferenceReader(batches,comparator);
    private final PushEvaluatorControlSubjectsPort.SubjectAttempt subject=new PushEvaluatorControlSubjectsPort.SubjectAttempt(
        UUID.randomUUID(),1,run,UUID.randomUUID(),UUID.randomUUID(),batch,attempt,"COMPLETED",true,"private-item","TEST_EVALUATOR");

    private PushSemanticAttemptSettingsReader.Result physical(UUID p, UUID r, UUID b, UUID a) {
        return new PushSemanticAttemptSettingsReader.Result(PHYSICAL,
            new PushSemanticLlmSettingsPort.Settings(p,r,b,a,CONFIGURABLE_EVALUATOR_EXECUTE.name(),"model",null,null));
    }

    @BeforeEach void setup() {
        when(expected.projectId()).thenReturn(project);
        when(expected.references()).thenReturn(List.of());
        when(batches.findBatchAccess(project,batch)).thenReturn(Mono.just(access));
        when(access.retentionDeadline()).thenReturn(java.time.Instant.parse("2099-01-01T00:00:00Z"));
        when(access.projectId()).thenReturn(project);
        when(access.runId()).thenReturn(run);
        when(access.semanticBatchId()).thenReturn(batch);
        when(access.evaluationSubjectType()).thenReturn(BATCH_RUN);
        when(access.evaluationSubjectId()).thenReturn(run);
        when(access.taskType()).thenReturn(CONFIGURABLE_EVALUATOR_EXECUTE);
        when(comparator.compare(access,"private-item","TEST_EVALUATOR",List.of())).thenReturn(Mono.just(MATCH));
    }

    @Test void exactPhysicalSubjectUsesAuthorizedCapabilityAndComparator() {
        assertThat(reader.read(subject,physical(project,run,batch,attempt),expected).block()).isEqualTo(MATCH);
        verify(comparator).compare(access,"private-item","TEST_EVALUATOR",List.of());
    }

    @Test void comparatorMismatchIsPreserved() {
        when(comparator.compare(any(),any(),any(),any())).thenReturn(Mono.just(MISMATCH));
        assertThat(reader.read(subject,physical(project,run,batch,attempt),expected).block()).isEqualTo(MISMATCH);
    }

    @Test void missingCacheSourceCannotBeAttestedUsingTargetInput() {
        UUID sourceBatch=UUID.randomUUID();
        when(batches.findBatchAccess(project,sourceBatch)).thenReturn(Mono.empty());
        var cached=new PushSemanticAttemptSettingsReader.Result(CACHE_SOURCE,physical(project,run,sourceBatch,UUID.randomUUID()).physical());
        assertThat(reader.read(subject,cached,expected).block()).isEqualTo(UNKNOWN);
        verifyNoInteractions(comparator);
    }

    @Test void missingHistoricalReferenceDoesNotReadPrivateInput() {
        var old=new PushEvaluatorControlSubjectsPort.SubjectAttempt(subject.itemId(),1,run,subject.rowId(),
            subject.rowEvaluationId(),batch,attempt,"COMPLETED",true);
        assertThat(reader.read(old,physical(project,run,batch,attempt),expected).block()).isEqualTo(UNKNOWN);
        verifyNoInteractions(batches,comparator);
    }

    @Test void allPhysicalIdentityDimensionsAreRequired() {
        for (var value:List.of(physical(UUID.randomUUID(),run,batch,attempt),physical(project,UUID.randomUUID(),batch,attempt),
            physical(project,run,UUID.randomUUID(),attempt),physical(project,run,batch,UUID.randomUUID()))) {
            assertThatThrownBy(()->reader.read(subject,value,expected).block()).hasMessage("CONTROL_REFERENCE_EXECUTION_SCOPE_MISMATCH");
        }
        verifyNoInteractions(batches,comparator);
    }

    @Test void foreignBatchCapabilityCannotReachPrivateComparator() {
        when(access.projectId()).thenReturn(UUID.randomUUID());
        assertThatThrownBy(()->reader.read(subject,physical(project,run,batch,attempt),expected).block())
            .hasMessage("CONTROL_REFERENCE_BATCH_SCOPE_MISMATCH");
        verifyNoInteractions(comparator);
    }

    @Test void rowRevisionCannotReplaceInitialBatchControl() {
        when(access.evaluationSubjectType()).thenReturn(ROW_REVISION);
        when(access.evaluationSubjectId()).thenReturn(subject.rowEvaluationId());
        assertThatThrownBy(()->reader.read(subject,physical(project,run,batch,attempt),expected).block())
            .hasMessage("CONTROL_REFERENCE_BATCH_SCOPE_MISMATCH");
        verifyNoInteractions(comparator);
    }

    @Test void absentCapabilityIsUnknownButIntegrityFailurePropagates() {
        when(batches.findBatchAccess(project,batch)).thenReturn(Mono.empty());
        assertThat(reader.read(subject,physical(project,run,batch,attempt),expected).block()).isEqualTo(UNKNOWN);
        var failure=new IllegalStateException("integrity failure");
        when(batches.findBatchAccess(project,batch)).thenReturn(Mono.error(failure));
        assertThatThrownBy(()->reader.read(subject,physical(project,run,batch,attempt),expected).block()).isSameAs(failure);
        verifyNoInteractions(comparator);
    }

    @Test void expiredPrivateInputIsUnknownWithoutDecryptingIt() {
        when(access.retentionDeadline()).thenReturn(java.time.Instant.EPOCH);
        assertThat(reader.read(subject,physical(project,run,batch,attempt),expected).block()).isEqualTo(UNKNOWN);
        verifyNoInteractions(comparator);
    }

    @Test void cacheReadsOriginalPrivateBatchOnlyAfterExactInputIdentity() {
        UUID sourceBatch=UUID.randomUUID(), sourceRun=UUID.randomUUID();
        var source=mock(PushSemanticBatchAccess.class);
        when(batches.findBatchAccess(project,sourceBatch)).thenReturn(Mono.just(source));
        when(source.projectId()).thenReturn(project);
        when(source.runId()).thenReturn(sourceRun);
        when(source.semanticBatchId()).thenReturn(sourceBatch);
        when(source.taskType()).thenReturn(CONFIGURABLE_EVALUATOR_EXECUTE);
        when(source.retentionDeadline()).thenReturn(java.time.Instant.parse("2099-01-01T00:00:00Z"));
        when(source.taskInputFingerprint()).thenReturn("a".repeat(64));
        when(access.taskInputFingerprint()).thenReturn("a".repeat(64));
        when(comparator.compare(source,"private-item","TEST_EVALUATOR",List.of())).thenReturn(Mono.just(MATCH));
        var cached=new PushSemanticAttemptSettingsReader.Result(CACHE_SOURCE,physical(project,sourceRun,sourceBatch,UUID.randomUUID()).physical());
        assertThat(reader.read(subject,cached,expected).block()).isEqualTo(MATCH);
        verify(comparator).compare(source,"private-item","TEST_EVALUATOR",List.of());
        verify(comparator,never()).compare(eq(access),any(),any(),any());
    }

    @Test void differentOrMissingCacheInputFingerprintNeverReadsPrivateContent() {
        UUID sourceBatch=UUID.randomUUID();
        var source=mock(PushSemanticBatchAccess.class);
        when(batches.findBatchAccess(project,sourceBatch)).thenReturn(Mono.just(source));
        when(source.projectId()).thenReturn(project);
        when(source.runId()).thenReturn(run);
        when(source.semanticBatchId()).thenReturn(sourceBatch);
        when(source.taskType()).thenReturn(CONFIGURABLE_EVALUATOR_EXECUTE);
        when(access.taskInputFingerprint()).thenReturn("a".repeat(64));
        var cached=new PushSemanticAttemptSettingsReader.Result(CACHE_SOURCE,physical(project,run,sourceBatch,UUID.randomUUID()).physical());
        assertThat(reader.read(subject,cached,expected).block()).isEqualTo(UNKNOWN);
        when(source.taskInputFingerprint()).thenReturn("b".repeat(64));
        assertThat(reader.read(subject,cached,expected).block()).isEqualTo(MISMATCH);
        verifyNoInteractions(comparator);
    }

    @Test void foreignCacheSourceCapabilityIsRejected() {
        UUID sourceBatch=UUID.randomUUID();
        var source=mock(PushSemanticBatchAccess.class);
        when(batches.findBatchAccess(project,sourceBatch)).thenReturn(Mono.just(source));
        when(source.projectId()).thenReturn(UUID.randomUUID());
        var cached=new PushSemanticAttemptSettingsReader.Result(CACHE_SOURCE,physical(project,run,sourceBatch,UUID.randomUUID()).physical());
        assertThatThrownBy(()->reader.read(subject,cached,expected).block()).hasMessage("CONTROL_REFERENCE_CACHE_SCOPE_MISMATCH");
        verifyNoInteractions(comparator);
    }
}
