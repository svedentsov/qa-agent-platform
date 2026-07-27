package com.svedentsov.qa.orchestration.runtime.workspace;

import com.svedentsov.qa.orchestration.runtime.workspace.route.WorkspaceJourney;
import org.springframework.stereotype.Service;

import java.util.Locale;

/**
 * Описывает вложенный компонент Agent Runtime Intent Classifier, используемый в контуре рабочих областей agent runtime.
 */
@Service
public class AgentRuntimeIntentClassifier {

    public AgentRuntimeIntentClassification classify(String message) {
        String value = normalize(message);
        if (value.isBlank()) {
            return direct("Пустой запрос не требует запуска маршрута.");
        }

        boolean asksForExplanation = containsAny(value,
            "объясни", "расскажи", "что такое", "как работает", "why", "explain", "what is");
        boolean asksToChange = containsAny(value,
            "создай", "создать", "напиши", "написать", "сгенерируй", "сгенерировать",
            "реализуй", "реализовать", "исправь", "исправить", "измени", "изменить",
            "обнови", "обновить", "отредактируй", "редактировать", "перенеси", "перенести",
            "запусти", "запустить", "проверь", "проверить", "проведи", "провести", "добавь", "добавить",
            "проанализируй", "анализируй", "разбери", "разобрать", "найди", "найти",
            "подготовь", "подготовить", "оцени", "оценить", "исследуй", "исследовать",
            "create", "write", "generate", "implement", "fix", "change", "update", "edit", "run",
            "analyze", "analyse", "triage", "find", "prepare", "investigate");
        boolean testCaseTask = containsAny(value,
            "тест-кейс", "тест кейс", "тесткейс", "test case", "testcase", "чек-лист", "чеклист",
            "tms", "тестовый сценарий", "тестовые сценарии", "регрессионн",
            "ci/cd", "cicd", "ci cd", "пайплайн", "pipeline", "прогон тестов", "результаты прогона",
            "тестовый долг", "тестового долга", "регрессионный набор", "оптимизац", "статистика проекта",
            "аналитика проекта", "здоровье тестирования", "здоровье проекта");
        boolean unitTestTask = containsAny(value,
            "unit", "junit", "юнит", "модульн", "unit-тест", "unit тест", "автотест", "интеграционн");
        boolean uiUxToken = containsLatinToken(value, "ui") || containsLatinToken(value, "ux");
        boolean uiUxTask = uiUxToken || containsAny(value,
            "a11y", "accessibility", "доступност", "контраст", "клавиатур", "screen reader",
            "скринридер", "интерфейс", "экран", "страниц", "юзабилити", "эвристик",
            "user journey", "пользовательский путь", "поведение пользователя", "e2e-сценарий",
            "e2e сценарий", "кликабельн", "навигац");
        boolean strongUiUxTask = uiUxToken || containsAny(value,
            "a11y", "accessibility", "доступност", "контраст", "клавиатур", "screen reader",
            "скринридер", "интерфейс", "экран", "юзабилити", "эвристик",
            "user journey", "пользовательский путь", "поведение пользователя", "e2e-сценарий",
            "e2e сценарий", "кликабельн", "навигац");
        boolean securityComplianceTask = containsAny(value,
            "gdpr", "ccpa", "privacy", "pii", "персональн", "конфиденциальн",
            "комплаенс", "compliance", "geo", "гео", "sca", "dast",
            "лиценз", "зависимост", "dependency", "dependencies",
            "data contract", "security log", "security-log", "логи безопасности",
            "security-риск", "security risk", "owasp");
        boolean securityRbacTask = containsAny(value,
            "rbac", "acl", "idor", "sast", "безопасност", "уязвим", "прав доступа", "права доступа",
            "правила доступа", "роли доступа", "роль доступа", "авторизац", "security", "auth risk");
        boolean securityTask = securityComplianceTask || securityRbacTask;
        boolean codeGenerationTask = containsAny(value,
            "user story", "юзер стори", "история пользователя", "dto", "дто",
            "endpoint", "эндпоинт", "restcontroller", "controller", "контроллер", "openapi",
            "api-контракт", "api контракт", "entity", "сущност", "r2dbc", "flyway", "migration", "миграц",
            "service layer", "сервисный слой", "@service", "метод сервиса",
            "react", "tsx", "компонент", "frontend", "фронтенд", "backend", "бэкенд",
            "full-stack", "full stack", "скелет фичи", "каркас фичи", "сгенерируй код", "реализуй фичу");
        boolean codeGenerationAction = containsAny(value,
            "создай", "создать", "напиши", "написать", "сгенерируй", "сгенерировать",
            "реализуй", "реализовать", "добавь", "добавить", "обнови", "обновить",
            "create", "write", "generate", "implement", "add", "update");
        boolean bugTriageTask = containsAny(value,
            "баг", "bug", "дефект", "defect", "bug report", "баг-репорт", "баг репорт",
            "инцидент", "incident", "ошибка 500", "http 500", "stacktrace", "stack trace",
            "стектрейс", "падает", "упал", "падение", "repro", "reproduce", "воспроизвед",
            "дубликат бага", "дубликаты багов", "duplicate bug", "root cause", "первопричин");
        boolean testDataTask = containsAny(value,
            "тестовые данные", "тестовых данных", "тестовыми данными", "test data", "датасет", "dataset",
            "синтетические данные", "синтетическ", "synthetic data", "mock data", "моковые данные",
            "генерация данных", "сгенерируй данные", "подготовь данные", "маскир", "анонимиз",
            "pii masking", "pii mask", "subset", "подмножество данных", "репрезентативное подмножество",
            "дифференциальн", "differential privacy", "privacy budget", "rag test data",
            "rag-данные", "rag данные", "knowledge base", "шумные запросы", "multi-turn");
        boolean portfolioStrategyTask = containsAny(value,
            "портфель", "portfolio", "roi", "return on investment", "dora", "cycle time",
            "cloud cost", "стоимость облака", "затраты на облако", "pr метрики", "pr metrics",
            "метрики sdlc", "engineering velocity", "скорость разработки", "стратегический план",
            "стратегические инициативы", "стратегическую инициативу", "план на квартал", "квартальный план",
            "quarterly plan", "qbr", "фидбек пользователей", "фидбек клиентов", "user feedback",
            "product strategy", "продуктовая стратегия", "feature gap", "конкурент", "рынок",
            "bug pattern", "паттерны багов", "тренды дефектов", "defect trend", "стоимость дефекта");
        boolean architectureHealthTask = containsAny(value,
            "архитектурный аудит", "аудит архитектуры", "здоровье архитектуры", "architecture health",
            "architecture review", "architectural review", "архитектурн", "архитектурная согласованность",
            "архитектурные отклонения", "architecture drift", "dependency graph", "граф зависимостей",
            "технический роадмап", "технический roadmap", "роадмап", "roadmap",
            "техдолг", "технический долг", "technical debt", "рефакторинг", "refactoring",
            "impact analysis", "impact analyzer", "влияние на компоненты", "влияние изменений",
            "производительн", "performance", "bottleneck", "узкие места", "n+1",
            "приоритизируй", "приоритизировать", "приоритетный backlog", "приоритетный бэклог");

        boolean requirementsToTestsTask = containsAny(value,
            "требован", "критерии приемки", "критерии приёмки", "acceptance criteria", "user story", "история пользователя")
            && containsAny(value, "тест", "чек-лист", "чеклист", "test case", "testcase");
        boolean diffRegressionTask = containsAny(value,
            "git diff", "diff", "изменения в коде", "изменение кода", "change set", "pull request", "merge request")
            && containsAny(value, "регресс", "затронутые тест", "affected test", "набор тест", "test suite");
        boolean failureTriageTask = containsAny(value,
            "результаты прогона", "упавшие тест", "падения тест", "failed tests", "test run failure",
            "flaky", "нестабильн", "ретест", "retest", "повторный прогон");
        boolean releaseGateTask = containsAny(value,
            "release gate", "quality gate выпуска", "готовность релиза", "готовность выпуска",
            "решение о релизе", "решение о выпуске", "go/no-go", "go no go", "можно ли выпускать",
            "оценить релиз", "оценить выпуск");

        if (asksForExplanation && !asksToChange) {
            return direct("Пользователь просит объяснение, а не выполнение многошаговой задачи.");
        }

        if (releaseGateTask && asksToChange) {
            return releaseGateRoute();
        }

        if (requirementsToTestsTask && asksToChange) {
            return new AgentRuntimeIntentClassification(
                AgentRuntimeIntentType.ROUTE_REQUIRED,
                AgentRuntimeTaskDomain.TMS,
                "MEDIUM",
                "TEST_CASE_CREATION",
                "Запрос требует превратить требования в проверяемые тест-кейсы с рисками, покрытием, ревью и согласованной публикацией.",
                WorkspaceJourney.J1_REQUIREMENTS_TO_TESTS
            );
        }

        if (securityTask && asksToChange && !testDataTask) {
            String routeKey = securityComplianceTask ? "SECURITY_COMPLIANCE" : "SECURITY_RBAC";
            return new AgentRuntimeIntentClassification(
                AgentRuntimeIntentType.ROUTE_REQUIRED,
                AgentRuntimeTaskDomain.SECURITY,
                "HIGH",
                routeKey,
                "Запрос требует проверки API-контракта и правил доступа с ограниченной областью и проверяемыми доказательствами.",
                WorkspaceJourney.J5_SECURITY_REVIEW
            );
        }

        if (diffRegressionTask && asksToChange) {
            return new AgentRuntimeIntentClassification(
                AgentRuntimeIntentType.ROUTE_REQUIRED,
                AgentRuntimeTaskDomain.QA_ANALYTICS,
                "MEDIUM",
                "TEST_CASE_IMPACT",
                "Запрос требует связать изменение кода с затронутыми тестами и безопасным регрессионным планом.",
                WorkspaceJourney.J2_IMPACT_REGRESSION
            );
        }

        if (failureTriageTask && asksToChange) {
            return new AgentRuntimeIntentClassification(
                AgentRuntimeIntentType.ROUTE_REQUIRED,
                AgentRuntimeTaskDomain.QA_ANALYTICS,
                "HIGH",
                "FAILURE_TRIAGE",
                "Запрос требует связать результаты прогона, кластеры падений, дефект и отдельный подтверждённый ретест.",
                WorkspaceJourney.J3_FAILURE_TRIAGE
            );
        }

        if (codeGenerationTask && codeGenerationAction) {
            return codeGenerationRoute();
        }

        if (uiUxTask && asksToChange && (!testCaseTask || strongUiUxTask)) {
            return uiUxAuditRoute();
        }

        if (testCaseTask && asksToChange) {
            String routeKey = testCaseRouteKey(value);
            return new AgentRuntimeIntentClassification(
                AgentRuntimeIntentType.ROUTE_REQUIRED,
                AgentRuntimeTaskDomain.TMS,
                asksToChange ? "MEDIUM" : "LOW",
                routeKey,
                testCaseReason(routeKey)
            );
        }

        if (portfolioStrategyTask && asksToChange) {
            return portfolioStrategyRoute();
        }

        if (architectureHealthTask && asksToChange) {
            return architectureHealthRoute();
        }

        if (testDataTask && asksToChange) {
            return testDataOperationsRoute();
        }

        if (bugTriageTask && asksToChange) {
            return bugTriageRoute();
        }

        if (codeGenerationTask && asksToChange) {
            return codeGenerationRoute();
        }

        if (unitTestTask || (asksToChange && containsAny(value, "тест", "tests"))) {
            return new AgentRuntimeIntentClassification(
                AgentRuntimeIntentType.ROUTE_REQUIRED,
                AgentRuntimeTaskDomain.CODE,
                "MEDIUM",
                "UNIT_TESTS",
                "Запрос требует изменения или генерации тестового кода. Нужен маршрут разработки с анализом покрытия, генерацией тестов, ревью и quality gate."
            );
        }

        if (asksToChange) {
            return new AgentRuntimeIntentClassification(
                AgentRuntimeIntentType.ROUTE_REQUIRED,
                AgentRuntimeTaskDomain.GENERAL,
                "MEDIUM",
                "GENERAL_TASK",
                "Запрос предполагает действие или изменение результата. Нужен безопасный маршрут с workspace, evidence и финальной проверкой."
            );
        }

        if (asksForExplanation) {
            return direct("Пользователь просит объяснение, а не выполнение многошаговой задачи.");
        }

        return new AgentRuntimeIntentClassification(
            AgentRuntimeIntentType.ROUTE_OPTIONAL,
            AgentRuntimeTaskDomain.GENERAL,
            "LOW",
            "GENERAL_TASK",
            "Запрос можно выполнить напрямую, но агентский режим может предложить безопасный маршрут при необходимости."
        );
    }

