package com.svedentsov.qa.orchestration.runtime.workspace;

import com.svedentsov.qa.orchestration.runtime.workspace.route.WorkspaceJourney;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

class AgentRuntimeIntentClassifierTest {

    private final AgentRuntimeIntentClassifier classifier = new AgentRuntimeIntentClassifier();

    @ParameterizedTest(name = "{0}")
    @MethodSource("routedRequests")
    void classifiesSupportedRoutedRequests(
        String name,
        String message,
        AgentRuntimeTaskDomain domain,
        String risk,
        String routeKey,
        WorkspaceJourney journey
    ) {
        AgentRuntimeIntentClassification result = classifier.classify(message);

        assertThat(result.intentType()).isEqualTo(AgentRuntimeIntentType.ROUTE_REQUIRED);
        assertThat(result.requiresRoute()).isTrue();
        assertThat(result.taskDomain()).isEqualTo(domain);
        assertThat(result.riskLevel()).isEqualTo(risk);
        assertThat(result.routeKey()).isEqualTo(routeKey);
        assertThat(result.journey()).isEqualTo(journey);
        assertThat(result.reasonRu()).isNotBlank();
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("testCaseRequests")
    void selectsSpecificTestCaseSubroute(String name, String message, String routeKey) {
        AgentRuntimeIntentClassification result = classifier.classify(message);

        assertThat(result.intentType()).isEqualTo(AgentRuntimeIntentType.ROUTE_REQUIRED);
        assertThat(result.taskDomain()).isEqualTo(AgentRuntimeTaskDomain.TMS);
        assertThat(result.riskLevel()).isEqualTo("MEDIUM");
        assertThat(result.routeKey()).isEqualTo(routeKey);
        assertThat(result.reasonRu()).isNotBlank();
    }

    @Test
    void givesDirectAnswerForNullBlankAndExplanatoryRequests() {
        assertDirect(classifier.classify(null), "Пустой запрос");
        assertDirect(classifier.classify(" \t\n"), "Пустой запрос");
        assertDirect(classifier.classify("\u00a0"), "Пустой запрос");
        assertDirect(classifier.classify("What is regression testing?"), "объяснение");
    }

    @Test
    void treatsUnrecognizedStatementAsOptionalRoute() {
        AgentRuntimeIntentClassification result = classifier.classify("Current delivery status overview");

        assertThat(result.intentType()).isEqualTo(AgentRuntimeIntentType.ROUTE_OPTIONAL);
        assertThat(result.requiresRoute()).isFalse();
        assertThat(result.taskDomain()).isEqualTo(AgentRuntimeTaskDomain.GENERAL);
        assertThat(result.riskLevel()).isEqualTo("LOW");
        assertThat(result.routeKey()).isEqualTo("GENERAL_TASK");
        assertThat(result.journey()).isNull();
    }

    @Test
    void recognizesUiOnlyAsWholeLatinToken() {
        assertThat(classifier.classify("Analyze UI flow").routeKey()).isEqualTo("UI_UX_AUDIT");
        assertThat(classifier.classify("Analyze guideline wording").routeKey()).isEqualTo("GENERAL_TASK");
    }

    @Test
    void letsStrongUiIntentWinOverGenericTestCaseIntent() {
        AgentRuntimeIntentClassification result = classifier.classify(
            "Проведи accessibility review для test case пользовательского пути"
        );

        assertThat(result.routeKey()).isEqualTo("UI_UX_AUDIT");
    }

    @Test
    void letsTestDataIntentWinOverSecurityKeywordsUsedForPrivacyProtection() {
        AgentRuntimeIntentClassification result = classifier.classify(
            "Prepare synthetic test data with PII masking and privacy budget"
        );

        assertThat(result.routeKey()).isEqualTo("TEST_DATA_OPERATIONS");
    }

    private void assertDirect(AgentRuntimeIntentClassification result, String reasonFragment) {
        assertThat(result.intentType()).isEqualTo(AgentRuntimeIntentType.DIRECT_ANSWER);
        assertThat(result.requiresRoute()).isFalse();
        assertThat(result.taskDomain()).isEqualTo(AgentRuntimeTaskDomain.GENERAL);
        assertThat(result.riskLevel()).isEqualTo("LOW");
        assertThat(result.routeKey()).isEqualTo("DIRECT_ANSWER");
        assertThat(result.reasonRu()).containsIgnoringCase(reasonFragment);
        assertThat(result.journey()).isNull();
    }

    private static Stream<Arguments> routedRequests() {
        return Stream.of(
            Arguments.of("release gate", "Analyze release gate readiness", AgentRuntimeTaskDomain.QA_ANALYTICS,
                "HIGH", "RELEASE_GATE", WorkspaceJourney.J7_RELEASE_GATE),
            Arguments.of("requirements to tests", "Create test cases from acceptance criteria", AgentRuntimeTaskDomain.TMS,
                "MEDIUM", "TEST_CASE_CREATION", WorkspaceJourney.J1_REQUIREMENTS_TO_TESTS),
            Arguments.of("security compliance", "Analyze GDPR compliance", AgentRuntimeTaskDomain.SECURITY,
                "HIGH", "SECURITY_COMPLIANCE", WorkspaceJourney.J5_SECURITY_REVIEW),
            Arguments.of("security RBAC", "Analyze RBAC authorization", AgentRuntimeTaskDomain.SECURITY,
                "HIGH", "SECURITY_RBAC", WorkspaceJourney.J5_SECURITY_REVIEW),
            Arguments.of("change impact", "Analyze git diff and affected tests for regression", AgentRuntimeTaskDomain.QA_ANALYTICS,
                "MEDIUM", "TEST_CASE_IMPACT", WorkspaceJourney.J2_IMPACT_REGRESSION),
            Arguments.of("failure triage", "Triage failed tests and prepare retest", AgentRuntimeTaskDomain.QA_ANALYTICS,
                "HIGH", "FAILURE_TRIAGE", WorkspaceJourney.J3_FAILURE_TRIAGE),
            Arguments.of("code generation action", "Implement an OpenAPI endpoint", AgentRuntimeTaskDomain.CODE,
                "HIGH", "CODE_GENERATION", null),
            Arguments.of("code generation non-generation action", "Fix the REST controller", AgentRuntimeTaskDomain.CODE,
                "HIGH", "CODE_GENERATION", null),
            Arguments.of("UI and UX", "Analyze accessibility and keyboard navigation", AgentRuntimeTaskDomain.QA_ANALYTICS,
                "MEDIUM", "UI_UX_AUDIT", WorkspaceJourney.J4_EXPLORATORY_UI),
            Arguments.of("portfolio strategy", "Analyze ROI and DORA portfolio metrics", AgentRuntimeTaskDomain.QA_ANALYTICS,
                "HIGH", "PORTFOLIO_STRATEGY", null),
            Arguments.of("architecture health", "Analyze architecture health and technical debt", AgentRuntimeTaskDomain.QA_ANALYTICS,
                "HIGH", "ARCHITECTURE_HEALTH", null),
            Arguments.of("test data", "Prepare synthetic test data", AgentRuntimeTaskDomain.QA_ANALYTICS,
                "HIGH", "TEST_DATA_OPERATIONS", WorkspaceJourney.J6_TEST_DATA),
            Arguments.of("bug triage", "Triage a duplicate bug report", AgentRuntimeTaskDomain.QA_ANALYTICS,
                "HIGH", "BUG_TRIAGE", WorkspaceJourney.J3_FAILURE_TRIAGE),
            Arguments.of("unit tests", "Write JUnit tests for the parser", AgentRuntimeTaskDomain.CODE,
                "MEDIUM", "UNIT_TESTS", null),
            Arguments.of("generic test action", "Analyze tests around the parser", AgentRuntimeTaskDomain.CODE,
                "MEDIUM", "UNIT_TESTS", null),
            Arguments.of("general action", "Investigate unexpected behavior", AgentRuntimeTaskDomain.GENERAL,
                "MEDIUM", "GENERAL_TASK", null)
        );
    }

    private static Stream<Arguments> testCaseRequests() {
        return Stream.of(
            Arguments.of("full", "Подготовь отчет по набору тест-кейсов", "TEST_CASE_FULL"),
            Arguments.of("CI/CD", "Run CI/CD pipeline for test cases", "TEST_CASE_CICD"),
            Arguments.of("project health", "Analyze test case test debt", "TEST_CASE_PROJECT_HEALTH"),
            Arguments.of("integration", "Update Jira synchronization for test cases", "TEST_CASE_INTEGRATION"),
            Arguments.of("impact", "Проанализируй влияние изменения API на тест-кейсы", "TEST_CASE_IMPACT"),
            Arguments.of("recommendations", "Найди дубликаты тест-кейсов", "TEST_CASE_RECOMMENDATIONS"),
            Arguments.of("bulk", "Обнови статус для всех тест-кейсов", "TEST_CASE_BULK"),
            Arguments.of("creation", "Создай тест-кейс для оплаты", "TEST_CASE_CREATION"),
            Arguments.of("default", "Analyze TMS artifacts", "TEST_CASES")
        );
    }
}
