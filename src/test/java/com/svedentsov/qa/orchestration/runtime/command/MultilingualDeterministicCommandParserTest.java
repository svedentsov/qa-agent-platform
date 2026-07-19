package com.svedentsov.qa.orchestration.runtime.command;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;

class MultilingualDeterministicCommandParserTest {

    private static final String TEST_CASE_ID = "114830ce-6bb5-43db-811a-01d9cc0c4db0";
    private static final String PROJECT_ID = "798dd840-b2a0-48dc-b2e7-aa141400e1ca";
    private static final String INTEGRATION_ID = "4f8f0c5b-0d1e-4a5e-9bd2-1fb40f4c0c1a";
    private static final String KNOWLEDGE_PAGE_ID = "5f8f0c5b-0d1e-4a5e-9bd2-1fb40f4c0c1a";
    private static final String AGENT_TASK_ID = "6f8f0c5b-0d1e-4a5e-9bd2-1fb40f4c0c1a";

    private final MultilingualDeterministicCommandParser parser = new MultilingualDeterministicCommandParser();

    @Test
    void parsesRussianTmsCreateWithProjectAndFields() {
        Optional<DeterministicCommandExtraction> command = parser.parse(
                "Создай в проекте " + PROJECT_ID
                        + " тест-кейс с названием \"Card payment smoke\". "
                        + "Описание: проверка успешной оплаты. "
                        + "Тип POSITIVE, приоритет MEDIUM, "
                        + "ожидаемый результат \"Order is paid\""
        );

        assertThat(command).isPresent();
        assertThat(command.get().domain()).isEqualTo(DeterministicCommandDomain.TMS);
        assertThat(command.get().intent()).isEqualTo(DeterministicCommandIntent.CREATE);
        assertThat(command.get().targetType()).isEqualTo("testCase");
        assertThat(command.get().targetId()).isEqualTo(PROJECT_ID);
        assertThat(command.get().field()).isEqualTo("title");
        assertThat(command.get().value()).isEqualTo("Card payment smoke");
        assertThat(command.get().risk()).isEqualTo(DeterministicCommandRisk.MEDIUM);
        assertThat(command.get().requiresConfirmation()).isFalse();
        assertThat(command.get().metadata()).containsEntry("projectId", PROJECT_ID);
        assertThat(command.get().metadata()).containsEntry("title", "Card payment smoke");
        assertThat(command.get().metadata()).containsEntry("type", "POSITIVE");
        assertThat(command.get().metadata()).containsEntry("priority", "MEDIUM");
        assertThat(command.get().metadata()).containsEntry("expectedResult", "Order is paid");
    }

    @Test
    void parsesRussianTmsCreateWithNumberedSteps() {
        Optional<DeterministicCommandExtraction> command = parser.parse(
                "Создай в проекте " + PROJECT_ID
                        + " тест-кейс с названием \"Card payment smoke\". "
                        + "Шаг 1 \"Open payment form\", "
                        + "шаг 2 \"Enter valid card\", "
                        + "шаг 3 \"Confirm payment\", "
                        + "ожидаемый результат \"Order is paid\""
        );

        assertThat(command).isPresent();
        assertThat(command.get().intent()).isEqualTo(DeterministicCommandIntent.CREATE);
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> steps = (List<Map<String, Object>>) command.get().metadata().get("steps");
        assertThat(steps).hasSize(3);
        assertThat(steps).extracting(step -> step.get("order")).containsExactly(1, 2, 3);
        assertThat(steps).extracting(step -> step.get("action"))
                .containsExactly("Open payment form", "Enter valid card", "Confirm payment");
    }

    @Test
    void parsesRussianTmsCreateExpectedResultAfterDescriptionWithExpectedWords() {
        Optional<DeterministicCommandExtraction> command = parser.parse(
                "Создай в проекте " + PROJECT_ID
                        + " тест-кейс с названием \"Card payment smoke\". "
                        + "Описание: проверка ожидаемого результата шага. "
                        + "Шаг 1 \"Open payment form\", "
                        + "шаг 2 \"Enter valid card\", "
                        + "ожидаемый результат \"Overall payment passed\""
        );

        assertThat(command).isPresent();
        assertThat(command.get().metadata()).containsEntry("expectedResult", "Overall payment passed");
    }