    private AgentRuntimeIntentClassification direct(String reason) {
        return new AgentRuntimeIntentClassification(
            AgentRuntimeIntentType.DIRECT_ANSWER,
            AgentRuntimeTaskDomain.GENERAL,
            "LOW",
            "DIRECT_ANSWER",
            reason
        );
    }

    private AgentRuntimeIntentClassification uiUxAuditRoute() {
        return new AgentRuntimeIntentClassification(
            AgentRuntimeIntentType.ROUTE_REQUIRED,
            AgentRuntimeTaskDomain.QA_ANALYTICS,
            "MEDIUM",
            "UI_UX_AUDIT",
            "Запрос относится к проверке интерфейса. Нужен маршрут UI/UX-агентов: пользовательский сценарий, доступность, UX-эвристики, иерархический чек-лист и финальный quality gate."
        );
    }

    private AgentRuntimeIntentClassification codeGenerationRoute() {
        return new AgentRuntimeIntentClassification(
            AgentRuntimeIntentType.ROUTE_REQUIRED,
            AgentRuntimeTaskDomain.CODE,
            "HIGH",
            "CODE_GENERATION",
            "Запрос требует сгенерировать или изменить код приложения. Нужен маршрут code-агентов: API-контракт, модель данных, сервисный слой, React-компонент, автотесты, контрактные тесты, сводка изменений и quality gate."
        );
    }

