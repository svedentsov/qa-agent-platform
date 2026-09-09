package com.svedentsov.qa.pushquality.domain;

import org.junit.jupiter.api.Test;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import static com.svedentsov.qa.pushquality.domain.PushEvaluatorExecutionContracts.*;
import static org.assertj.core.api.Assertions.*;

class PushExecutionAttemptLineageContractsTest {
    private final UUID version = UUID.randomUUID();
    private final ExecutionAttemptSubject subject = new ExecutionAttemptSubject(UUID.randomUUID(), UUID.randomUUID(),
        2, "CHECK_A", version, "opaque-item:2", "EXPIRED");

    @Test void explicitRecordedSubjectsNeedAnHonestResultState() {
        assertThat(lineage("RUNNING", "SUBJECTS_RECORDED", "RESULT_PENDING", List.of(subject), null).subjects()).containsExactly(subject);
        assertThat(lineage("FAILED", "SUBJECTS_RECORDED", "RESULT_NOT_PRODUCED", List.of(subject), null).stageResultId()).isNull();
        assertThat(lineage("COMPLETED", "RESULTS_RECORDED", null, List.of(subject), UUID.randomUUID()).unavailableReason()).isNull();
        assertThatThrownBy(() -> lineage("FAILED", "SUBJECTS_RECORDED", "RESULT_PENDING", List.of(subject), null)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> lineage("RUNNING", "SUBJECTS_RECORDED", "RESULT_NOT_PRODUCED", List.of(subject), null)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> lineage("COMPLETED", "RESULTS_RECORDED", null, List.of(subject), null)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test void noLegacyOrDuplicateOrForeignMembershipCanClaimExactResults() {
        assertThatThrownBy(() -> lineage("COMPLETED", "RESULTS_RECORDED", null, List.of(), UUID.randomUUID())).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> lineage("COMPLETED", "UNAVAILABLE", "ROW_RESULT_MEMBERS_NOT_PERSISTED", List.of(subject), null)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> lineage("COMPLETED", "RESULTS_RECORDED", null, List.of(subject,subject), UUID.randomUUID())).isInstanceOf(IllegalArgumentException.class);
        var other = new ExecutionAttemptSubject(subject.rowEvaluationId(),subject.rowId(),2,"CHECK_B",UUID.randomUUID(),"other","AVAILABLE");
        assertThatThrownBy(() -> lineage("COMPLETED", "RESULTS_RECORDED", null, List.of(subject,other), UUID.randomUUID())).isInstanceOf(IllegalArgumentException.class);
    }

    private ExecutionAttemptLineage lineage(String status,String state,String reason,List<ExecutionAttemptSubject> subjects,UUID result) {
        return new ExecutionAttemptLineage(UUID.randomUUID(),status,"CONFIGURABLE_EVALUATOR_EXECUTE",Instant.now(),null,
            List.of(new ExecutionAttemptMember(version)),state,reason,subjects,result);
    }
}