    @Test
    void parsesRussianNaturalCreateWithoutProjectInsteadOfReadOnlyLookup() {
        Optional<DeterministicCommandExtraction> command = parser.parse(
                "Создай тест-кейс "
                        + "для успешной "
                        + "авторизации "
                        + "пользователя "
                        + "по email и паролю."
        );

        assertThat(command).isPresent();
        assertThat(command.get().intent()).isEqualTo(DeterministicCommandIntent.CREATE);
        assertThat(command.get().targetId()).isBlank();
        assertThat(command.get().value())
                .isEqualTo("Успешной "
                        + "авторизации "
                        + "пользователя "
                        + "по email и паролю");
    }

    @Test
    void parsesRussianNaturalAddAsCreateWithoutReadOnlyFallback() {
        Optional<DeterministicCommandExtraction> command = parser.parse(
                "Добавь негативный "
                        + "тест-кейс для "
                        + "входа с неверным "
                        + "паролем."
        );

        assertThat(command).isPresent();
        assertThat(command.get().intent()).isEqualTo(DeterministicCommandIntent.CREATE);
        assertThat(command.get().targetId()).isBlank();
        assertThat(command.get().value())
                .isEqualTo("Входа с неверным "
                        + "паролем");
    }

    @Test
    void parsesRussianNaturalMakeAsCreateWithoutModelTimeoutPath() {
        Optional<DeterministicCommandExtraction> command = parser.parse(
                "Сделай тест-кейс "
                        + "на максимальную "
                        + "длину имени "
                        + "проекта."
        );

        assertThat(command).isPresent();
        assertThat(command.get().intent()).isEqualTo(DeterministicCommandIntent.CREATE);
        assertThat(command.get().targetId()).isBlank();
        assertThat(command.get().value())
                .isEqualTo("Максимальную "
                        + "длину имени "
                        + "проекта");
    }

    @Test
    void parsesRussianTmsStepUpdateWithSpecificNumber() {
        Optional<DeterministicCommandExtraction> command = parser.parse(
                "Измени шаг 2 тест-кейса "
                        + TEST_CASE_ID + " на \"Enter card and CVV\""
        );

        assertThat(command).isPresent();
        assertThat(command.get().domain()).isEqualTo(DeterministicCommandDomain.TMS);
        assertThat(command.get().intent()).isEqualTo(DeterministicCommandIntent.UPDATE_FIELD);
        assertThat(command.get().targetType()).isEqualTo("testCase");
        assertThat(command.get().targetId()).isEqualTo(TEST_CASE_ID);
        assertThat(command.get().field()).isEqualTo("stepaction");
        assertThat(command.get().value()).isEqualTo("Enter card and CVV");
        assertThat(command.get().metadata()).containsEntry("stepOrder", 2);
    }

    @Test
    void parsesRussianTmsStepExpectedResultUpdateWithSpecificNumber() {
        Optional<DeterministicCommandExtraction> command = parser.parse(
                "Измени ожидаемый результат шага 2 тест-кейса "
                        + TEST_CASE_ID + " на \"Receipt is visible\""
        );

        assertThat(command).isPresent();
        assertThat(command.get().domain()).isEqualTo(DeterministicCommandDomain.TMS);
        assertThat(command.get().intent()).isEqualTo(DeterministicCommandIntent.UPDATE_FIELD);
        assertThat(command.get().targetType()).isEqualTo("testCase");
        assertThat(command.get().targetId()).isEqualTo(TEST_CASE_ID);
        assertThat(command.get().field()).isEqualTo("stepexpectedresult");
        assertThat(command.get().value()).isEqualTo("Receipt is visible");
        assertThat(command.get().metadata()).containsEntry("stepOrder", 2);
    }

