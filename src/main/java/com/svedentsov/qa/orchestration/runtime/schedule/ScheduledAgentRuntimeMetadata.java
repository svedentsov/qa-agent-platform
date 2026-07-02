package com.svedentsov.qa.orchestration.runtime.schedule;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeRequestInputValues;
import com.svedentsov.qa.schedule.entity.ScheduledJob;

/**
 * Нормализует метаданные планового запуска агентской среды.
 */
final class ScheduledAgentRuntimeMetadata {

    private ScheduledAgentRuntimeMetadata() {
    }

    static String targetName(ScheduledJob job) {
        if (job == null) {
            return null;
        }
        return AgentRuntimeRequestInputValues.firstNonBlankOrNull(job.getTargetName(), job.getPipelineName());
    }
}
