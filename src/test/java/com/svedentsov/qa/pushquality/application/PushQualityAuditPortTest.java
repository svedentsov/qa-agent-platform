package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.application.PushQualityAuditPort.Worker;
import com.svedentsov.qa.pushquality.application.PushQualityAuditPort.RowEvaluationWorker;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PushQualityAuditPortTest {

    @Test
    void workerAcceptsCanonicalAuditSubjectCharacters() {
        assertThat(new Worker(" auth0|user-42 ").humanInitiatorId())
                .isEqualTo("auth0|user-42");
    }

    @Test
    void workerRejectsControlCharactersAndOverlongSubjects() {
        assertThatThrownBy(() -> new Worker("human\r\nforged"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new Worker("a".repeat(201)))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void rowEvaluationWorkerUsesTheSameBoundedTrustedSubjectContract() {
        assertThat(new RowEvaluationWorker(
                " auth0|row-operator "
        ).humanInitiatorId()).isEqualTo("auth0|row-operator");
        assertThatThrownBy(() -> new RowEvaluationWorker(
                "row-operator\nforged"
        )).isInstanceOf(IllegalArgumentException.class);
    }
}
