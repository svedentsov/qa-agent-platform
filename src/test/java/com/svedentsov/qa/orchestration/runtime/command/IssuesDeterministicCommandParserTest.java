package com.svedentsov.qa.orchestration.runtime.command;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class IssuesDeterministicCommandParserTest {

    private static final String ISSUE_ID = "a181c3ec-8981-4160-98c1-9ced6f877f3e";
    private static final String PROJECT_ID = "25f2ff16-4aa4-43e3-83fc-a9ed894becdc";
    private final IssuesDeterministicCommandParser parser = new IssuesDeterministicCommandParser();

    @Test
    void parsesExactIssueReadWithoutConfusingDeicticStatusQuestionWithTms() {
        DeterministicCommandExtraction command = parser.parse(
                "Изучи задачу http://localhost:8080/issues/" + ISSUE_ID
                        + ". Назови её ключ и текущий статус, затем кратко объясни расхождение."
        ).orElseThrow();

        assertThat(command.domain()).isEqualTo(DeterministicCommandDomain.ISSUES);
        assertThat(command.intent()).isEqualTo(DeterministicCommandIntent.LIST);
        assertThat(command.targetId()).isEqualTo(ISSUE_ID);
        assertThat(command.metadata()).containsEntry(
                "issueUrl",
                "http://localhost:8080/issues/" + ISSUE_ID
        );
    }

    @Test
    void parsesIssueCreationWithActualAndExpectedResults() {
        String title = "[AE2E-20260726-140726-ACAAF5] Форма принимает количество товара выше допустимого";
        DeterministicCommandExtraction command = parser.parse(
                "Зафиксируй в проекте " + PROJECT_ID + " дефект \"" + title + "\". "
                        + "Фактический результат: значение 38 принимается. "
                        + "Ожидаемый результат: значение 38 отклоняется, потому что по требованию "
                        + "REQ-AE2E-20260726-140726-ACAAF5 допустимо не более 37 единиц. "
                        + "Верни ссылку на созданную задачу."
        ).orElseThrow();

        assertThat(command.intent()).isEqualTo(DeterministicCommandIntent.CREATE);
        assertThat(command.targetId()).isEqualTo(PROJECT_ID);
        assertThat(command.value()).isEqualTo(title);
        assertThat(command.metadata())
                .containsEntry("projectId", PROJECT_ID)
                .containsEntry("title", title)
                .containsEntry("actualResult", "значение 38 принимается")
                .containsEntry(
                        "expectedResult",
                        "значение 38 отклоняется, потому что по требованию "
                                + "REQ-AE2E-20260726-140726-ACAAF5 допустимо не более 37 единиц"
                )
                .containsEntry("type", "BUG");
    }

    @Test
    void parsesAtomicStatusAndCommentMutation() {
        String comment = "Дефект воспроизведён на границе 37/38, начат анализ проверки лимита";
        DeterministicCommandExtraction command = parser.parse(
                "В задаче http://localhost:8080/issues/" + ISSUE_ID
                        + " измени статус на \"В работе\" и добавь комментарий: \""
                        + comment + "\". Другие поля не изменяй."
        ).orElseThrow();

        assertThat(command.intent()).isEqualTo(DeterministicCommandIntent.UPDATE_STATUS);
        assertThat(command.targetId()).isEqualTo(ISSUE_ID);
        assertThat(command.value()).isEqualTo("IN_PROGRESS");
        assertThat(command.metadata())
                .containsEntry("targetStatus", "IN_PROGRESS")
                .containsEntry("comment", comment);
    }

    @Test
    void preservesMalformedIssueSegmentForTypedValidation() {
        DeterministicCommandExtraction command = parser.parse(
                "Изучи задачу http://localhost:8080/issues/not-a-uuid"
        ).orElseThrow();

        assertThat(command.intent()).isEqualTo(DeterministicCommandIntent.LIST);
        assertThat(command.targetId()).isEqualTo("not-a-uuid");
    }

    @Test
    void parsesSupportedDefectJourneyPreviewWithoutInventingAProject() {
        DeterministicCommandExtraction command = parser.parse(
                "Проверь подтверждённый дефект оформления заказа: требование "
                        + "REQ-AE2E-20260726-140726-ACAAF5 разрешает не более 37 единиц, "
                        + "но форма фактически принимает 38. Подготовь воспроизводимые шаги, "
                        + "ожидаемый и фактический результаты, затем после моего подтверждения "
                        + "зафиксируй дефект в Issues."
        ).orElseThrow();

        assertThat(command.intent()).isEqualTo(DeterministicCommandIntent.CREATE);
        assertThat(command.targetType()).isEqualTo("issueDefectJourney");
        assertThat(command.risk()).isEqualTo(DeterministicCommandRisk.LOW);
        assertThat(command.metadata())
                .containsEntry("journey", "CHAT_CONFIRMED_DEFECT")
                .containsEntry("requirementCode", "REQ-AE2E-20260726-140726-ACAAF5")
                .containsEntry("maximumAllowed", "37")
                .containsEntry("actuallyAccepted", "38")
                .doesNotContainKey("projectId");
    }

    @Test
    void parsesNaturalLanguageApprovalForThePendingDefectJourney() {
        DeterministicCommandExtraction command = parser.parse(
                "Подтверждаю. Зафиксируй этот дефект в Issues."
        ).orElseThrow();

        assertThat(command.intent()).isEqualTo(DeterministicCommandIntent.APPROVE);
        assertThat(command.targetType()).isEqualTo("issueDefectJourney");
        assertThat(command.risk()).isEqualTo(DeterministicCommandRisk.MEDIUM);
    }
}
