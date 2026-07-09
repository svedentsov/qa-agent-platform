package com.svedentsov.qa.orchestration.runtime.mode;

/**
 * Источник выбора эффективного режима агентской среды для текущего хода.
 *
 * <p>Значение используется в трассе и диагностике, чтобы отличать пользовательский выбор
 * от системного назначения режима. Это важно для безопасности: UI может запросить режим,
 * но окончательное решение всегда принимает серверный resolver.</p>
 */
public enum AgentRuntimeModeSelectionSource {
    TASK_BOARD_ASSIGNMENT,
    WEBHOOK_SOURCE,
    TRUSTED_BACKEND_SOURCE,
    USER_REQUEST,
    CAPABILITY_PROFILE,
    INTERACTION_MODE_FALLBACK,
    FEATURE_FLAG_DISABLED,
    SYSTEM_DEFAULT
}
