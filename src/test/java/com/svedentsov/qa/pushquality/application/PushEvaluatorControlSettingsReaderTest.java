package com.svedentsov.qa.pushquality.application;

import org.junit.jupiter.api.Test;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import java.util.UUID;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static com.svedentsov.qa.pushquality.application.PushSemanticLlmSettingsPort.Match.*;

class PushEvaluatorControlSettingsReaderTest {
    private final UUID project=UUID.randomUUID(), test=UUID.randomUUID(), version=UUID.randomUUID(), run=UUID.randomUUID(),
        batch=UUID.randomUUID(), attempt=UUID.randomUUID(), item=UUID.randomUUID(), row=UUID.randomUUID(), evaluation=UUID.randomUUID();
    private final PushEvaluatorControlSubjectsPort subjects=mock(PushEvaluatorControlSubjectsPort.class);
    private final PushSemanticAttemptSettingsReader settings=mock(PushSemanticAttemptSettingsReader.class);
    private final PushEvaluatorTestDependencies expected=mock(PushEvaluatorTestDependencies.class);
    private final PushEvaluatorControlReferenceReader references=mock(PushEvaluatorControlReferenceReader.class);
    private final PushEvaluatorControlBatchVersionsReader versions=mock(PushEvaluatorControlBatchVersionsReader.class);
    private final PushEvaluatorControlSettingsReader reader=new PushEvaluatorControlSettingsReader(subjects,settings,references,versions);

    @org.junit.jupiter.api.BeforeEach void referenceDefaults() {
        when(references.read(any(),any(),any())).thenReturn(Mono.just(UNKNOWN));
        when(versions.read(any(),any())).thenReturn(Mono.just(UNKNOWN));
    }

    private void rows(PushEvaluatorControlSubjectsPort.SubjectAttempt... rows) {
        when(expected.projectId()).thenReturn(project);
        when(expected.evaluatorVersionId()).thenReturn(version);
        when(subjects.subjects(project,test,version)).thenReturn(Flux.just(rows));
    }
    private PushEvaluatorControlSubjectsPort.SubjectAttempt subject(UUID itemId, int ordinal, UUID attemptId) {
        return new PushEvaluatorControlSubjectsPort.SubjectAttempt(itemId,ordinal,run,
            itemId.equals(item)?row:itemId, itemId.equals(item)?evaluation:itemId,
            attemptId==null?null:batch,attemptId,"COMPLETED");
    }
    private void match(UUID id, PushSemanticLlmSettingsPort.Match match) {
        var result=mock(PushSemanticAttemptSettingsReader.Result.class);
        when(result.compare(expected)).thenReturn(match);
        when(settings.read(project,run,batch,id)).thenReturn(Mono.just(result));
    }

    @Test void sharedAttemptIsReadOnceForSeveralItems() {
        rows(subject(item,1,attempt),subject(UUID.randomUUID(),2,attempt));
        match(attempt,MATCH);
        assertThat(reader.read(test,expected).block()).isEqualTo(new PushEvaluatorControlSettingsReader.Observation(2,1,false,MATCH));
        verify(settings,times(1)).read(project,run,batch,attempt);
    }

    @Test void everySharedItemGetsItsOwnReferenceComparison() {
        var first=subject(item,1,attempt);
        var second=subject(UUID.randomUUID(),2,attempt);
        rows(first,second); match(attempt,MATCH);
        when(references.read(eq(first),any(),eq(expected))).thenReturn(Mono.just(MATCH));
        when(references.read(eq(second),any(),eq(expected))).thenReturn(Mono.just(MISMATCH));
        assertThat(reader.read(test,expected).block().referencesMatch()).isEqualTo(MISMATCH);
        verify(settings,times(1)).read(project,run,batch,attempt);
        verify(references).read(eq(first),any(),eq(expected));
        verify(references).read(eq(second),any(),eq(expected));
    }

    @Test void conflictingItemRefsFailBeforePrivateRead() {
        var first=new PushEvaluatorControlSubjectsPort.SubjectAttempt(item,1,run,row,evaluation,batch,attempt,"COMPLETED",true,"one","TEST");
        var second=new PushEvaluatorControlSubjectsPort.SubjectAttempt(item,1,run,row,evaluation,batch,attempt,"COMPLETED",true,"two","TEST");
        rows(first,second);
        assertThatThrownBy(()->reader.read(test,expected).block()).hasMessage("CONTROL_SUBJECT_LINEAGE_CONFLICT");
        verifyNoInteractions(settings,references);
    }
    @Test void emptyControlCannotVacuouslyMatch() {
        rows();
        assertThat(reader.read(test,expected).block()).isEqualTo(new PushEvaluatorControlSettingsReader.Observation(0,0,true,UNKNOWN));
        verifyNoInteractions(settings);
    }
    @Test void uncoveredItemMakesOtherwiseMatchingSettingsUnknown() {
        rows(subject(item,1,attempt),subject(UUID.randomUUID(),2,null));
        match(attempt,MATCH);
        assertThat(reader.read(test,expected).block()).isEqualTo(new PushEvaluatorControlSettingsReader.Observation(2,1,true,UNKNOWN));
    }
    @Test void knownMismatchWinsOverMissingEvidence() {
        rows(subject(item,1,attempt),subject(UUID.randomUUID(),2,null));
        match(attempt,MISMATCH);
        assertThat(reader.read(test,expected).block().settingsMatch()).isEqualTo(MISMATCH);
    }
    @Test void missingHistoricalSettingsAreNotDefaulted() {
        rows(subject(item,1,attempt));
        match(attempt,UNKNOWN);
        assertThat(reader.read(test,expected).block().settingsMatch()).isEqualTo(UNKNOWN);
    }
    @Test void retriesAreDistinctAttemptsNotExtraItems() {
        UUID retry=UUID.randomUUID();
        rows(subject(item,1,attempt),subject(item,1,retry));
        match(attempt,MATCH); match(retry,MISMATCH);
        assertThat(reader.read(test,expected).block()).isEqualTo(new PushEvaluatorControlSettingsReader.Observation(1,2,false,MISMATCH));
    }