    @Test
    void parsesRussianTmsTitleListWithoutSpecificFunctionality() {
        Optional<DeterministicCommandExtraction> command = parser.parse(
                "Приведи 5 названий существующих тест-кейсов"
        );

        assertThat(command).isPresent();
        assertThat(command.get().domain()).isEqualTo(DeterministicCommandDomain.TMS);
        assertThat(command.get().intent()).isEqualTo(DeterministicCommandIntent.LIST);
        assertThat(command.get().targetType()).isEqualTo("testCase");
        assertThat(command.get().targetId()).isBlank();
        assertThat(command.get().field()).isEqualTo("title");
        assertThat(command.get().value()).isBlank();
        assertThat(command.get().risk()).isEqualTo(DeterministicCommandRisk.LOW);
        assertThat(command.get().requiresConfirmation()).isFalse();
        assertThat(command.get().metadata())
                .containsEntry("limit", 5)
                .containsEntry("titlesOnly", true)
                .containsEntry("includeArchived", false);
    }

    @Test
    void parsesRussianTmsTitleListRelatedToFunctionality() {
        Optional<DeterministicCommandExtraction> command = parser.parse(
                "Верни мне все названия всех тестов "
                        + "связанных с функциональностью оплаты банковской картой"
        );

        assertThat(command).isPresent();
        assertThat(command.get().intent()).isEqualTo(DeterministicCommandIntent.LIST);
        assertThat(command.get().value()).isEqualTo("оплаты банковской картой");
        assertThat(command.get().metadata())
                .containsEntry("limit", 100)
                .containsEntry("query", "оплаты банковской картой");
    }

    @Test
    void parsesEnglishTmsTitleListRelatedToFeature() {
        Optional<DeterministicCommandExtraction> command = parser.parse(
                "show 3 existing test case titles related to card refund"
        );

        assertThat(command).isPresent();
        assertThat(command.get().intent()).isEqualTo(DeterministicCommandIntent.LIST);
        assertThat(command.get().value()).isEqualTo("card refund");
        assertThat(command.get().metadata())
                .containsEntry("limit", 3)
                .containsEntry("query", "card refund");
    }

    @Test
    void parsesRussianTmsTitleListForFunctionalityWithoutTitleWord() {
        Optional<DeterministicCommandExtraction> command = parser.parse(
                "Какие тесты есть "
                        + "для оплаты картой?"
        );

        assertThat(command).isPresent();
        assertThat(command.get().intent()).isEqualTo(DeterministicCommandIntent.LIST);
        assertThat(command.get().field()).isEqualTo("title");
        assertThat(command.get().value()).isEqualTo("оплаты картой");
        assertThat(command.get().metadata())
                .containsEntry("limit", 20)
                .containsEntry("query", "оплаты картой");
    }

    @Test
    void parsesRussianTmsTitleSearchAboutTopicWithoutNameWord() {
        Optional<DeterministicCommandExtraction> command = parser.parse(
                "Найди тесты "
                        + "про возврат платежа"
        );

        assertThat(command).isPresent();
        assertThat(command.get().intent()).isEqualTo(DeterministicCommandIntent.LIST);
        assertThat(command.get().field()).isEqualTo("title");
        assertThat(command.get().value()).isEqualTo("возврат платежа");
        assertThat(command.get().metadata())
                .containsEntry("limit", 20)
                .containsEntry("query", "возврат платежа");
    }

    @Test
    void parsesEnglishTmsTitleSearchForTopicWithoutTitleWord() {
        Optional<DeterministicCommandExtraction> command = parser.parse(
                "find tests for card refund"
        );

        assertThat(command).isPresent();
        assertThat(command.get().intent()).isEqualTo(DeterministicCommandIntent.LIST);
        assertThat(command.get().field()).isEqualTo("title");
        assertThat(command.get().value()).isEqualTo("card refund");
        assertThat(command.get().metadata())
                .containsEntry("limit", 20)
                .containsEntry("query", "card refund");
    }