    private AgentRuntimeIntentClassification bugTriageRoute() {
        return new AgentRuntimeIntentClassification(
            AgentRuntimeIntentType.ROUTE_REQUIRED,
            AgentRuntimeTaskDomain.QA_ANALYTICS,
            "HIGH",
            "BUG_TRIAGE",
            "Запрос относится к разбору бага или инцидента. Нужен маршрут triage-агентов: план разбора, структурирование баг-репорта, поиск дублей, улучшение описания, шаги воспроизведения, repro test, гипотеза первопричины и финальный quality gate."
        );
    }

    private AgentRuntimeIntentClassification architectureHealthRoute() {
        return new AgentRuntimeIntentClassification(
            AgentRuntimeIntentType.ROUTE_REQUIRED,
            AgentRuntimeTaskDomain.QA_ANALYTICS,
            "HIGH",
            "ARCHITECTURE_HEALTH",
            "Запрос относится к архитектурному здоровью проекта. Нужен маршрут архитектурных агентов: границы аудита, изменения Git, структура кода, граф зависимостей, архитектурные отклонения, влияние на компоненты, производительность, стратегия рефакторинга, приоритетный backlog и финальный quality gate."
        );
    }

    private AgentRuntimeIntentClassification testDataOperationsRoute() {
        return new AgentRuntimeIntentClassification(
            AgentRuntimeIntentType.ROUTE_REQUIRED,
            AgentRuntimeTaskDomain.QA_ANALYTICS,
            "HIGH",
            "TEST_DATA_OPERATIONS",
            "Запрос относится к подготовке тестовых данных. Нужен маршрут data-агентов: уточнение требований, синтетические данные, статистически похожий набор, дифференциальная приватность, маскирование PII, RAG-сценарии, привязка данных к тестам, сводка качества, диаграммы и финальный quality gate."
        );
    }