    private PushEvaluatorControlSubjectsPort.SubjectAttempt completed(UUID attemptId) {
        return new PushEvaluatorControlSubjectsPort.SubjectAttempt(item,1,run,row,evaluation,
            attemptId == null ? null : batch,attemptId,"COMPLETED",true);
    }

    @Test void completedResultIsCountedOnceAcrossRetries() {
        UUID retry=UUID.randomUUID();
        rows(completed(attempt),completed(retry));
        match(attempt,MATCH); match(retry,MATCH);
        assertThat(reader.read(test,expected).block()).isEqualTo(
            new PushEvaluatorControlSettingsReader.Observation(1,2,false,MATCH,1));
    }

    @Test void completedResultDoesNotInventMissingSettings() {
        rows(completed(null));
        assertThat(reader.read(test,expected).block()).isEqualTo(
            new PushEvaluatorControlSettingsReader.Observation(1,0,true,UNKNOWN,1));
        verifyNoInteractions(settings);
    }

    @Test void contradictoryCompletionForOneItemIsRejected() {
        rows(completed(attempt),subject(item,1,attempt));
        assertConflict();
    }
    @Test void conflictingItemIdentityIsRejectedBeforeSettingsReads() {
        rows(subject(item,1,attempt),subject(item,2,attempt));
        assertThatThrownBy(() -> reader.read(test,expected).block()).hasMessage("CONTROL_SUBJECT_LINEAGE_CONFLICT");
        verifyNoInteractions(settings);
    }
    @Test void conflictingAttemptScopeIsRejected() {
        rows(subject(item,1,attempt),new PushEvaluatorControlSubjectsPort.SubjectAttempt(UUID.randomUUID(),2,run,
            UUID.randomUUID(),UUID.randomUUID(),UUID.randomUUID(),attempt,"COMPLETED"));
        assertThatThrownBy(() -> reader.read(test,expected).block()).hasMessage("CONTROL_SUBJECT_LINEAGE_CONFLICT");
    }
    @Test void readerErrorsRemainErrors() {
        rows(subject(item,1,attempt));
        var failure=new IllegalStateException("storage failure");
        when(settings.read(project,run,batch,attempt)).thenReturn(Mono.error(failure));
        assertThatThrownBy(() -> reader.read(test,expected).block()).isSameAs(failure);
    }

    @Test void oneSourceRowCannotInflateObservedItemCount() {
        rows(subject(item,1,attempt),new PushEvaluatorControlSubjectsPort.SubjectAttempt(UUID.randomUUID(),2,
            run,row,UUID.randomUUID(),batch,attempt,"COMPLETED"));
        assertConflict();
    }

    @Test void oneEvaluationCannotInflateObservedItemCount() {
        rows(subject(item,1,attempt),new PushEvaluatorControlSubjectsPort.SubjectAttempt(UUID.randomUUID(),2,
            run,UUID.randomUUID(),evaluation,batch,attempt,"COMPLETED"));
        assertConflict();
    }

    @Test void differentOperationalRunsCannotBeCombinedIntoOneControl() {
        rows(subject(item,1,attempt),new PushEvaluatorControlSubjectsPort.SubjectAttempt(UUID.randomUUID(),2,
            UUID.randomUUID(),UUID.randomUUID(),UUID.randomUUID(),UUID.randomUUID(),UUID.randomUUID(),"COMPLETED"));
        assertConflict();
    }

    private void assertConflict() {
        assertThatThrownBy(() -> reader.read(test,expected).block()).hasMessage("CONTROL_SUBJECT_LINEAGE_CONFLICT");
        verifyNoInteractions(settings);
    }

    @Test void onePrivateBatchItemCannotInflateControlCoverageAcrossDistinctRows() {
        var first=new PushEvaluatorControlSubjectsPort.SubjectAttempt(item,1,run,row,evaluation,batch,attempt,"COMPLETED",true,"shared-item","TEST");
        var second=new PushEvaluatorControlSubjectsPort.SubjectAttempt(UUID.randomUUID(),2,run,UUID.randomUUID(),UUID.randomUUID(),
            batch,UUID.randomUUID(),"COMPLETED",true,"shared-item","TEST");
        rows(first,second);
        assertConflict();
        verifyNoInteractions(references,versions);
    }

    @Test void samePrivateItemAcrossRetriesBelongsToOneControlItem() {
        UUID retry=UUID.randomUUID();
        rows(new PushEvaluatorControlSubjectsPort.SubjectAttempt(item,1,run,row,evaluation,batch,attempt,"COMPLETED",true,"shared-item","TEST"),
            new PushEvaluatorControlSubjectsPort.SubjectAttempt(item,1,run,row,evaluation,batch,retry,"COMPLETED",true,"shared-item","TEST"));
        match(attempt,MATCH);match(retry,MATCH);
        assertThat(reader.read(test,expected).block().observedItems()).isEqualTo(1);
    }
}
