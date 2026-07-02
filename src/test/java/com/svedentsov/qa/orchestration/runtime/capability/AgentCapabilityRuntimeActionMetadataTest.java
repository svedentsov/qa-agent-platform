package com.svedentsov.qa.orchestration.runtime.capability;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeRedactor;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AgentCapabilityRuntimeActionMetadataTest {

    @Test
    void exportsRuntimeCoreMetadataContract() {
        assertThat(AgentCapabilityRuntimeActionMetadata.runtimeCore().toMap())
                .containsOnlyKeys("source")
                .containsEntry("source", "runtime-core");
    }

    @Test
    void exportsTaskBoardWorkerMetadataContract() {
        assertThat(AgentCapabilityRuntimeActionMetadata.taskBoardWorker().toMap())
                .containsEntry("source", "task-board-worker")
                .containsEntry("workerOnly", true)
                .containsEntry("hiddenFromNormalChat", true)
                .containsEntry("requiresClaimedWorkerLease", true);
    }

    @Test
    void redactsRuntimeActionSourceBeforeExportingMetadata() {
        String secret = "TOKEN_SECRET_RUNTIME_ACTION_METADATA_20260630";

        assertThat(new AgentCapabilityRuntimeActionMetadata("runtime token=" + secret, false, false, false)
                .toMap()
                .toString())
                .doesNotContain(secret)
                .contains(AgentRuntimeRedactor.REDACTED);
    }

    @Test
    void exportsImmutableMetadataMap() {
        assertThatThrownBy(() -> AgentCapabilityRuntimeActionMetadata.runtimeCore().toMap().put("later", "mutation"))
                .isInstanceOf(UnsupportedOperationException.class);
    }
}