    private AgentRuntimeIntentClassification releaseGateRoute() {
        return new AgentRuntimeIntentClassification(
            AgentRuntimeIntentType.ROUTE_REQUIRED,
            AgentRuntimeTaskDomain.QA_ANALYTICS,
            "HIGH",
            "RELEASE_GATE",
            "Запрос требует воспроизводимого решения о выпуске по неизменяемому пакету доказательств, противоречиям и действующим исключениям.",
            WorkspaceJourney.J7_RELEASE_GATE
        );
    }

    private AgentRuntimeIntentClassification portfolioStrategyRoute() {
        return new AgentRuntimeIntentClassification(
            AgentRuntimeIntentType.ROUTE_REQUIRED,
            AgentRuntimeTaskDomain.QA_ANALYTICS,
            "HIGH",
            "PORTFOLIO_STRATEGY",
            "Запрос относится к стратегической аналитике портфеля. Нужен маршрут executive/strategy-агентов: сбор SDLC, Jira, Git, CI/CD, cloud и runtime метрик, анализ баг-трендов и фидбека, продуктовая стратегия, ROI, план инициатив и финальный quality gate."
        );
    }

    private boolean containsAny(String value, String... needles) {
        for (String needle : needles) {
            if (value.contains(needle)) {
                return true;
            }
        }
        return false;
    }