    @Test
    void doesNotTreatProjectPageTabAsListIntent() {
        Optional<DeterministicCommandExtraction> command = parser.parse(
                "тестовый тест-кейсы должны появиться вразделе "
                        + "http://localhost:8080/tms/projects/" + PROJECT_ID + "?tab=list"
        );

        assertThat(command).isEmpty();
    }

    @Test
    void parsesExplicitListAgainstProjectUrlWithoutReadingNumbersFromUrl() {
        Optional<DeterministicCommandExtraction> command = parser.parse(
                "Покажи 5 названий тест-кейсов в проекте "
                        + "http://localhost:8080/tms/projects/" + PROJECT_ID + "?tab=list"
        );

        assertThat(command).isPresent();
        assertThat(command.get().intent()).isEqualTo(DeterministicCommandIntent.LIST);
        assertThat(command.get().targetId()).isEqualTo(PROJECT_ID);
        assertThat(command.get().value()).isBlank();
        assertThat(command.get().metadata())
                .containsEntry("projectId", PROJECT_ID)
                .containsEntry("limit", 5);
    }

    @Test
    void usesDefaultListLimitWhenOnlyProjectUrlContainsNumbers() {
        Optional<DeterministicCommandExtraction> command = parser.parse(
                "Покажи названия тест-кейсов в проекте "
                        + "http://localhost:8080/tms/projects/" + PROJECT_ID + "?tab=list"
        );

        assertThat(command).isPresent();
        assertThat(command.get().targetId()).isEqualTo(PROJECT_ID);
        assertThat(command.get().metadata()).containsEntry("limit", 20);
    }

    @Test
    void ignoresEnglishProjectFillerBeforeProjectUrl() {
        Optional<DeterministicCommandExtraction> command = parser.parse(
                "show test case titles for project "
                        + "http://localhost:8080/tms/projects/" + PROJECT_ID + "?tab=list"
        );

        assertThat(command).isPresent();
        assertThat(command.get().targetId()).isEqualTo(PROJECT_ID);
        assertThat(command.get().value()).isBlank();
        assertThat(command.get().metadata()).containsEntry("limit", 20);
    }

    @Test
    void keepsExternalUrlAsLookupQuery() {
        Optional<DeterministicCommandExtraction> command = parser.parse(
                "Покажи тест-кейсы для https://jira.example/browse/TEST-42"
        );

        assertThat(command).isPresent();
        assertThat(command.get().value()).isEqualTo("https://jira.example/browse/TEST-42");
        assertThat(command.get().metadata())
                .containsEntry("limit", 20)
                .containsEntry("query", "https://jira.example/browse/TEST-42");
    }

    @Test
    void doesNotTreatTopicVersionAsLookupLimit() {
        Optional<DeterministicCommandExtraction> command = parser.parse(
                "Покажи названия тест-кейсов для API v2"
        );

        assertThat(command).isPresent();
        assertThat(command.get().value()).isEqualTo("API v2");
        assertThat(command.get().metadata()).containsEntry("limit", 20);
    }

    @Test
    void parsesRussianPolitePunctuatedLookupLimit() {
        Optional<DeterministicCommandExtraction> command = parser.parse(
                "Покажи, пожалуйста, 5 названий тест-кейсов"
        );

        assertThat(command).isPresent();
        assertThat(command.get().metadata()).containsEntry("limit", 5);
    }

    @Test
    void parsesEnglishPolitePunctuatedLookupLimit() {
        Optional<DeterministicCommandExtraction> command = parser.parse(
                "show me, please, 5 test case titles"
        );

        assertThat(command).isPresent();
        assertThat(command.get().metadata()).containsEntry("limit", 5);
    }

