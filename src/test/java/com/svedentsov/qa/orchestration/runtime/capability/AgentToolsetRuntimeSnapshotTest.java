package com.svedentsov.qa.orchestration.runtime.capability;

import com.svedentsov.qa.orchestration.runtime.CapabilityProfile;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AgentToolsetRuntimeSnapshotTest {

    @Test
    void traceSummaryExposesModeScopedEvidenceContract() {
        AgentToolsetRuntimeSnapshot snapshot = new AgentToolsetRuntimeSnapshot(
                12,
                CapabilityProfile.AGENT,
                Instant.parse("2026-07-04T07:33:00Z"),
                "universal",
                "AGENT",
                "TMS_WORKER",
                "mode_fp",
                "USER_REQUEST",
                "session-1",
                60,
                "scope_hash",
                List.of("runtime-core"),
                3,
                1
        );

        Map<String, Object> summary = snapshot.traceSummary();

        assertThat(summary)
                .containsEntry("runtimeModeId", "TMS_WORKER")
                .containsEntry("runtimeModeFingerprint", "mode_fp")
                .containsEntry("runtimeModeSelectedBy", "USER_REQUEST")
                .containsEntry("selectedBy", "USER_REQUEST")
                .containsEntry("scopeHash", "scope_hash");
        assertThatThrownBy(() -> summary.put("later", "mutation"))
                .isInstanceOf(UnsupportedOperationException.class);
    }
}