    private boolean containsLatinToken(String value, String token) {
        for (String part : value.split("[^a-z0-9]+")) {
            if (part.equals(token)) {
                return true;
            }
        }
        return false;
    }

    private String testCaseRouteKey(String value) {
        if (containsAny(value, "набор тест-кейсов", "набор тест кейсов", "полный сквозной", "подготовь отчет", "подготовь отчёт")) {
            return "TEST_CASE_FULL";
        }
        if (containsAny(value, "ci/cd", "cicd", "ci cd", "пайплайн", "pipeline", "запусти тесты", "запуск тестов",
            "прогон тестов", "результаты прогона", "webhook", "вебхук", "веб-хук")) {
            return "TEST_CASE_CICD";
        }
        if (containsAny(value, "тестовый долг", "тестового долга", "долг в проекте", "регрессионный набор",
            "оптимизируй регрессионный", "оптимизация регрессионного", "статистика проекта",
            "аналитика проекта", "здоровье тестирования", "здоровье проекта", "test debt", "test suite")) {
            return "TEST_CASE_PROJECT_HEALTH";
        }
        if (containsAny(value, "jira", "confluence", "синхрониз", "обнови страницу", "создай задачу")) {
            return "TEST_CASE_INTEGRATION";
        }
        if (containsAny(value, "затронут", "влия", "изменению api", "изменение api", "обновить из-за изменения", "покрыти")) {
            return "TEST_CASE_IMPACT";
        }
        if (containsAny(value, "дубл", "похож", "связан", "пары", "пару", "регресс")) {
            return "TEST_CASE_RECOMMENDATIONS";
        }
        if (containsAny(value, "массов", "для всех", "замени тег", "заменить тег", "bulk", "статус", "приоритет")) {
            return "TEST_CASE_BULK";
        }
        if (containsAny(value, "создай тест-кейс", "создать тест-кейс", "сгенерируй тест-кейс", "создай чек-лист", "создать чек-лист")) {
            return "TEST_CASE_CREATION";
        }
        return "TEST_CASES";
    }

    private String testCaseReason(String routeKey) {
        return switch (routeKey) {
            case "TEST_CASE_CREATION" ->
                "Запрос относится к созданию тест-кейса. Нужен маршрут TMS-агентов: контекст, черновик, детализация, генерация полного кейса, ревью и финальная проверка.";
            case "TEST_CASE_RECOMMENDATIONS" ->
                "Запрос относится к дублям, похожим или связанным тест-кейсам. Нужен маршрут поиска связей, pairing для регресса, ревью и финальная проверка.";
            case "TEST_CASE_BULK" ->
                "Запрос относится к массовому изменению тест-кейсов. Нужен безопасный маршрут с предварительным списком изменений, аудитом, ревью и подтверждением.";
            case "TEST_CASE_IMPACT" ->
                "Запрос связывает изменение кода с тест-кейсами. Нужен маршрут анализа влияния, покрытия, рекомендаций и финальной проверки.";
            case "TEST_CASE_INTEGRATION" ->
                "Запрос требует внешней синхронизации тест-кейсов. Нужен маршрут с предварительным просмотром отправки, разрешением пользователя, evidence и финальной проверкой.";
            case "TEST_CASE_CICD" ->
                "Запрос требует связать тест-кейсы с CI/CD. Нужен маршрут с preview запуска, результатами прогона, разрешением пользователя, evidence и финальной проверкой.";
            case "TEST_CASE_PROJECT_HEALTH" ->
                "Запрос относится к здоровью тестирования проекта. Нужен маршрут TMS-агентов: статистика проекта, аналитика качества, тестовый долг, оптимизация набора и финальная проверка.";
            case "TEST_CASE_FULL" ->
                "Запрос требует сквозной работы с тест-кейсами. Нужен полный TMS-маршрут: генерация, риски, покрытие, рекомендации, интеграции и финальная проверка.";
            default ->
                "Запрос относится к тест-кейсам. Нужен маршрут TMS-агентов: подготовка, детализация, анализ, редактирование, ревью и финальная проверка.";
        };
    }

    private String normalize(String value) {
        if (value == null) {
            return "";
        }
        return value
            .replace('\u00A0', ' ')
            .toLowerCase(Locale.ROOT)
            .trim();
    }
}
