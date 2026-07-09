package com.svedentsov.qa.orchestration.runtime.workspace;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class AgentTaskWorkspaceServiceTest {

    @Test
    void taskTitleFitsDatabaseLimitForLongChatPrompt() {
        String longPrompt = "Проверь сервис оплаты на GDPR/CCPA и безопасность зависимостей: "
                + "проверь privacy/PII, гео-правовые риски, совместимость DTO-контрактов, "
                + "SCA/DAST, security-логи и собери итоговый compliance audit report. "
                + "Сначала покажи маршрут агентов и ничего не применяй без проверки. "
                + "контроль ".repeat(40);

        String title = AgentTaskWorkspaceService.taskTitle(longPrompt, "fallback");

        assertThat(title).hasSizeLessThanOrEqualTo(AgentTaskWorkspaceService.TASK_TITLE_MAX_LENGTH);
        assertThat(title).startsWith("Проверь сервис оплаты");
        assertThat(title).endsWith("...");
    }

    @Test
    void taskTitleUsesFallbackWhenPromptIsBlank() {
        String title = AgentTaskWorkspaceService.taskTitle("   ", "Агентская задача 12345678");

        assertThat(title).isEqualTo("Агентская задача 12345678");
    }
}
