package com.svedentsov.qa.orchestration.runtime.postrun;

import java.util.UUID;

/**
 * Хранит компактный набор данных Post Run Review Request, передаваемый внутри контура post-run анализа agent runtime.
 */
public record PostRunReviewRequest(
        UUID trajectoryId,
        UUID sourceTaskId,
        String tenantId,
        String projectId,
        String workspaceId,
        String sessionId,
        String runtimeModeId,
        String runtimeModeFingerprint,
        String source,
        boolean force
) {
}
