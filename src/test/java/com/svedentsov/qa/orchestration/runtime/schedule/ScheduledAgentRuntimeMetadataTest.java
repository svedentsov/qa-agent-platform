package com.svedentsov.qa.orchestration.runtime.schedule;

import com.svedentsov.qa.schedule.entity.ScheduledJob;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class ScheduledAgentRuntimeMetadataTest {

    @Test
    void normalizesTargetNameFromTargetThenPipeline() {
        ScheduledJob job = new ScheduledJob();
        job.setTargetName("  nightly-agent  ");
        job.setPipelineName("pipeline-fallback");

        assertThat(ScheduledAgentRuntimeMetadata.targetName(job)).isEqualTo("nightly-agent");

        job.setTargetName(" ");
        assertThat(ScheduledAgentRuntimeMetadata.targetName(job)).isEqualTo("pipeline-fallback");

        job.setPipelineName(" ");
        assertThat(ScheduledAgentRuntimeMetadata.targetName(job)).isNull();
        assertThat(ScheduledAgentRuntimeMetadata.targetName(null)).isNull();
    }
}