    @Test
    void parsesCreateWithProjectUrl() {
        Optional<DeterministicCommandExtraction> command = parser.parse(
                "Создай тест-кейс с названием \"Card payment smoke\" в проекте "
                        + "http://localhost:8080/tms/projects/" + PROJECT_ID + "?tab=list"
        );

        assertThat(command).isPresent();
        assertThat(command.get().intent()).isEqualTo(DeterministicCommandIntent.CREATE);
        assertThat(command.get().targetId()).isEqualTo(PROJECT_ID);
        assertThat(command.get().metadata()).containsEntry("projectId", PROJECT_ID);
    }

    @Test
    void parsesRussianTmsExpectedResultUpdate() {
        Optional<DeterministicCommandExtraction> command = parser.parse(
                "Измени ожидаемый результат тест-кейса "
                        + TEST_CASE_ID + " на \"JWT валиден\""
        );

        assertThat(command).isPresent();
        assertThat(command.get().domain()).isEqualTo(DeterministicCommandDomain.TMS);
        assertThat(command.get().intent()).isEqualTo(DeterministicCommandIntent.UPDATE_FIELD);
        assertThat(command.get().targetType()).isEqualTo("testCase");
        assertThat(command.get().targetId()).isEqualTo(TEST_CASE_ID);
        assertThat(command.get().field()).isEqualTo("expectedresult");
        assertThat(command.get().value()).isEqualTo("JWT валиден");
        assertThat(command.get().risk()).isEqualTo(DeterministicCommandRisk.LOW);
        assertThat(command.get().requiresConfirmation()).isFalse();
    }

    @Test
    void parsesTmsTitleUpdateFromUrl() {
        Optional<DeterministicCommandExtraction> command = parser.parse(
                "rename /tms/" + TEST_CASE_ID + "/edit title to \"Token valid\""
        );

        assertThat(command).isPresent();
        assertThat(command.get().domain()).isEqualTo(DeterministicCommandDomain.TMS);
        assertThat(command.get().intent()).isEqualTo(DeterministicCommandIntent.UPDATE_FIELD);
        assertThat(command.get().targetType()).isEqualTo("testCase");
        assertThat(command.get().targetId()).isEqualTo(TEST_CASE_ID);
        assertThat(command.get().field()).isEqualTo("title");
        assertThat(command.get().value()).isEqualTo("Token valid");
    }

    @Test
    void parsesTmsCloneFromRussianText() {
        Optional<DeterministicCommandExtraction> command = parser.parse(
                "Склонируй тест " + TEST_CASE_ID
                        + " как \"Копия JWT\""
        );

        assertThat(command).isPresent();
        assertThat(command.get().domain()).isEqualTo(DeterministicCommandDomain.TMS);
        assertThat(command.get().intent()).isEqualTo(DeterministicCommandIntent.CLONE);
        assertThat(command.get().targetType()).isEqualTo("testCase");
        assertThat(command.get().targetId()).isEqualTo(TEST_CASE_ID);
        assertThat(command.get().field()).isEqualTo("newTitle");
        assertThat(command.get().value()).isEqualTo("Копия JWT");
        assertThat(command.get().requiresConfirmation()).isFalse();
    }

    @Test
    void parsesTmsDeleteFromUrlAsDangerousCommand() {
        Optional<DeterministicCommandExtraction> command = parser.parse(
                "delete /tms/" + TEST_CASE_ID + "/edit"
        );

        assertThat(command).isPresent();
        assertThat(command.get().domain()).isEqualTo(DeterministicCommandDomain.TMS);
        assertThat(command.get().intent()).isEqualTo(DeterministicCommandIntent.DELETE);
        assertThat(command.get().targetType()).isEqualTo("testCase");
        assertThat(command.get().targetId()).isEqualTo(TEST_CASE_ID);
        assertThat(command.get().risk()).isEqualTo(DeterministicCommandRisk.DANGEROUS);
        assertThat(command.get().requiresConfirmation()).isTrue();
    }

