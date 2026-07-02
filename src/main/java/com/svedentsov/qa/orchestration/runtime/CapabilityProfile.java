package com.svedentsov.qa.orchestration.runtime;

import com.svedentsov.qa.orchestration.dto.InteractionMode;
import com.svedentsov.qa.orchestration.dto.UniversalRequest;

/**
 * Профиль возможностей, который ограничивает набор видимых возможностей для агентской среды.
 */
public enum CapabilityProfile {
    CHAT,
    AGENT,
    TMS,
    CI_CD,
    ADMIN,
    TASK_WORKER,
    WEBHOOK_SAFE;

    public static CapabilityProfile from(UniversalRequest request) {
        if (request == null || request.mode() == null) {
            return CHAT;
        }
        return request.mode() == InteractionMode.AGENT ? AGENT : CHAT;
    }
}
