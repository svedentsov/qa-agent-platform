package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts.*;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts.*;
import com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts.SemanticTaskType;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class PushGoldenExecutionSourceSelectorTest {
    private final Instant now=Instant.parse("2026-09-07T12:00:00Z");
    private final UUID project=UUID.randomUUID(),run=UUID.randomUUID(),batchId=UUID.randomUUID();
    private final PushSemanticBatchAccess access=mock(PushSemanticBatchAccess.class);
    private final PushEvaluatorAttemptExchangeBindingPort.Selection selection=new PushEvaluatorAttemptExchangeBindingPort.Selection(
        project,"TEST_RULE",UUID.randomUUID(),run,UUID.randomUUID(),"selected",UUID.randomUUID(),UUID.randomUUID(),1);
    private final PushEvaluatorAttemptExchangeBindingPort.Binding binding=new PushEvaluatorAttemptExchangeBindingPort.Binding(
        selection,batchId,selection.attemptId(),"CONFIGURABLE_EVALUATOR_EXECUTE","COMPLETED",now.minusSeconds(2),now,2,
        now.plusSeconds(60),PushEvaluatorAttemptExchangeBindingPort.Visibility.AVAILABLE);
    private final PrivateSemanticBatch batch;
    PushGoldenExecutionSourceSelectorTest() {
        var group=EvaluatorRuleGroup.valueOf("STYLE");
        var code=EvaluatorRuleCode.of("TEST_RULE",group);
        var items=List.of("selected","sibling").stream().map(ref -> {
            var content=new SemanticContentItem(ref,"a".repeat(64),ref,"body",List.of("PRIVATE_SIGNAL"));
            return new ConfigurableEvaluatorItem(ref,content.contentHash(),code,content,
                List.of(new EvidenceSpan(SemanticContentField.TITLE,0,ref.length(),ref)));
        }).toList();
        var input=new ConfigurableEvaluatorTaskInput(group,"version-1",items,
            null,
            com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.RuntimeConfiguration.DEFAULT_LLM);
        when(access.projectId()).thenReturn(project); when(access.runId()).thenReturn(run);
        when(access.semanticBatchId()).thenReturn(batchId);
        when(access.taskType()).thenReturn(SemanticTaskType.CONFIGURABLE_EVALUATOR_EXECUTE);
        when(access.retentionDeadline()).thenReturn(now.plusSeconds(60));
        when(access.taskInputFingerprint()).thenReturn(PushSemanticTaskInputFingerprint.digest(input));
        batch=PrivateSemanticBatch.materialize(access,input);
    }
    @Test void selectsOnlyExactMemberAndDoesNotCarrySignalsOrModelOutput() {
        var source=PushGoldenExecutionSourceSelector.select(binding,access,batch,now);
        assertThat(source.title()).isEqualTo("selected");
        assertThat(source.toString()).doesNotContain("selected","body","PRIVATE_SIGNAL");
        assertThat(java.util.Arrays.stream(source.getClass().getRecordComponents()).map(java.lang.reflect.RecordComponent::getName))
            .containsExactly("title","body","campaignContext","insightTitle","insightDescription","sourceContentHash");
    }
    @Test void expiryAndForeignScopeAreRejected() {
        assertThatThrownBy(()->PushGoldenExecutionSourceSelector.select(binding,access,batch,now.plusSeconds(60)))
            .hasMessage("GOLDEN_EXECUTION_SOURCE_UNAVAILABLE");
        when(access.projectId()).thenReturn(UUID.randomUUID());
        assertThatThrownBy(()->PushGoldenExecutionSourceSelector.select(binding,access,batch,now))
            .hasMessage("GOLDEN_EXECUTION_SOURCE_IDENTITY_CONFLICT");
    }
}