    @Test
    void parsesRussianTmsArchiveAsHighRiskCommand() {
        Optional<DeterministicCommandExtraction> command = parser.parse(
                "Архивируй тест-кейс " + TEST_CASE_ID
        );

        assertThat(command).isPresent();
        assertThat(command.get().domain()).isEqualTo(DeterministicCommandDomain.TMS);
        assertThat(command.get().intent()).isEqualTo(DeterministicCommandIntent.ARCHIVE);
        assertThat(command.get().targetType()).isEqualTo("testCase");
        assertThat(command.get().targetId()).isEqualTo(TEST_CASE_ID);
        assertThat(command.get().risk()).isEqualTo(DeterministicCommandRisk.HIGH);
        assertThat(command.get().requiresConfirmation()).isTrue();
    }

    @Test
    void parsesRussianScheduleCronUpdate() {
        Optional<DeterministicCommandExtraction> command = parser.parse(
                "Измени крон задачи 42 на */5 * * * *"
        );

        assertThat(command).isPresent();
        assertThat(command.get().domain()).isEqualTo(DeterministicCommandDomain.SCHEDULE);
        assertThat(command.get().intent()).isEqualTo(DeterministicCommandIntent.UPDATE_FIELD);
        assertThat(command.get().targetType()).isEqualTo("scheduledJob");
        assertThat(command.get().targetId()).isEqualTo("42");
        assertThat(command.get().field()).isEqualTo("cronExpression");
        assertThat(command.get().value()).isEqualTo("*/5 * * * *");
        assertThat(command.get().risk()).isEqualTo(DeterministicCommandRisk.HIGH);
        assertThat(command.get().requiresConfirmation()).isTrue();
    }

    @Test
    void parsesEnglishScheduleDisable() {
        Optional<DeterministicCommandExtraction> command = parser.parse("disable scheduled job 42");

        assertThat(command).isPresent();
        assertThat(command.get().intent()).isEqualTo(DeterministicCommandIntent.DISABLE);
        assertThat(command.get().targetId()).isEqualTo("42");
        assertThat(command.get().requiresConfirmation()).isTrue();
    }

    @Test
    void parsesScheduleDeleteFromUrl() {
        Optional<DeterministicCommandExtraction> command = parser.parse("delete /schedule/jobs/42");

        assertThat(command).isPresent();
        assertThat(command.get().intent()).isEqualTo(DeterministicCommandIntent.DELETE);
        assertThat(command.get().targetId()).isEqualTo("42");
        assertThat(command.get().risk()).isEqualTo(DeterministicCommandRisk.DANGEROUS);
    }

    @Test
    void ignoresReadOnlyScheduleQuestion() {
        assertThat(parser.parse("show me scheduled job 42")).isEmpty();
    }

    @Test
    void parsesIntegrationBaseUrlUpdate() {
        Optional<DeterministicCommandExtraction> command = parser.parse(
                "change integration " + INTEGRATION_ID + " base url to https://jira.example.test"
        );

        assertThat(command).isPresent();
        assertThat(command.get().domain()).isEqualTo(DeterministicCommandDomain.INTEGRATION);
        assertThat(command.get().intent()).isEqualTo(DeterministicCommandIntent.UPDATE_FIELD);
        assertThat(command.get().targetType()).isEqualTo("integration");
        assertThat(command.get().targetId()).isEqualTo(INTEGRATION_ID);
        assertThat(command.get().field()).isEqualTo("baseUrl");
        assertThat(command.get().value()).isEqualTo("https://jira.example.test");
        assertThat(command.get().requiresConfirmation()).isTrue();
    }

    @Test
    void parsesRussianIntegrationDelete() {
        Optional<DeterministicCommandExtraction> command = parser.parse(
                "Удали интеграцию " + INTEGRATION_ID
        );

        assertThat(command).isPresent();
        assertThat(command.get().domain()).isEqualTo(DeterministicCommandDomain.INTEGRATION);
        assertThat(command.get().intent()).isEqualTo(DeterministicCommandIntent.DELETE);
        assertThat(command.get().targetId()).isEqualTo(INTEGRATION_ID);
        assertThat(command.get().risk()).isEqualTo(DeterministicCommandRisk.DANGEROUS);
    }

