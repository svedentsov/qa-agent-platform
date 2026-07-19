package com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class QaAssistantChangeSetCaptureApiDtosTest {

    private final ObjectMapper mapper = new ObjectMapper();

    @Test
    void acceptsOnlyReferencesAndIdempotencyKey() throws Exception {
        var request = QaAssistantChangeSetCaptureApiDtos.create(mapper.readTree("""
                {"baseRef":"main","headRef":"HEAD","idempotencyKey":"capture-1"}
                """));

        assertThat(request.baseRef()).isEqualTo("main");
        assertThat(request.headRef()).isEqualTo("HEAD");
    }

    @Test
    void rejectsClientSuppliedAuthorityAndEvidence() throws Exception {
        assertThatThrownBy(() -> QaAssistantChangeSetCaptureApiDtos.create(mapper.readTree("""
                {
                  "baseRef":"main",
                  "headRef":"HEAD",
                  "idempotencyKey":"capture-1",
                  "actor":"admin",
                  "repositoryId":"foreign",
                  "baseCommit":"aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa",
                  "tenantId":"other",
                  "evidenceHash":"bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb"
                }
                """)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("QA_ASSISTANT_CHANGE_SET_CAPTURE_REQUEST_INVALID");
    }
}
