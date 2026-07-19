package com.svedentsov.qa.orchestration.runtime;

import com.svedentsov.qa.orchestration.runtime.source.SourceFailureCode;
import com.svedentsov.qa.orchestration.runtime.source.SourceResolutionException;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AgentRuntimeRagFailureDetailsTest {

    @Test
    void exportsMissingQueryDetails() {
        Map<String, Object> details = AgentRuntimeRagFailureDetails.missingQuery().toMap();

        assertThat(details)
                .containsEntry("decisionType", "CALL_RAG")
                .doesNotContainKey("errorType");
        assertThatThrownBy(() -> details.put("later", "mutation"))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void exportsExecutionErrorType() {
        Map<String, Object> details = AgentRuntimeRagFailureDetails
                .executionError(new IllegalStateException("boom"))
                .toMap();

        assertThat(details)
                .containsEntry("errorType", IllegalStateException.class.getSimpleName())
                .doesNotContainKey("decisionType");
    }

    @Test
    void sourceFailurePublishesOnlyMaskedPublicCodeAndRetryability() {
        SourceResolutionException forbidden = new SourceResolutionException(
                SourceFailureCode.SOURCE_FORBIDDEN,
                java.util.UUID.randomUUID()
        );

        Map<String, Object> details = AgentRuntimeRagFailureDetails.executionError(forbidden).toMap();

        assertThat(details)
                .containsEntry("decisionType", "CALL_RAG")
                .containsEntry("failureCode", "SOURCE_NOT_FOUND")
                .containsEntry("retryable", false)
                .doesNotContainKey("sourceId");
        assertThat(details.toString()).doesNotContain("SOURCE_FORBIDDEN");
    }
}