    @Test
    void parsesSystemSettingUpdate() {
        Optional<DeterministicCommandExtraction> command = parser.parse(
                "set setting app.reranking.enabled to false"
        );

        assertThat(command).isPresent();
        assertThat(command.get().domain()).isEqualTo(DeterministicCommandDomain.SETTINGS);
        assertThat(command.get().intent()).isEqualTo(DeterministicCommandIntent.UPDATE_FIELD);
        assertThat(command.get().targetType()).isEqualTo("systemSettings");
        assertThat(command.get().targetId()).isEqualTo("app.reranking.enabled");
        assertThat(command.get().field()).isEqualTo("value");
        assertThat(command.get().value()).isEqualTo("false");
        assertThat(command.get().requiresConfirmation()).isTrue();
    }

    @Test
    void parsesSystemSettingDisable() {
        Optional<DeterministicCommandExtraction> command = parser.parse(
                "disable setting app.reranking.enabled"
        );

        assertThat(command).isPresent();
        assertThat(command.get().domain()).isEqualTo(DeterministicCommandDomain.SETTINGS);
        assertThat(command.get().intent()).isEqualTo(DeterministicCommandIntent.DISABLE);
        assertThat(command.get().targetId()).isEqualTo("app.reranking.enabled");
    }

    @Test
    void parsesKnowledgePageTitleUpdate() {
        Optional<DeterministicCommandExtraction> command = parser.parse(
                "rename knowledge page " + KNOWLEDGE_PAGE_ID + " title to \"Runbook\""
        );

        assertThat(command).isPresent();
        assertThat(command.get().domain()).isEqualTo(DeterministicCommandDomain.KNOWLEDGE_BASE);
        assertThat(command.get().intent()).isEqualTo(DeterministicCommandIntent.UPDATE_FIELD);
        assertThat(command.get().targetType()).isEqualTo("knowledgePage");
        assertThat(command.get().targetId()).isEqualTo(KNOWLEDGE_PAGE_ID);
        assertThat(command.get().field()).isEqualTo("title");
        assertThat(command.get().value()).isEqualTo("Runbook");
    }

    @Test
    void parsesKnowledgePageDeleteFromUrl() {
        Optional<DeterministicCommandExtraction> command = parser.parse(
                "delete /knowledge-base/" + KNOWLEDGE_PAGE_ID
        );

        assertThat(command).isPresent();
        assertThat(command.get().domain()).isEqualTo(DeterministicCommandDomain.KNOWLEDGE_BASE);
        assertThat(command.get().intent()).isEqualTo(DeterministicCommandIntent.DELETE);
        assertThat(command.get().risk()).isEqualTo(DeterministicCommandRisk.DANGEROUS);
    }

    @Test
    void parsesAgentTaskCancelAsStatusUpdate() {
        Optional<DeterministicCommandExtraction> command = parser.parse(
                "cancel agent task " + AGENT_TASK_ID
        );

        assertThat(command).isPresent();
        assertThat(command.get().domain()).isEqualTo(DeterministicCommandDomain.AGENT_TASK_BOARD);
        assertThat(command.get().intent()).isEqualTo(DeterministicCommandIntent.UPDATE_STATUS);
        assertThat(command.get().targetType()).isEqualTo("agentTask");
        assertThat(command.get().targetId()).isEqualTo(AGENT_TASK_ID);
        assertThat(command.get().field()).isEqualTo("status");
        assertThat(command.get().value()).isEqualTo("CANCELLED");
    }

    @Test
    void parsesAgentTaskDeleteFromUrl() {
        Optional<DeterministicCommandExtraction> command = parser.parse(
                "delete /agent-tasks/" + AGENT_TASK_ID
        );

        assertThat(command).isPresent();
        assertThat(command.get().domain()).isEqualTo(DeterministicCommandDomain.AGENT_TASK_BOARD);
        assertThat(command.get().intent()).isEqualTo(DeterministicCommandIntent.DELETE);
        assertThat(command.get().targetId()).isEqualTo(AGENT_TASK_ID);
    }
}
