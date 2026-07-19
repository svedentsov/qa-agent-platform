package com.svedentsov.qa.orchestration.runtime;

/**
 * Типизированный итог одного запуска agent runtime.
 *
 * <p>Статус отделяет факт завершения потока от успешного выполнения пользовательской
 * задачи. Наличие непустого текста не превращает timeout, controlled stop или
 * исчерпание бюджета в успешный результат.</p>
 */
public enum AgentRuntimeStatus {
    COMPLETED(true, true),
    PENDING_APPROVAL(false, false),
    CONTROLLED_STOP(false, true),
    PROVIDER_ERROR(false, true),
    BUDGET_EXHAUSTED(false, true),
    TIMEOUT(false, true),
    CANCELLED(false, true),
    INCOMPLETE(false, true),
    FAILED(false, true);

    private final boolean successful;
    private final boolean terminal;

    AgentRuntimeStatus(boolean successful, boolean terminal) {
        this.successful = successful;
        this.terminal = terminal;
    }

    public boolean successful() {
        return successful;
    }

    public boolean terminal() {
        return terminal;
    }
}
