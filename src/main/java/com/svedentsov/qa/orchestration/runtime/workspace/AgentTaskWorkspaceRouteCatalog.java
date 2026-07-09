package com.svedentsov.qa.orchestration.runtime.workspace;

import org.springframework.stereotype.Component;

import java.util.List;

/**
 * Описывает вложенный компонент Agent Task Workspace Route Catalog, используемый в контуре рабочих областей agent runtime.
 */
@Component
public class AgentTaskWorkspaceRouteCatalog {

    public AgentTaskWorkspaceRouteDescriptor describe(
            AgentRuntimeIntentClassification intent,
            AgentTaskRuntimeProfileSnapshot profile
    ) {
        AgentRuntimeIntentClassification safeIntent = intent == null
                ? new AgentRuntimeIntentClassifier().classify(null)
                : intent;
        return new AgentTaskWorkspaceRouteDescriptor(
                title(safeIntent),
                summary(safeIntent),
                confidence(safeIntent),
                routeSpecs(safeIntent, profile),
                alternatives(safeIntent),
                outcome(safeIntent)
        );
    }

    private List<AgentTaskWorkspaceRouteAlternative> alternatives(boolean unitTestIntent) {
        if (unitTestIntent) {
            return List.of(
                    new AgentTaskWorkspaceRouteAlternative(
                            "unit-tests-safe-minimal",
                            "Минимальный безопасный маршрут",
                            "Только генерация тестов и quality gate, если нужно быстро закрыть малый риск.",
                            List.of("autonomous-developer", "self-improving-test-designer", "test-quality-gate")
                    ),
                    new AgentTaskWorkspaceRouteAlternative(
                            "unit-tests-deep-review",
                            "Углублённый маршрут",
                            "Добавляет анализ покрытия, негативные сценарии и ревью для сложного сервиса.",
                            List.of("test-coverage-analyzer", "self-improving-test-designer", "adversarial-tester", "test-case-reviewer")
                    )
            );
        }
        return List.of(new AgentTaskWorkspaceRouteAlternative(
                "general-safe-route",
                "Безопасный маршрут по профилю",
                "Оставляет только разрешённых агентов и обязательный gate.",
                List.of("autonomous-developer", "test-quality-gate")
        ));
    }

    private List<AgentTaskWorkspaceRouteAlternative> alternatives(AgentRuntimeIntentClassification intent) {
        if ("UNIT_TESTS".equals(intent.routeKey())) {
            return alternatives(true);
        }
        if ("CODE_GENERATION".equals(intent.routeKey())) {
            return List.of(
                    new AgentTaskWorkspaceRouteAlternative(
                            "codegen-backend-safe",
                            "Backend-маршрут без скрытого merge",
                            "Готовит API, DTO, модель данных, миграцию, сервисный слой и автотесты как preview в workspace.",
                            List.of("api-contract", "data-model", "service-layer", "auto-test-generator", "test-quality-gate")
                    ),
                    new AgentTaskWorkspaceRouteAlternative(
                            "codegen-full-stack-preview",
                            "Full-stack preview",
                            "Добавляет React-компонент, контрактные тесты и сводку сгенерированного кода перед финальной проверкой.",
                            List.of("component-scaffold", "contract-test-generator", "generated-code-aggregator", "test-quality-gate")
                    )
            );
        }
        if ("BUG_TRIAGE".equals(intent.routeKey())) {
            return List.of(
                    new AgentTaskWorkspaceRouteAlternative(
                            "bug-triage-readonly",
                            "Разбор бага без изменений",
                            "Структурирует баг-репорт, ищет возможные дубли и готовит доказательства без изменения кода или внешних систем.",
                            List.of("incident-commander", "bug-report-summarizer", "bug-duplicate-detector", "bug-report-enhancer")
                    ),
                    new AgentTaskWorkspaceRouteAlternative(
                            "bug-triage-repro-rca",
                            "Repro и первопричина",
                            "Добавляет шаги воспроизведения, preview RestAssured-теста, гипотезу первопричины и финальный quality gate.",
                            List.of("bug-repro-script-generator", "root-cause-analyzer", "test-quality-gate")
                    )
            );
        }
        if ("ARCHITECTURE_HEALTH".equals(intent.routeKey())) {
            return List.of(
                    new AgentTaskWorkspaceRouteAlternative(
                            "architecture-health-readonly",
                            "Архитектурный аудит без изменений",
                            "Строит карту изменений, зависимостей, архитектурных отклонений и рисков без изменения кода.",
                            List.of("architectural-health-governor", "git-inspector", "dependency-graph-builder", "arch-consistency-mapper")
                    ),
                    new AgentTaskWorkspaceRouteAlternative(
                            "architecture-health-roadmap",
                            "Роадмап улучшений",
                            "Добавляет анализ влияния, производительности, стратегию рефакторинга, приоритетный backlog и финальный gate.",
                            List.of("impact-analyzer", "performance-bottleneck-finder", "refactoring-strategist", "prioritization", "test-quality-gate")
                    )
            );
        }
        if ("TEST_DATA_OPERATIONS".equals(intent.routeKey())) {
            return List.of(
                    new AgentTaskWorkspaceRouteAlternative(
                            "test-data-safe-preview",
                            "Тестовые данные без записи в БД",
                            "Готовит требования, синтетические данные, preview набора и маскирование PII без записи в базу или внешние системы.",
                            List.of("test-data-ops-orchestrator", "test-data-conversational", "synthetic-data-builder", "data-subset-masker")
                    ),
                    new AgentTaskWorkspaceRouteAlternative(
                            "test-data-rag-quality",
                            "RAG и качество данных",
                            "Добавляет RAG-сценарии, привязку данных к тестам, сводку качества, диаграммы и финальный gate.",
                            List.of("rag-test-data-generator", "test-data-binding", "data-summarizer", "chart-generator", "mermaid-diagram-generator", "test-quality-gate")
                    )
            );
        }
        if ("PORTFOLIO_STRATEGY".equals(intent.routeKey())) {
            return List.of(
                    new AgentTaskWorkspaceRouteAlternative(
                            "portfolio-metrics-readonly",
                            "Метрики портфеля без внешних изменений",
                            "Собирает Jira, Git, CI/CD, cloud, runtime и bug metrics как read-only evidence для стратегического отчета.",
                            List.of("executive-governor", "jira-metrics-fetcher", "git-metrics-fetcher", "cicd-metrics-fetcher", "cloud-cost-fetcher", "metrics-fetcher")
                    ),
                    new AgentTaskWorkspaceRouteAlternative(
                            "portfolio-strategy-roadmap",
                            "Стратегия и ROI",
                            "Добавляет продуктовый фидбек, feature gap, экономику дефектов, ROI, квартальный план и финальный gate.",
                            List.of("product-portfolio-strategist", "feature-gap-analyzer", "defect-economics-modeler", "roi-synthesizer", "strategic-initiative-planner", "test-quality-gate")
                    )
            );
        }
        if (isTestCaseRoute(intent)) {
            return List.of(
                    new AgentTaskWorkspaceRouteAlternative(
                            "test-cases-safe-edit",
                            "Безопасное редактирование тест-кейсов",
                            "Создает черновик изменений, проверяет качество и требует подтверждение перед массовыми действиями.",
                            List.of("tms-chat", "test-case-detail-generator", "multi-agent-editor", "test-case-reviewer", "test-quality-gate")
                    ),
                    new AgentTaskWorkspaceRouteAlternative(
                            "test-cases-deep-analysis",
                            "Глубокий анализ тест-кейсов",
                            "Добавляет анализ влияния, рекомендации связанных тест-кейсов и проверку покрытия.",
                            List.of("test-case-analyzer", "test-case-impact-agent", "test-case-recommendation-agent", "test-coverage-analyzer")
                    )
            );
        }
        if ("SECURITY_RBAC".equals(intent.routeKey())) {
            return List.of(
                    new AgentTaskWorkspaceRouteAlternative(
                            "security-rbac-readonly",
                            "Security review без изменений",
                            "Извлекает правила доступа, находит риски и готовит тесты как preview без записи в код.",
                            List.of("rbac-extractor", "auth-risk-detector", "sast", "security-report-aggregator")
                    ),
                    new AgentTaskWorkspaceRouteAlternative(
                            "security-rbac-test-preview",
                            "Security-тесты с ручным gate",
                            "Добавляет RestAssured проверки авторизации и IDOR fuzzing, но не применяет код без workspace и финальной проверки.",
                            List.of("auth-test-builder", "fuzzing-test-generator", "test-quality-gate")
                    )
            );
        }
        if ("SECURITY_COMPLIANCE".equals(intent.routeKey())) {
            return List.of(
                    new AgentTaskWorkspaceRouteAlternative(
                            "security-compliance-audit",
                            "Compliance audit без изменений",
                            "Проверяет privacy, GDPR/CCPA, DTO-контракты, зависимости, DAST-preview и логи без применения изменений.",
                            List.of("privacy-compliance-checker", "geo-legal-navigator", "data-contract-enforcer", "sca-compliance")
                    ),
                    new AgentTaskWorkspaceRouteAlternative(
                            "security-compliance-risk-gate",
                            "Сводный риск и audit report",
                            "Добавляет security-логи, численную оценку риска, финальный audit report и gate перед любыми действиями.",
                            List.of("dast-test-generator", "security-log-analyzer", "security-risk-scorer", "compliance-report-generator", "test-quality-gate")
                    )
            );
        }
        if ("UI_UX_AUDIT".equals(intent.routeKey())) {
            return List.of(
                    new AgentTaskWorkspaceRouteAlternative(
                            "ui-ux-readonly-audit",
                            "UI/UX audit без изменений",
                            "Проходит пользовательский путь, проверяет доступность и UX-эвристики, не меняя интерфейс без workspace и gate.",
                            List.of("user-behavior-simulator", "accessibility-auditor", "ux-heuristics-evaluator")
                    ),
                    new AgentTaskWorkspaceRouteAlternative(
                            "ui-ux-checklist-gate",
                            "Чек-лист и финальная проверка",
                            "Добавляет иерархический чек-лист проверок, evidence и quality gate для честного ретеста через UI.",
                            List.of("hierarchical-checklist-builder", "test-quality-gate")
                    )
            );
        }
        return alternatives(false);
    }

    private List<RouteStepSpec> routeSpecs(AgentRuntimeIntentClassification intent, AgentTaskRuntimeProfileSnapshot profile) {
        if ("UNIT_TESTS".equals(intent.routeKey())) {
            return unitTestRoute();
        }
        if ("CODE_GENERATION".equals(intent.routeKey())) {
            return codeGenerationRoute();
        }
        if ("UI_UX_AUDIT".equals(intent.routeKey())) {
            return uiUxAuditRoute();
        }
        if ("BUG_TRIAGE".equals(intent.routeKey())) {
            return bugTriageRoute();
        }
        if ("ARCHITECTURE_HEALTH".equals(intent.routeKey())) {
            return architectureHealthRoute();
        }
        if ("TEST_DATA_OPERATIONS".equals(intent.routeKey())) {
            return testDataOperationsRoute();
        }
        if ("PORTFOLIO_STRATEGY".equals(intent.routeKey())) {
            return portfolioStrategyRoute();
        }
        if ("SECURITY_COMPLIANCE".equals(intent.routeKey())) {
            return securityComplianceRoute();
        }
        if ("SECURITY_RBAC".equals(intent.routeKey())) {
            return securityRbacRoute();
        }
        if (isTestCaseRoute(intent)) {
            return switch (intent.routeKey()) {
                case "TEST_CASE_CREATION" -> testCaseCreationRoute();
                case "TEST_CASE_RECOMMENDATIONS" -> testCaseRecommendationsRoute();
                case "TEST_CASE_BULK" -> testCaseBulkRoute();
                case "TEST_CASE_IMPACT" -> testCaseImpactRoute();
                case "TEST_CASE_INTEGRATION" -> testCaseIntegrationRoute();
                case "TEST_CASE_CICD" -> testCaseCicdRoute();
                case "TEST_CASE_PROJECT_HEALTH" -> testCaseProjectHealthRoute();
                case "TEST_CASE_FULL" -> testCaseFullRoute();
                default -> testCaseRoute();
            };
        }
        return defaultRoute(profile);
    }

    private String title(AgentRuntimeIntentClassification intent) {
        return switch (intent.routeKey()) {
            case "UNIT_TESTS" -> "Маршрут написания unit-тестов";
            case "CODE_GENERATION" -> "Маршрут генерации кода по user story";
            case "BUG_TRIAGE" -> "Маршрут разбора баг-репорта";
            case "ARCHITECTURE_HEALTH" -> "Маршрут архитектурного здоровья проекта";
            case "TEST_DATA_OPERATIONS" -> "Маршрут подготовки тестовых данных";
            case "PORTFOLIO_STRATEGY" -> "Маршрут стратегической аналитики портфеля";
            case "TEST_CASE_CREATION" -> "Маршрут создания тест-кейса";
            case "TEST_CASE_RECOMMENDATIONS" -> "Маршрут поиска связанных тест-кейсов";
            case "TEST_CASE_BULK" -> "Маршрут массового изменения тест-кейсов";
            case "TEST_CASE_IMPACT" -> "Маршрут анализа влияния на тест-кейсы";
            case "TEST_CASE_INTEGRATION" -> "Маршрут интеграции тест-кейсов";
            case "TEST_CASE_CICD" -> "Маршрут CI/CD проверки тест-кейсов";
            case "TEST_CASE_PROJECT_HEALTH" -> "Маршрут здоровья тестирования проекта";
            case "TEST_CASE_FULL" -> "Полный маршрут работы с тест-кейсами";
            case "UI_UX_AUDIT" -> "Маршрут UI/UX проверки интерфейса";
            case "SECURITY_COMPLIANCE" -> "Маршрут security/compliance проверки";
            case "SECURITY_RBAC" -> "Маршрут проверки безопасности RBAC/ACL";
            case "TEST_CASES" -> "Маршрут работы с тест-кейсами";
            default -> "Маршрут выполнения агентской задачи";
        };
    }

    private String summary(AgentRuntimeIntentClassification intent) {
        return switch (intent.routeKey()) {
            case "UNIT_TESTS" ->
                    "Система выбрала путь: планирование, анализ покрытия, генерация тестов, негативные сценарии, ревью и quality gate.";
            case "CODE_GENERATION" ->
                    "Система выбрала путь генерации кода: API-контракт, модель данных, сервисный слой, React-компонент, автотесты, контрактные тесты, сводка изменений и quality gate.";
            case "BUG_TRIAGE" ->
                    "Система выбрала путь разбора бага: план triage, структурированный баг-репорт, поиск дублей, улучшенное описание, repro, гипотеза первопричины и quality gate.";
            case "ARCHITECTURE_HEALTH" ->
                    "Система выбрала путь архитектурного аудита: scope, Git diff, структура кода, граф зависимостей, архитектурные отклонения, влияние, производительность, стратегия рефакторинга, приоритетный backlog и quality gate.";
            case "TEST_DATA_OPERATIONS" ->
                    "Система выбрала путь подготовки тестовых данных: требования, синтетические данные, статистический набор, DP-набор, маскирование PII, RAG-сценарии, привязка к тестам, сводка качества, диаграммы и quality gate.";
            case "PORTFOLIO_STRATEGY" ->
                    "Система выбрала путь стратегической аналитики: бизнес-цель, SDLC/Jira/Git/CI/CD/cloud/runtime метрики, баг-тренды, фидбек пользователей, feature gap, продуктовая стратегия, ROI, квартальный план инициатив и quality gate.";
            case "TEST_CASE_CREATION" ->
                    "Система выбрала TMS-путь создания: контекст, черновик, детализация, полный тест-кейс, ревью и quality gate.";
            case "TEST_CASE_RECOMMENDATIONS" ->
                    "Система выбрала TMS-путь поиска связей: похожие тест-кейсы, pairing для регресса, ревью и quality gate.";
            case "TEST_CASE_BULK" ->
                    "Система выбрала безопасный TMS-путь массового изменения: список изменений, аудит, ревью и подтверждение.";
            case "TEST_CASE_IMPACT" ->
                    "Система выбрала TMS-путь анализа влияния: затронутые кейсы, пробелы покрытия, рекомендации и quality gate.";
            case "TEST_CASE_INTEGRATION" ->
                    "Система выбрала TMS-путь интеграции: preview внешней отправки, разрешение пользователя, evidence и quality gate.";
            case "TEST_CASE_CICD" ->
                    "Система выбрала TMS-путь CI/CD: preview запуска тестов, результаты прогона, evidence и quality gate.";
            case "TEST_CASE_PROJECT_HEALTH" ->
                    "Система выбрала TMS-путь здоровья проекта: статистика, аналитика качества, тестовый долг, оптимизация набора и quality gate.";
            case "TEST_CASE_FULL" ->
                    "Система выбрала полный TMS-путь: генерация, риски, покрытие, рекомендации, интеграции и финальная проверка.";
            case "UI_UX_AUDIT" ->
                    "Система выбрала UI/UX-путь: пользовательский сценарий, доступность, UX-эвристики, иерархический чек-лист, evidence и quality gate.";
            case "SECURITY_COMPLIANCE" ->
                    "Система выбрала compliance-путь: privacy/GDPR/CCPA, гео-правовые риски, DTO-контракты, SCA/DAST, security-логи, риск-скоринг, audit report и quality gate.";
            case "SECURITY_RBAC" ->
                    "Система выбрала security-путь: RBAC/ACL правила, риски авторизации, SAST, security-тесты, IDOR fuzzing, сводный отчет и quality gate.";
            case "TEST_CASES" ->
                    "Система выбрала TMS-путь: понять запрос, подготовить изменения тест-кейсов, детализировать, проанализировать, отредактировать, провести ревью и финальную проверку.";
            default -> "Система выбрала безопасный маршрут из профиля выполнения и добавила проверочный gate.";
        };
    }

    private RouteOutcomeDescriptor outcome(AgentRuntimeIntentClassification intent) {
        return switch (intent.routeKey()) {
            case "UNIT_TESTS" -> outcome(
                    List.of(
                            "план изменения тестового кода и список файлов, которые может затронуть workspace",
                            "черновик JUnit-тестов, негативные сценарии и замечания ревью",
                            "список проверок, которые нужно запустить, и финальный quality gate"
                    ),
                    "Пока маршрут только предложен. Код не меняется, пока workspace не будет запущен и не пройдет финальная проверка."
            );
            case "CODE_GENERATION" -> outcome(
                    List.of(
                            "план реализации user story и список файлов, которые может затронуть workspace",
                            "preview изменений для DTO, REST API, R2DBC entity, Flyway migration и сервисного слоя",
                            "preview React-компонента, hook/types/styles и список UI-проверок",
                            "черновик интеграционных и контрактных тестов для нового API",
                            "сводка сгенерированного кода, риски, найденные проблемы и финальный quality gate"
                    ),
                    "Пока маршрут только предложен. Код приложения не меняется, пока workspace не будет запущен и не пройдет финальная проверка."
            );
            case "BUG_TRIAGE" -> outcome(
                    List.of(
                            "структурированный баг-репорт: симптомы, окружение, фактический и ожидаемый результат, влияние и срочность",
                            "список возможных дублей и объяснение, почему баги похожи или отличаются",
                            "улучшенное описание бага, карта доказательств и воспроизводимые шаги",
                            "preview RestAssured/API repro test без применения кода",
                            "гипотеза первопричины с привязкой к логам, diff или trace и финальный quality gate"
                    ),
                    "Пока маршрут только предложен. Код приложения, баг-трекер и тесты не меняются, пока workspace не будет запущен и не пройдет финальная проверка."
            );
            case "ARCHITECTURE_HEALTH" -> outcome(
                    List.of(
                            "карта архитектурного аудита: scope, измененные файлы, структура кода и граф зависимостей",
                            "отчет по архитектурным отклонениям, влиянию на компоненты и риску регрессии",
                            "отчет по узким местам производительности и прогноз влияния изменений",
                            "стратегия рефакторинга, preview безопасного diff и приоритетный backlog",
                            "итоговый архитектурный вердикт, risk register и финальный quality gate"
                    ),
                    "Пока маршрут только предложен. Код, архитектурные решения и задачи на рефакторинг не меняются, пока workspace не будет запущен и не пройдет финальная проверка."
            );
            case "TEST_DATA_OPERATIONS" -> outcome(
                    List.of(
                            "понятные требования к тестовым данным: объем, поля, ограничения, приватность и формат экспорта",
                            "preview синтетического набора, статистически похожего набора и DP-набора с privacy budget",
                            "preview SQL/маскирования PII и отчет, какие поля будут обезличены",
                            "RAG-набор: неоднозначные, шумные, multi-turn и out-of-knowledge-base запросы",
                            "привязка данных к тест-кейсам или автотестам, сводка качества, диаграмма распределения и финальный quality gate"
                    ),
                    "Пока маршрут только предложен. Данные не записываются в БД, PII не экспортируется и внешние системы не вызываются, пока workspace не будет запущен и не пройдет финальная проверка."
            );
            case "PORTFOLIO_STRATEGY" -> outcome(
                    List.of(
                            "карта бизнес-цели и границы портфельного анализа: какие проекты, метрики и период сравниваются",
                            "read-only сбор SDLC, Jira cycle time, Git PR, CI/CD DORA, cloud cost и runtime метрик",
                            "анализ паттернов багов, трендов дефектов, фидбека пользователей и feature gap относительно конкурента",
                            "продуктовая стратегия, экономика дефектов, ROI и список рекомендаций по инвестициям",
                            "квартальный план инициатив, sprint focus и финальный quality gate с evidence"
                    ),
                    "Пока маршрут только предложен. Jira, Git, CI/CD, cloud, продуктовые документы и roadmap не меняются, пока workspace не будет запущен и не пройдет финальная проверка."
            );
            case "TEST_CASE_CREATION" -> outcome(
                    List.of(
                            "готовый к ревью тест-кейс или чек-лист по требованию",
                            "поля тест-кейса: цель, предусловия, шаги, ожидаемые результаты, данные и приоритет",
                            "отчет ревью и финальный quality gate с evidence"
                    ),
                    "Пока маршрут только предложен. Новый тест-кейс не сохраняется в TMS, пока workspace не будет запущен и не пройдет финальная проверка."
            );
            case "TEST_CASE_RECOMMENDATIONS" -> outcome(
                    List.of(
                            "список похожих тест-кейсов, возможных дублей и причин связи",
                            "пары тест-кейсов для регрессионной проверки",
                            "отчет ревью и финальный quality gate"
                    ),
                    "Пока маршрут только предложен. Дубли не удаляются и связи не сохраняются, пока workspace не будет запущен и не пройдет финальная проверка."
            );
            case "TEST_CASE_BULK" -> outcome(
                    List.of(
                            "preview массовых изменений и список затронутых тест-кейсов",
                            "журнал будущих изменений и проверка ограничений выборки",
                            "отчет ревью и финальный quality gate"
                    ),
                    "Пока маршрут только предложен. Массовые изменения не применяются без workspace, evidence и финальной проверки."
            );
            case "TEST_CASE_IMPACT" -> outcome(
                    List.of(
                            "список тест-кейсов, затронутых изменением кода или API",
                            "пробелы покрытия и рекомендации по новым или обновленным кейсам",
                            "финальный quality gate с evidence"
                    ),
                    "Пока маршрут только предложен. Тест-кейсы не меняются, пока workspace не будет запущен и не пройдет финальная проверка."
            );
            case "TEST_CASE_CICD" -> outcome(
                    List.of(
                            "preview CI/CD запуска: какой пайплайн или webhook будет подготовлен",
                            "список тест-кейсов и проверок, которые попадут в прогон",
                            "отчет по результатам прогона и финальный quality gate с evidence"
                    ),
                    "Пока маршрут только предложен. Внешний CI/CD запуск не выполняется без workspace, явного разрешения и финальной проверки."
            );
            case "TEST_CASE_PROJECT_HEALTH" -> outcome(
                    List.of(
                            "статистика проекта: сколько тест-кейсов, какие статусы, покрытие и результаты прогонов",
                            "аналитика качества: риски, слабые зоны покрытия и причины проблем",
                            "отчет по тестовому долгу и план оптимизации регрессионного набора",
                            "финальный quality gate с evidence и UI-проверкой"
                    ),
                    "Пока маршрут только предложен. Тест-кейсы, наборы и внешние системы не меняются, пока workspace не будет запущен и не пройдет финальная проверка."
            );
            case "TEST_CASE_INTEGRATION", "TEST_CASE_FULL" -> outcome(
                    List.of(
                            "preview того, что будет отправлено в Jira, Confluence или другие внешние системы",
                            "проверенные данные тест-кейсов, отчет ревью и список нужных разрешений",
                            "финальный quality gate с evidence"
                    ),
                    "Пока маршрут только предложен. Внешняя отправка не выполняется без запуска workspace, явного разрешения и финальной проверки."
            );
            case "UI_UX_AUDIT" -> outcome(
                    List.of(
                            "проверенный пользовательский путь по экрану или разделу",
                            "отчет по доступности: контраст, подписи, клавиатура и screen reader hints",
                            "UX-эвристики, список проблем интерфейса и иерархический чек-лист ретеста",
                            "финальный quality gate с UI evidence"
                    ),
                    "Пока маршрут только предложен. Интерфейс и код не меняются, пока workspace не будет запущен и не пройдет финальная проверка."
            );
            case "SECURITY_RBAC" -> outcome(
                    List.of(
                            "карта RBAC/ACL правил и отчет по рискам авторизации",
                            "SAST findings и preview security-тестов, включая IDOR fuzzing",
                            "сводный security-отчет с приоритетами и финальный quality gate"
                    ),
                    "Пока маршрут только предложен. Правила доступа, код и тесты не меняются, пока workspace не будет запущен и не пройдет финальная проверка."
            );
            case "SECURITY_COMPLIANCE" -> outcome(
                    List.of(
                            "отчет по privacy, PII, GDPR/CCPA и гео-правовым рискам",
                            "проверка DTO-контрактов, зависимостей, DAST-preview и security-логов",
                            "общий риск-скоринг, audit report и финальный quality gate"
                    ),
                    "Пока маршрут только предложен. Код, зависимости, контракты и внешние системы не меняются, пока workspace не будет запущен и не пройдет финальная проверка."
            );
            case "TEST_CASES" -> outcome(
                    List.of(
                            "черновик изменений и список затронутых тест-кейсов",
                            "детализированные шаги, ожидаемые результаты, приоритеты и данные",
                            "отчет ревью, найденные проблемы и финальный quality gate"
                    ),
                    "Пока маршрут только предложен. Изменения в TMS не сохраняются, пока workspace не будет запущен и не пройдет финальная проверка."
            );
            default -> outcome(
                    List.of(
                            "план работ и список затронутых частей проекта",
                            "артефакты каждого агента, проверки, найденные проблемы и финальный quality gate"
                    ),
                    "Пока маршрут только предложен. Изменения не сохраняются, пока workspace не будет запущен и не пройдет финальная проверка."
            );
        };
    }

    private RouteOutcomeDescriptor outcome(List<String> resultItems, String safetyNotice) {
        return new RouteOutcomeDescriptor(
                resultItems,
                safetyNotice,
                List.of("UI proof через встроенный браузер Codex", "ретест после найденных ошибок")
        );
    }

    private double confidence(AgentRuntimeIntentClassification intent) {
        return switch (intent.routeKey()) {
            case "UNIT_TESTS" -> 0.94;
            case "CODE_GENERATION" -> 0.92;
            case "BUG_TRIAGE" -> 0.91;
            case "ARCHITECTURE_HEALTH" -> 0.9;
            case "TEST_DATA_OPERATIONS" -> 0.9;
            case "PORTFOLIO_STRATEGY" -> 0.89;
            case "TEST_CASES", "TEST_CASE_CREATION", "TEST_CASE_RECOMMENDATIONS", "TEST_CASE_BULK",
                    "TEST_CASE_IMPACT", "TEST_CASE_INTEGRATION", "TEST_CASE_CICD", "TEST_CASE_PROJECT_HEALTH",
                    "TEST_CASE_FULL" -> 0.91;
            case "UI_UX_AUDIT" -> 0.9;
            case "SECURITY_COMPLIANCE" -> 0.9;
            case "SECURITY_RBAC" -> 0.9;
            default -> intent.requiresRoute() ? 0.82 : 0.64;
        };
    }

    private boolean isTestCaseRoute(AgentRuntimeIntentClassification intent) {
        return intent != null && intent.taskDomain() == AgentRuntimeTaskDomain.TMS;
    }


    private List<RouteStepSpec> unitTestRoute() {
        return List.of(
                new RouteStepSpec(
                        "orchestrator-plan",
                        null,
                        "autonomous-developer",
                        AgentTaskWorkspaceRouteRole.ORCHESTRATOR,
                        "Планировщик реализации",
                        "Разбивает задачу на шаги, фиксирует scope и не даёт воркерам выйти за worktree.",
                        List.of("route-plan.md", "implementation-scope.json"),
                        List.of("BUILD", "BACKEND_TEST")
                ),
                new RouteStepSpec(
                        "coverage-analysis",
                        "orchestrator-plan",
                        "test-coverage-analyzer",
                        AgentTaskWorkspaceRouteRole.WORKER,
                        "Анализ покрытия",
                        "Находит пробелы по требованиям, коду и рискам перед генерацией тестов.",
                        List.of("coverage-gap-report.md"),
                        List.of("BACKEND_TEST")
                ),
                new RouteStepSpec(
                        "unit-test-generation",
                        "orchestrator-plan",
                        "self-improving-test-designer",
                        AgentTaskWorkspaceRouteRole.WORKER,
                        "Генерация unit-тестов",
                        "Использует лучшие локальные примеры и создаёт тесты в стиле проекта.",
                        List.of("generated-unit-tests.patch", "test-design-notes.md"),
                        List.of("BACKEND_TEST")
                ),
                new RouteStepSpec(
                        "negative-scenarios",
                        "orchestrator-plan",
                        "adversarial-tester",
                        AgentTaskWorkspaceRouteRole.WORKER,
                        "Негативные и граничные сценарии",
                        "Проверяет, что happy path не оставил необработанные границы и ошибки.",
                        List.of("edge-case-scenarios.md"),
                        List.of("BACKEND_TEST")
                ),
                new RouteStepSpec(
                        "test-review",
                        "unit-test-generation",
                        "test-case-reviewer",
                        AgentTaskWorkspaceRouteRole.REVIEWER,
                        "Ревью тестов",
                        "Проверяет читаемость, устойчивость, отсутствие фиктивных assertions и дубликатов.",
                        List.of("test-review-report.md"),
                        List.of("BACKEND_TEST")
                ),
                new RouteStepSpec(
                        "quality-gate",
                        "test-review",
                        "test-quality-gate",
                        AgentTaskWorkspaceRouteRole.GATE,
                        "Quality gate",
                        "Сводит артефакты, проверки, дефекты, UI proof и retest в финальный вердикт.",
                        List.of("quality-gate-verdict.json"),
                        List.of("BUILD", "BACKEND_TEST", "UI_CODEX_BROWSER")
                )
        );
    }

    private List<RouteStepSpec> codeGenerationRoute() {
        return List.of(
                new RouteStepSpec(
                        "codegen-scope",
                        null,
                        "autonomous-developer",
                        AgentTaskWorkspaceRouteRole.ORCHESTRATOR,
                        "План реализации",
                        "Разбивает user story на безопасные изменения и фиксирует границы: какие файлы можно подготовить как preview и какие проверки обязательны.",
                        List.of("codegen-route-plan.md", "implementation-scope.json"),
                        List.of("BUILD", "BACKEND_TEST")
                ),
                new RouteStepSpec(
                        "api-contract",
                        "codegen-scope",
                        "api-contract",
                        AgentTaskWorkspaceRouteRole.WORKER,
                        "API и DTO",
                        "Готовит DTO, REST endpoint и фрагмент OpenAPI-контракта без применения кода до финального gate.",
                        List.of("api-contract-dto.patch", "rest-controller-endpoint.patch", "openapi-contract-fragment.yaml"),
                        List.of("API_CONTRACT_CHECK", "BACKEND_TEST")
                ),
                new RouteStepSpec(
                        "data-model",
                        "api-contract",
                        "data-model",
                        AgentTaskWorkspaceRouteRole.WORKER,
                        "Модель данных",
                        "Готовит R2DBC entity, SQL/Flyway migration и краткое описание репозитория для новой сущности.",
                        List.of("data-model-entity.patch", "flyway-migration.sql", "repository-contract.md"),
                        List.of("DATABASE_MIGRATION_CHECK", "BACKEND_TEST")
                ),
                new RouteStepSpec(
                        "service-layer",
                        "data-model",
                        "service-layer",
                        AgentTaskWorkspaceRouteRole.WORKER,
                        "Сервисный слой",
                        "Готовит метод сервиса, связывает API с моделью данных и фиксирует бизнес-правила, которые должны покрываться тестами.",
                        List.of("service-layer-method.patch", "business-rules-map.md"),
                        List.of("BACKEND_TEST")
                ),
                new RouteStepSpec(
                        "component-scaffold",
                        "service-layer",
                        "component-scaffold",
                        AgentTaskWorkspaceRouteRole.WORKER,
                        "React-компонент",
                        "Готовит TSX-компонент, hook/types/styles и подсказки интерфейса на русском языке.",
                        List.of("react-component-scaffold.patch", "frontend-state-hook.patch", "component-styles.css"),
                        List.of("FRONTEND_BUILD", "UI_CODEX_BROWSER")
                ),
                new RouteStepSpec(
                        "api-integration-tests",
                        "service-layer",
                        "auto-test-generator",
                        AgentTaskWorkspaceRouteRole.WORKER,
                        "Интеграционные автотесты",
                        "Готовит WebTestClient или близкий локальный формат проверки нового API и позитивного пользовательского пути.",
                        List.of("webtestclient-integration-test.patch", "api-test-coverage.md"),
                        List.of("BACKEND_TEST")
                ),
                new RouteStepSpec(
                        "contract-tests",
                        "api-contract",
                        "contract-test-generator",
                        AgentTaskWorkspaceRouteRole.WORKER,
                        "Контрактные тесты",
                        "Готовит RestAssured/API contract tests на основе OpenAPI и проверяет, что DTO не ломает потребителей.",
                        List.of("restassured-contract-test.patch", "openapi-contract-test-report.md"),
                        List.of("API_CONTRACT_CHECK", "BACKEND_TEST")
                ),
                new RouteStepSpec(
                        "generated-code-review",
                        "component-scaffold",
                        "generated-code-aggregator",
                        AgentTaskWorkspaceRouteRole.REVIEWER,
                        "Сводка сгенерированного кода",
                        "Собирает все patch-preview, показывает затронутые файлы, риски, дубли и то, что будет предложено к merge.",
                        List.of("generated-code-review.md", "safe-diff-summary.md"),
                        List.of("BUILD", "FRONTEND_BUILD")
                ),
                new RouteStepSpec(
                        "quality-gate",
                        "generated-code-review",
                        "test-quality-gate",
                        AgentTaskWorkspaceRouteRole.GATE,
                        "Quality gate",
                        "Блокирует применение кода без evidence, backend/frontend проверок, UI proof и ретеста после найденных ошибок.",
                        List.of("quality-gate-verdict.json"),
                        List.of("BUILD", "BACKEND_TEST", "FRONTEND_BUILD", "UI_CODEX_BROWSER")
                )
        );
    }

    private List<RouteStepSpec> uiUxAuditRoute() {
        return List.of(
                new RouteStepSpec(
                        "ui-user-journey",
                        null,
                        "user-behavior-simulator",
                        AgentTaskWorkspaceRouteRole.ORCHESTRATOR,
                        "Пользовательский сценарий",
                        "Проходит ключевой путь как пользователь: вход на экран, основные действия, навигация, видимые ошибки и точки, где пользователь может застрять.",
                        List.of("ui-user-journey.md", "ui-interaction-trace.json"),
                        List.of("UI_CODEX_BROWSER")
                ),
                new RouteStepSpec(
                        "accessibility-audit",
                        "ui-user-journey",
                        "accessibility-auditor",
                        AgentTaskWorkspaceRouteRole.WORKER,
                        "Проверка доступности",
                        "Проверяет контраст, подписи элементов, клавиатурную навигацию, screen reader hints и базовые a11y-нарушения.",
                        List.of("accessibility-audit-report.md", "a11y-findings.json"),
                        List.of("A11Y_CHECK", "UI_CODEX_BROWSER")
                ),
                new RouteStepSpec(
                        "ux-heuristics",
                        "accessibility-audit",
                        "ux-heuristics-evaluator",
                        AgentTaskWorkspaceRouteRole.REVIEWER,
                        "UX-эвристики",
                        "Оценивает понятность интерфейса по эвристикам: видимость статуса, ошибки, подсказки, предсказуемость и контроль пользователя.",
                        List.of("ux-heuristics-report.md"),
                        List.of("UX_HEURISTICS_CHECK")
                ),
                new RouteStepSpec(
                        "ui-checklist",
                        "ux-heuristics",
                        "hierarchical-checklist-builder",
                        AgentTaskWorkspaceRouteRole.WORKER,
                        "Иерархический чек-лист",
                        "Собирает найденные риски в проверяемый чек-лист: критичные сценарии, edge cases, доступность, ретест и evidence.",
                        List.of("ui-test-checklist.md", "ui-risk-checklist.json"),
                        List.of("UI_CHECKLIST_REVIEW")
                ),
                new RouteStepSpec(
                        "quality-gate",
                        "ui-checklist",
                        "test-quality-gate",
                        AgentTaskWorkspaceRouteRole.GATE,
                        "Quality gate",
                        "Блокирует результат без UI proof, evidence, закрытых дефектов и ретеста после ошибок.",
                        List.of("quality-gate-verdict.json"),
                        List.of("UI_UX_QUALITY_CHECK", "UI_CODEX_BROWSER")
                )
        );
    }

    private List<RouteStepSpec> testCaseRoute() {
        return List.of(
                new RouteStepSpec(
                        "tms-intent-and-context",
                        null,
                        "tms-chat",
                        AgentTaskWorkspaceRouteRole.ORCHESTRATOR,
                        "Разбор задачи по тест-кейсам",
                        "Понимает запрос пользователя, находит нужный проект и готовит контекст для TMS-агентов.",
                        List.of("tms-context.json", "route-plan.md"),
                        List.of("UI_CODEX_BROWSER")
                ),
                new RouteStepSpec(
                        "test-case-draft",
                        "tms-intent-and-context",
                        "test-case-draft-generator",
                        AgentTaskWorkspaceRouteRole.WORKER,
                        "Черновик изменений",
                        "Готовит первичный список тест-кейсов или изменений без сохранения в TMS.",
                        List.of("test-case-draft.json"),
                        List.of("TMS_DRAFT_REVIEW")
                ),
                new RouteStepSpec(
                        "test-case-enrichment",
                        "test-case-draft",
                        "test-case-detail-generator",
                        AgentTaskWorkspaceRouteRole.WORKER,
                        "Детализация тест-кейсов",
                        "Уточняет шаги, ожидаемые результаты, предусловия, приоритеты и данные.",
                        List.of("test-case-details.json"),
                        List.of("TMS_SCHEMA_CHECK")
                ),
                new RouteStepSpec(
                        "test-case-analysis",
                        "test-case-enrichment",
                        "test-case-analyzer",
                        AgentTaskWorkspaceRouteRole.WORKER,
                        "Анализ качества и риска",
                        "Проверяет полноту, дубли, приоритет, теги и возможные пробелы покрытия.",
                        List.of("test-case-analysis.md"),
                        List.of("TMS_QUALITY_CHECK")
                ),
                new RouteStepSpec(
                        "test-case-edit",
                        "test-case-analysis",
                        "multi-agent-editor",
                        AgentTaskWorkspaceRouteRole.WORKER,
                        "Подготовка редактирования",
                        "Формирует безопасный набор изменений, блокировки и план разрешения конфликтов.",
                        List.of("test-case-edit-plan.json"),
                        List.of("TMS_CONFLICT_CHECK")
                ),
                new RouteStepSpec(
                        "test-case-review",
                        "test-case-edit",
                        "test-case-reviewer",
                        AgentTaskWorkspaceRouteRole.REVIEWER,
                        "Ревью тест-кейсов",
                        "Проверяет понятность, проверяемость, отсутствие фиктивных шагов и соответствие требованиям.",
                        List.of("test-case-review-report.md"),
                        List.of("TMS_REVIEW_CHECK")
                ),
                new RouteStepSpec(
                        "test-case-observer",
                        "test-case-review",
                        "test-case-observer-agent",
                        AgentTaskWorkspaceRouteRole.WORKER,
                        "Наблюдение за изменениями",
                        "Фиксирует, какие тест-кейсы меняются, и готовит уведомления для заинтересованных агентов.",
                        List.of("test-case-change-events.json"),
                        List.of("TMS_AUDIT_CHECK")
                ),
                new RouteStepSpec(
                        "quality-gate",
                        "test-case-observer",
                        "test-quality-gate",
                        AgentTaskWorkspaceRouteRole.GATE,
                        "Quality gate",
                        "Не дает сохранить слабый результат без evidence, UI proof и ретеста после ошибок.",
                        List.of("quality-gate-verdict.json"),
                        List.of("TMS_QUALITY_CHECK", "UI_CODEX_BROWSER")
                )
        );
    }

    private List<RouteStepSpec> testCaseCreationRoute() {
        return List.of(
                new RouteStepSpec(
                        "tms-intent-and-context",
                        null,
                        "tms-chat",
                        AgentTaskWorkspaceRouteRole.ORCHESTRATOR,
                        "Разбор требования",
                        "Понимает требование, проект и формат будущего тест-кейса.",
                        List.of("tms-context.json", "route-plan.md"),
                        List.of("UI_CODEX_BROWSER")
                ),
                new RouteStepSpec(
                        "test-case-draft",
                        "tms-intent-and-context",
                        "test-case-draft-generator",
                        AgentTaskWorkspaceRouteRole.WORKER,
                        "Черновик тест-кейса",
                        "Готовит название, цель, предусловия, шаги и ожидаемый результат.",
                        List.of("test-case-draft.json"),
                        List.of("TMS_DRAFT_REVIEW")
                ),
                new RouteStepSpec(
                        "test-case-enrichment",
                        "test-case-draft",
                        "test-case-detail-generator",
                        AgentTaskWorkspaceRouteRole.WORKER,
                        "Детализация тест-кейса",
                        "Уточняет шаги, данные, ожидаемые результаты и приоритет.",
                        List.of("test-case-details.json"),
                        List.of("TMS_SCHEMA_CHECK")
                ),
                new RouteStepSpec(
                        "test-case-generation",
                        "test-case-enrichment",
                        "test-case-generator",
                        AgentTaskWorkspaceRouteRole.WORKER,
                        "Полный тест-кейс",
                        "Собирает черновик и детализацию в готовый к ревью тест-кейс или чек-лист.",
                        List.of("generated-test-case.json"),
                        List.of("TMS_SCHEMA_CHECK")
                ),
                new RouteStepSpec(
                        "test-case-review",
                        "test-case-generation",
                        "test-case-reviewer",
                        AgentTaskWorkspaceRouteRole.REVIEWER,
                        "Ревью тест-кейса",
                        "Проверяет понятность, проверяемость и отсутствие пустых шагов.",
                        List.of("test-case-review-report.md"),
                        List.of("TMS_REVIEW_CHECK")
                ),
                new RouteStepSpec(
                        "quality-gate",
                        "test-case-review",
                        "test-quality-gate",
                        AgentTaskWorkspaceRouteRole.GATE,
                        "Quality gate",
                        "Пропускает создание только после evidence и UI-проверки.",
                        List.of("quality-gate-verdict.json"),
                        List.of("TMS_QUALITY_CHECK", "UI_CODEX_BROWSER")
                )
        );
    }

    private List<RouteStepSpec> testCaseRecommendationsRoute() {
        return List.of(
                new RouteStepSpec(
                        "tms-intent-and-context",
                        null,
                        "tms-chat",
                        AgentTaskWorkspaceRouteRole.ORCHESTRATOR,
                        "Разбор поиска связей",
                        "Понимает тест-кейс, проект и критерии поиска дублей или связанных кейсов.",
                        List.of("tms-context.json", "route-plan.md"),
                        List.of("UI_CODEX_BROWSER")
                ),
                new RouteStepSpec(
                        "test-case-recommendations",
                        "tms-intent-and-context",
                        "test-case-recommendation-agent",
                        AgentTaskWorkspaceRouteRole.WORKER,
                        "Похожие и связанные кейсы",
                        "Находит похожие тест-кейсы, возможные дубли и объясняет причину связи.",
                        List.of("test-case-recommendations.json"),
                        List.of("TMS_RECOMMENDATION_CHECK")
                ),
                new RouteStepSpec(
                        "test-case-pairing",
                        "test-case-recommendations",
                        "test-case-pairing-agent",
                        AgentTaskWorkspaceRouteRole.WORKER,
                        "Пары для регресса",
                        "Строит пары тест-кейсов для регрессионной проверки по зависимостям и риску.",
                        List.of("test-case-pairs.json"),
                        List.of("TMS_PAIRING_CHECK")
                ),
                new RouteStepSpec(
                        "test-case-review",
                        "test-case-pairing",
                        "test-case-reviewer",
                        AgentTaskWorkspaceRouteRole.REVIEWER,
                        "Ревью связей",
                        "Проверяет, что дубли не удаляются автоматически, а рекомендации объяснены.",
                        List.of("test-case-link-review.md"),
                        List.of("TMS_REVIEW_CHECK")
                ),
                new RouteStepSpec(
                        "quality-gate",
                        "test-case-review",
                        "test-quality-gate",
                        AgentTaskWorkspaceRouteRole.GATE,
                        "Quality gate",
                        "Не пропускает результат без evidence, UI proof и понятного финального вывода.",
                        List.of("quality-gate-verdict.json"),
                        List.of("TMS_QUALITY_CHECK", "UI_CODEX_BROWSER")
                )
        );
    }

    private List<RouteStepSpec> testCaseBulkRoute() {
        return List.of(
                new RouteStepSpec(
                        "tms-intent-and-context",
                        null,
                        "tms-chat",
                        AgentTaskWorkspaceRouteRole.ORCHESTRATOR,
                        "Разбор массового изменения",
                        "Понимает группу тест-кейсов, ограничение выборки и опасность массовой правки.",
                        List.of("tms-context.json", "route-plan.md"),
                        List.of("UI_CODEX_BROWSER")
                ),
                new RouteStepSpec(
                        "test-case-bulk-operation",
                        "tms-intent-and-context",
                        "test-case-bulk-operations",
                        AgentTaskWorkspaceRouteRole.WORKER,
                        "План массовой правки",
                        "Готовит список затронутых тест-кейсов и preview изменений без применения.",
                        List.of("bulk-change-preview.json"),
                        List.of("TMS_BULK_PREVIEW_CHECK")
                ),
                new RouteStepSpec(
                        "test-case-observer",
                        "test-case-bulk-operation",
                        "test-case-observer-agent",
                        AgentTaskWorkspaceRouteRole.WORKER,
                        "Аудит изменений",
                        "Фиксирует, что меняется, кому нужно уведомление и какие действия требуют подтверждения.",
                        List.of("test-case-change-events.json"),
                        List.of("TMS_AUDIT_CHECK")
                ),
                new RouteStepSpec(
                        "test-case-review",
                        "test-case-observer",
                        "test-case-reviewer",
                        AgentTaskWorkspaceRouteRole.REVIEWER,
                        "Ревью массовой правки",
                        "Проверяет, что изменения ограничены выбранной группой и не применяются скрыто.",
                        List.of("bulk-change-review.md"),
                        List.of("TMS_REVIEW_CHECK")
                ),
                new RouteStepSpec(
                        "quality-gate",
                        "test-case-review",
                        "test-quality-gate",
                        AgentTaskWorkspaceRouteRole.GATE,
                        "Quality gate",
                        "Требует UI proof и подтверждение перед массовым сохранением.",
                        List.of("quality-gate-verdict.json"),
                        List.of("TMS_QUALITY_CHECK", "UI_CODEX_BROWSER")
                )
        );
    }

    private List<RouteStepSpec> testCaseImpactRoute() {
        return List.of(
                new RouteStepSpec(
                        "tms-intent-and-context",
                        null,
                        "tms-chat",
                        AgentTaskWorkspaceRouteRole.ORCHESTRATOR,
                        "Разбор изменения кода",
                        "Связывает изменение API или кода с проектом и областью тест-кейсов.",
                        List.of("tms-context.json", "route-plan.md"),
                        List.of("UI_CODEX_BROWSER")
                ),
                new RouteStepSpec(
                        "test-case-impact",
                        "tms-intent-and-context",
                        "test-case-impact-agent",
                        AgentTaskWorkspaceRouteRole.WORKER,
                        "Затронутые тест-кейсы",
                        "Определяет, какие тест-кейсы могут измениться из-за кода, и объясняет причину.",
                        List.of("test-case-impact-report.md"),
                        List.of("TMS_IMPACT_CHECK")
                ),
                new RouteStepSpec(
                        "coverage-analysis",
                        "test-case-impact",
                        "test-coverage-analyzer",
                        AgentTaskWorkspaceRouteRole.WORKER,
                        "Пробелы покрытия",
                        "Проверяет требования, код и риски, чтобы найти недостающие проверки.",
                        List.of("coverage-gap-report.md"),
                        List.of("TMS_COVERAGE_CHECK")
                ),
                new RouteStepSpec(
                        "test-case-recommendations",
                        "coverage-analysis",
                        "test-case-recommendation-agent",
                        AgentTaskWorkspaceRouteRole.WORKER,
                        "Рекомендации по кейсам",
                        "Предлагает новые или обновленные тест-кейсы по найденному влиянию.",
                        List.of("test-case-recommendations.json"),
                        List.of("TMS_RECOMMENDATION_CHECK")
                ),
                new RouteStepSpec(
                        "quality-gate",
                        "test-case-recommendations",
                        "test-quality-gate",
                        AgentTaskWorkspaceRouteRole.GATE,
                        "Quality gate",
                        "Проверяет связь результата с изменением кода, evidence и UI proof.",
                        List.of("quality-gate-verdict.json"),
                        List.of("TMS_QUALITY_CHECK", "UI_CODEX_BROWSER")
                )
        );
    }

    private List<RouteStepSpec> testCaseIntegrationRoute() {
        return List.of(
                new RouteStepSpec(
                        "tms-intent-and-context",
                        null,
                        "tms-chat",
                        AgentTaskWorkspaceRouteRole.ORCHESTRATOR,
                        "Разбор внешней синхронизации",
                        "Понимает, какие данные тест-кейса нужно отправить наружу и какие разрешения нужны.",
                        List.of("tms-context.json", "external-sync-plan.md"),
                        List.of("UI_CODEX_BROWSER")
                ),
                new RouteStepSpec(
                        "test-case-enrichment",
                        "tms-intent-and-context",
                        "test-case-detail-generator",
                        AgentTaskWorkspaceRouteRole.WORKER,
                        "Детализация перед отправкой",
                        "Готовит точные поля тест-кейса, которые могут быть синхронизированы.",
                        List.of("test-case-details.json"),
                        List.of("TMS_SCHEMA_CHECK")
                ),
                new RouteStepSpec(
                        "test-case-review",
                        "test-case-enrichment",
                        "test-case-reviewer",
                        AgentTaskWorkspaceRouteRole.REVIEWER,
                        "Ревью данных отправки",
                        "Проверяет, что наружу не уйдет лишняя или непроверенная информация.",
                        List.of("external-send-review.md"),
                        List.of("TMS_REVIEW_CHECK")
                ),
                new RouteStepSpec(
                        "test-integration",
                        "test-case-review",
                        "test-integration",
                        AgentTaskWorkspaceRouteRole.WORKER,
                        "План интеграции",
                        "Готовит общий preview синхронизации и связывает evidence с Jira/Confluence.",
                        List.of("integration-preview.json"),
                        List.of("EXTERNAL_APPROVAL")
                ),
                new RouteStepSpec(
                        "jira-sync",
                        "test-integration",
                        "agent-jira-integration",
                        AgentTaskWorkspaceRouteRole.WORKER,
                        "Preview Jira",
                        "Показывает, какая задача Jira будет создана или обновлена, без скрытой отправки.",
                        List.of("jira-sync-preview.json"),
                        List.of("EXTERNAL_APPROVAL")
                ),
                new RouteStepSpec(
                        "confluence-sync",
                        "test-integration",
                        "agent-confluence-integration",
                        AgentTaskWorkspaceRouteRole.WORKER,
                        "Preview Confluence",
                        "Показывает, какая страница Confluence будет создана или обновлена, без скрытой публикации.",
                        List.of("confluence-sync-preview.json"),
                        List.of("EXTERNAL_APPROVAL")
                ),
                new RouteStepSpec(
                        "quality-gate",
                        "test-integration",
                        "test-quality-gate",
                        AgentTaskWorkspaceRouteRole.GATE,
                        "Quality gate",
                        "Блокирует внешнюю синхронизацию без разрешения, evidence и UI proof.",
                        List.of("quality-gate-verdict.json"),
                        List.of("TMS_QUALITY_CHECK", "UI_CODEX_BROWSER", "EXTERNAL_APPROVAL")
                )
        );
    }

    private List<RouteStepSpec> testCaseCicdRoute() {
        return List.of(
                new RouteStepSpec(
                        "tms-intent-and-context",
                        null,
                        "tms-chat",
                        AgentTaskWorkspaceRouteRole.ORCHESTRATOR,
                        "Разбор CI/CD проверки",
                        "Понимает, какие тест-кейсы нужно связать с прогоном и какие ограничения есть у внешнего запуска.",
                        List.of("tms-context.json", "cicd-run-plan.md"),
                        List.of("UI_CODEX_BROWSER")
                ),
                new RouteStepSpec(
                        "test-integration",
                        "tms-intent-and-context",
                        "test-integration",
                        AgentTaskWorkspaceRouteRole.WORKER,
                        "План связи с TMS",
                        "Готовит общий preview связи тест-кейсов, набора проверок и будущего CI/CD прогона.",
                        List.of("integration-preview.json"),
                        List.of("EXTERNAL_APPROVAL")
                ),
                new RouteStepSpec(
                        "cicd-run-preview",
                        "test-integration",
                        "agent-cicd-integration",
                        AgentTaskWorkspaceRouteRole.WORKER,
                        "Preview CI/CD запуска",
                        "Показывает, какой пайплайн или webhook будет вызван, какие тесты попадут в прогон и почему запуск требует разрешение.",
                        List.of("cicd-run-preview.json", "cicd-webhook-preview.json"),
                        List.of("TMS_CICD_CHECK", "EXTERNAL_APPROVAL")
                ),
                new RouteStepSpec(
                        "test-run-analytics",
                        "cicd-run-preview",
                        "test-run-analytics",
                        AgentTaskWorkspaceRouteRole.WORKER,
                        "Анализ результатов прогона",
                        "Собирает итог по успешным, упавшим и нестабильным проверкам и связывает результат с тест-кейсами.",
                        List.of("test-run-analytics-report.md"),
                        List.of("TEST_RUN_ANALYTICS_CHECK")
                ),
                new RouteStepSpec(
                        "quality-gate",
                        "test-run-analytics",
                        "test-quality-gate",
                        AgentTaskWorkspaceRouteRole.GATE,
                        "Quality gate",
                        "Блокирует внешний запуск или merge без preview, разрешения, evidence, UI proof и результатов проверки.",
                        List.of("quality-gate-verdict.json"),
                        List.of("TMS_QUALITY_CHECK", "UI_CODEX_BROWSER", "EXTERNAL_APPROVAL")
                )
        );
    }

    private List<RouteStepSpec> testCaseProjectHealthRoute() {
        return List.of(
                new RouteStepSpec(
                        "tms-intent-and-context",
                        null,
                        "tms-chat",
                        AgentTaskWorkspaceRouteRole.ORCHESTRATOR,
                        "Разбор здоровья проекта",
                        "Понимает проект, область тестирования и какие отчеты нужны: статистика, аналитика, долг и оптимизация набора.",
                        List.of("tms-context.json", "project-health-plan.md"),
                        List.of("UI_CODEX_BROWSER")
                ),
                new RouteStepSpec(
                        "project-statistics",
                        "tms-intent-and-context",
                        "project-statistics",
                        AgentTaskWorkspaceRouteRole.WORKER,
                        "Статистика проекта",
                        "Собирает цифры по тест-кейсам, статусам, покрытию, прогону и текущему состоянию TMS-проекта.",
                        List.of("project-test-statistics.json", "project-test-statistics.md"),
                        List.of("TMS_STATISTICS_CHECK")
                ),
                new RouteStepSpec(
                        "project-analytics",
                        "project-statistics",
                        "project-analytics",
                        AgentTaskWorkspaceRouteRole.WORKER,
                        "Аналитика качества",
                        "Объясняет риски, тренды, слабые зоны покрытия и что означает собранная статистика для качества проекта.",
                        List.of("project-quality-analytics.md"),
                        List.of("TMS_ANALYTICS_CHECK")
                ),
                new RouteStepSpec(
                        "test-debt",
                        "project-analytics",
                        "test-debt-analyzer",
                        AgentTaskWorkspaceRouteRole.WORKER,
                        "Тестовый долг",
                        "Находит устаревшие, дублирующиеся, нестабильные и неполные проверки, а также объясняет стоимость долга.",
                        List.of("test-debt-report.md"),
                        List.of("TMS_DEBT_CHECK")
                ),
                new RouteStepSpec(
                        "suite-optimization",
                        "test-debt",
                        "test-suite-optimizer",
                        AgentTaskWorkspaceRouteRole.WORKER,
                        "Оптимизация набора",
                        "Предлагает, какие проверки запускать раньше, какие объединить, какие убрать из быстрых прогонов и почему.",
                        List.of("test-suite-optimization-plan.md"),
                        List.of("TMS_OPTIMIZATION_CHECK")
                ),
                new RouteStepSpec(
                        "quality-gate",
                        "suite-optimization",
                        "test-quality-gate",
                        AgentTaskWorkspaceRouteRole.GATE,
                        "Quality gate",
                        "Проверяет, что выводы подтверждены статистикой, evidence, UI proof и не применяют изменения без явного решения пользователя.",
                        List.of("quality-gate-verdict.json"),
                        List.of("TMS_QUALITY_CHECK", "UI_CODEX_BROWSER")
                )
        );
    }

    private List<RouteStepSpec> testCaseFullRoute() {
        return List.of(
                new RouteStepSpec(
                        "tms-intent-and-context",
                        null,
                        "tms-chat",
                        AgentTaskWorkspaceRouteRole.ORCHESTRATOR,
                        "Разбор сквозной задачи",
                        "Понимает требование, проект, риски, интеграции и ожидаемый итог.",
                        List.of("tms-context.json", "route-plan.md"),
                        List.of("UI_CODEX_BROWSER")
                ),
                new RouteStepSpec(
                        "enhanced-generation",
                        "tms-intent-and-context",
                        "enhanced-test-case-generation",
                        AgentTaskWorkspaceRouteRole.WORKER,
                        "Расширенная генерация",
                        "Генерирует набор тест-кейсов, запускает AI-ревью и проверку похожих кейсов.",
                        List.of("enhanced-test-case-set.json"),
                        List.of("TMS_GENERATION_CHECK")
                ),
                new RouteStepSpec(
                        "coverage-analysis",
                        "enhanced-generation",
                        "test-coverage-analyzer",
                        AgentTaskWorkspaceRouteRole.WORKER,
                        "Покрытие требований",
                        "Проверяет пробелы покрытия по требованиям, коду и рискам.",
                        List.of("coverage-gap-report.md"),
                        List.of("TMS_COVERAGE_CHECK")
                ),
                new RouteStepSpec(
                        "negative-scenarios",
                        "coverage-analysis",
                        "adversarial-tester",
                        AgentTaskWorkspaceRouteRole.WORKER,
                        "Негативные проверки",
                        "Добавляет ошибки, границы и нестандартные входы к набору тестов.",
                        List.of("edge-case-scenarios.md"),
                        List.of("TMS_NEGATIVE_CHECK")
                ),
                new RouteStepSpec(
                        "test-case-review",
                        "negative-scenarios",
                        "test-case-reviewer",
                        AgentTaskWorkspaceRouteRole.REVIEWER,
                        "Ревью набора",
                        "Проверяет понятность, полноту и отсутствие фиктивных шагов.",
                        List.of("test-case-review-report.md"),
                        List.of("TMS_REVIEW_CHECK")
                ),
                new RouteStepSpec(
                        "test-case-recommendations",
                        "test-case-review",
                        "test-case-recommendation-agent",
                        AgentTaskWorkspaceRouteRole.WORKER,
                        "Связанные кейсы",
                        "Находит похожие тест-кейсы и рекомендации для регресса.",
                        List.of("test-case-recommendations.json"),
                        List.of("TMS_RECOMMENDATION_CHECK")
                ),
                new RouteStepSpec(
                        "test-integration",
                        "test-case-recommendations",
                        "test-integration",
                        AgentTaskWorkspaceRouteRole.WORKER,
                        "План интеграций",
                        "Готовит preview внешней синхронизации и связывает evidence.",
                        List.of("integration-preview.json"),
                        List.of("EXTERNAL_APPROVAL")
                ),
                new RouteStepSpec(
                        "jira-sync",
                        "test-integration",
                        "agent-jira-integration",
                        AgentTaskWorkspaceRouteRole.WORKER,
                        "Preview Jira",
                        "Показывает, что будет отправлено в Jira, и требует разрешение.",
                        List.of("jira-sync-preview.json"),
                        List.of("EXTERNAL_APPROVAL")
                ),
                new RouteStepSpec(
                        "confluence-sync",
                        "test-integration",
                        "agent-confluence-integration",
                        AgentTaskWorkspaceRouteRole.WORKER,
                        "Preview Confluence",
                        "Показывает, что будет опубликовано в Confluence, и требует разрешение.",
                        List.of("confluence-sync-preview.json"),
                        List.of("EXTERNAL_APPROVAL")
                ),
                new RouteStepSpec(
                        "quality-gate",
                        "test-integration",
                        "test-quality-gate",
                        AgentTaskWorkspaceRouteRole.GATE,
                        "Quality gate",
                        "Сводит генерацию, риски, покрытие, интеграции, UI proof и retest в финальный вердикт.",
                        List.of("quality-gate-verdict.json"),
                        List.of("TMS_QUALITY_CHECK", "UI_CODEX_BROWSER", "EXTERNAL_APPROVAL")
                )
        );
    }

    private List<RouteStepSpec> testDataOperationsRoute() {
        return List.of(
                new RouteStepSpec(
                        "test-data-scope",
                        null,
                        "test-data-ops-orchestrator",
                        AgentTaskWorkspaceRouteRole.ORCHESTRATOR,
                        "Границы подготовки данных",
                        "Фиксирует цель набора, объем, формат, источники, приватность, read-only режим и критерии качества данных.",
                        List.of("test-data-requirements.md", "test-data-scope.json"),
                        List.of("TEST_DATA_SCOPE_CHECK", "UI_CODEX_BROWSER")
                ),
                new RouteStepSpec(
                        "test-data-dialog",
                        "test-data-scope",
                        "test-data-conversational",
                        AgentTaskWorkspaceRouteRole.WORKER,
                        "Уточнение данных",
                        "Собирает уточнения по полям, ограничениям, распределениям, edge cases и формату выдачи без запуска генерации вслепую.",
                        List.of("test-data-dialogue.md", "test-data-options.json"),
                        List.of("TEST_DATA_REQUIREMENTS_CHECK")
                ),
                new RouteStepSpec(
                        "synthetic-fixtures",
                        "test-data-dialog",
                        "synthetic-data-builder",
                        AgentTaskWorkspaceRouteRole.WORKER,
                        "Моковые сущности",
                        "Готовит реалистичные моковые JSON-данные по схеме или Java-классу, чтобы автотесты получали понятные fixtures.",
                        List.of("synthetic-fixtures.json", "synthetic-data-schema.md"),
                        List.of("SYNTHETIC_FIXTURE_CHECK")
                ),
                new RouteStepSpec(
                        "statistical-data-generation",
                        "synthetic-fixtures",
                        "data-generator",
                        AgentTaskWorkspaceRouteRole.WORKER,
                        "Статистический набор",
                        "Генерирует preview набора, похожего на исходные распределения, и объясняет ограничения качества.",
                        List.of("generated-dataset-preview.json", "data-generation-report.md"),
                        List.of("DATA_DISTRIBUTION_CHECK")
                ),
                new RouteStepSpec(
                        "dp-synthetic-data",
                        "statistical-data-generation",
                        "dp-synthetic-data-generator",
                        AgentTaskWorkspaceRouteRole.WORKER,
                        "DP-синтетика",
                        "Готовит набор с учетом дифференциальной приватности и фиксирует privacy budget, шум и ограничения точности.",
                        List.of("dp-synthetic-dataset.json", "privacy-budget-report.md"),
                        List.of("DIFFERENTIAL_PRIVACY_CHECK", "PRIVACY_BUDGET_REVIEW")
                ),
                new RouteStepSpec(
                        "masked-subset-preview",
                        "dp-synthetic-data",
                        "data-subset-masker",
                        AgentTaskWorkspaceRouteRole.WORKER,
                        "Preview маскирования PII",
                        "Готовит SQL/preview репрезентативного подмножества и показывает, какие PII-поля будут обезличены.",
                        List.of("masked-subset-preview.sql", "pii-masking-report.md"),
                        List.of("PII_MASKING_CHECK", "DB_WRITE_APPROVAL")
                ),
                new RouteStepSpec(
                        "rag-test-data",
                        "masked-subset-preview",
                        "rag-test-data-generator",
                        AgentTaskWorkspaceRouteRole.WORKER,
                        "RAG-сценарии",
                        "Генерирует неоднозначные, шумные, multi-turn и out-of-knowledge-base запросы для проверки RAG-систем.",
                        List.of("rag-test-data-set.json", "rag-coverage-scenarios.md"),
                        List.of("RAG_TEST_DATA_CHECK")
                ),
                new RouteStepSpec(
                        "test-data-binding",
                        "rag-test-data",
                        "test-data-binding",
                        AgentTaskWorkspaceRouteRole.WORKER,
                        "Привязка данных к тестам",
                        "Связывает подготовленные данные с тест-кейсами, автотестами, окружениями и нужными параметрами запуска.",
                        List.of("test-data-bindings.json", "environment-data-map.md"),
                        List.of("TEST_DATA_BINDING_CHECK")
                ),
                new RouteStepSpec(
                        "data-quality-summary",
                        "test-data-binding",
                        "data-summarizer",
                        AgentTaskWorkspaceRouteRole.REVIEWER,
                        "Сводка качества данных",
                        "Агрегирует распределения, объемы, пропуски, приватность и покрытие edge cases в короткую проверяемую сводку.",
                        List.of("test-data-quality-summary.json", "test-data-quality-report.md"),
                        List.of("DATA_QUALITY_SUMMARY_CHECK")
                ),
                new RouteStepSpec(
                        "data-quality-chart",
                        "data-quality-summary",
                        "chart-generator",
                        AgentTaskWorkspaceRouteRole.WORKER,
                        "Диаграмма распределения",
                        "Готовит Mermaid/Chart preview распределений и покрытия, чтобы пользователь видел перекосы до применения данных.",
                        List.of("test-data-distribution-chart.mmd", "test-data-chart-summary.md"),
                        List.of("DATA_VISUALIZATION_CHECK")
                ),
                new RouteStepSpec(
                        "test-data-flow-diagram",
                        "data-quality-chart",
                        "mermaid-diagram-generator",
                        AgentTaskWorkspaceRouteRole.WORKER,
                        "Схема потока данных",
                        "Показывает, откуда берутся данные, где они маскируются, как попадают в тесты и какие gate нужны перед применением.",
                        List.of("test-data-flow-diagram.mmd", "test-data-flow-map.md"),
                        List.of("DATA_FLOW_DIAGRAM_CHECK")
                ),
                new RouteStepSpec(
                        "quality-gate",
                        "test-data-flow-diagram",
                        "test-quality-gate",
                        AgentTaskWorkspaceRouteRole.GATE,
                        "Quality gate",
                        "Блокирует результат без требований, masking proof, privacy review, UI proof, закрытых дефектов и ретеста после ошибок.",
                        List.of("quality-gate-verdict.json"),
                        List.of("TEST_DATA_QUALITY_CHECK", "PII_MASKING_CHECK", "UI_CODEX_BROWSER")
                )
        );
    }

    private List<RouteStepSpec> portfolioStrategyRoute() {
        return List.of(
                new RouteStepSpec(
                        "portfolio-strategy-scope",
                        null,
                        "executive-governor",
                        AgentTaskWorkspaceRouteRole.ORCHESTRATOR,
                        "Границы стратегического анализа",
                        "Фиксирует бизнес-цель, список проектов, период анализа, ограничения read-only режима и какие решения нельзя принимать без gate.",
                        List.of("portfolio-strategy-scope.md", "business-goal-routing.json"),
                        List.of("PORTFOLIO_SCOPE_CHECK", "UI_CODEX_BROWSER")
                ),
                new RouteStepSpec(
                        "jira-cycle-metrics",
                        "portfolio-strategy-scope",
                        "jira-metrics-fetcher",
                        AgentTaskWorkspaceRouteRole.WORKER,
                        "Jira cycle time",
                        "Собирает метрики жизненного цикла задач, cycle time, lead time и узкие места процесса без изменения Jira.",
                        List.of("jira-cycle-time-metrics.json", "jira-flow-report.md"),
                        List.of("JIRA_METRICS_CHECK")
                ),
                new RouteStepSpec(
                        "git-pr-metrics",
                        "jira-cycle-metrics",
                        "git-metrics-fetcher",
                        AgentTaskWorkspaceRouteRole.WORKER,
                        "Git PR метрики",
                        "Собирает PR throughput, review latency, размер изменений и риск накопления незавершенной работы.",
                        List.of("git-pr-metrics.json", "git-review-flow.md"),
                        List.of("GIT_METRICS_CHECK")
                ),
                new RouteStepSpec(
                        "cicd-dora-metrics",
                        "git-pr-metrics",
                        "cicd-metrics-fetcher",
                        AgentTaskWorkspaceRouteRole.WORKER,
                        "CI/CD и DORA",
                        "Собирает DORA, частоту деплоя, change failure rate, MTTR и стабильность пайплайнов без внешнего запуска.",
                        List.of("cicd-dora-metrics.json", "deployment-flow-report.md"),
                        List.of("CICD_METRICS_CHECK", "EXTERNAL_APPROVAL")
                ),
                new RouteStepSpec(
                        "cloud-cost-metrics",
                        "cicd-dora-metrics",
                        "cloud-cost-fetcher",
                        AgentTaskWorkspaceRouteRole.WORKER,
                        "Cloud cost",
                        "Собирает затраты облака, основные cost drivers и зоны возможной оптимизации без изменения инфраструктуры.",
                        List.of("cloud-cost-metrics.json", "cloud-cost-drivers.md"),
                        List.of("CLOUD_COST_CHECK", "EXTERNAL_APPROVAL")
                ),
                new RouteStepSpec(
                        "runtime-health-metrics",
                        "cloud-cost-metrics",
                        "metrics-fetcher",
                        AgentTaskWorkspaceRouteRole.WORKER,
                        "Runtime метрики",
                        "Собирает CPU, memory, latency и другие системные метрики для связи качества, стоимости и стабильности.",
                        List.of("runtime-health-metrics.json", "runtime-risk-summary.md"),
                        List.of("RUNTIME_METRICS_CHECK")
                ),
                new RouteStepSpec(
                        "engineering-velocity",
                        "runtime-health-metrics",
                        "engineering-velocity-governor",
                        AgentTaskWorkspaceRouteRole.REVIEWER,
                        "Скорость разработки",
                        "Объединяет SDLC, Jira, Git и CI/CD метрики в отчет по скорости разработки и главным ограничениям процесса.",
                        List.of("engineering-velocity-report.md", "sdlc-bottleneck-map.json"),
                        List.of("ENGINEERING_VELOCITY_CHECK")
                ),
                new RouteStepSpec(
                        "bug-patterns",
                        "engineering-velocity",
                        "bug-pattern-detector",
                        AgentTaskWorkspaceRouteRole.WORKER,
                        "Паттерны багов",
                        "Кластеризует историю багов и показывает системные темы, которые повторно создают риск для пользователей.",
                        List.of("bug-pattern-clusters.json", "bug-pattern-report.md"),
                        List.of("BUG_PATTERN_CHECK")
                ),
                new RouteStepSpec(
                        "defect-trends",
                        "bug-patterns",
                        "defect-trend-miner",
                        AgentTaskWorkspaceRouteRole.WORKER,
                        "Тренды дефектов",
                        "Находит тренды дефектов, общие первопричины и зоны продукта, где проблемы накапливаются быстрее всего.",
                        List.of("defect-trend-map.json", "defect-trend-report.md"),
                        List.of("DEFECT_TREND_CHECK")
                ),
                new RouteStepSpec(
                        "defect-economics",
                        "defect-trends",
                        "defect-economics-modeler",
                        AgentTaskWorkspaceRouteRole.WORKER,
                        "Экономика дефектов",
                        "Оценивает стоимость исправления, стоимость бездействия и финансовый риск главных классов дефектов.",
                        List.of("defect-economics-model.json", "defect-cost-report.md"),
                        List.of("DEFECT_ECONOMICS_CHECK")
                ),
                new RouteStepSpec(
                        "user-feedback-fetch",
                        "defect-economics",
                        "user-feedback-fetcher",
                        AgentTaskWorkspaceRouteRole.WORKER,
                        "Сбор фидбека",
                        "Собирает негативный фидбек, пробелы в знаниях и пользовательские сигналы для продуктовой стратегии.",
                        List.of("user-feedback-sample.json", "knowledge-gap-feedback.md"),
                        List.of("USER_FEEDBACK_FETCH_CHECK")
                ),
                new RouteStepSpec(
                        "user-feedback-clusters",
                        "user-feedback-fetch",
                        "user-feedback-clusterer",
                        AgentTaskWorkspaceRouteRole.WORKER,
                        "Темы фидбека",
                        "Кластеризует пользовательский фидбек по темам, влиянию и частоте, чтобы связать его с метриками качества.",
                        List.of("user-feedback-clusters.json", "feedback-theme-report.md"),
                        List.of("USER_FEEDBACK_CLUSTER_CHECK")
                ),
                new RouteStepSpec(
                        "federated-insights",
                        "user-feedback-clusters",
                        "federated-insights",
                        AgentTaskWorkspaceRouteRole.REVIEWER,
                        "Федеративный отчет",
                        "Сравнивает качество и скорость по проектам, соединяя engineering, cost, defects и feedback в единый отчет.",
                        List.of("federated-quality-insights.md", "cross-project-metrics.json"),
                        List.of("FEDERATED_INSIGHTS_CHECK")
                ),
                new RouteStepSpec(
                        "feature-gap-analysis",
                        "federated-insights",
                        "feature-gap-analyzer",
                        AgentTaskWorkspaceRouteRole.WORKER,
                        "Feature gap",
                        "Сравнивает продукт с конкурентом и показывает, какие пробелы стоит закрывать с учетом качества и ROI.",
                        List.of("feature-gap-analysis.md", "competitor-gap-map.json"),
                        List.of("FEATURE_GAP_CHECK")
                ),
                new RouteStepSpec(
                        "product-portfolio-strategy",
                        "feature-gap-analysis",
                        "product-portfolio-strategist",
                        AgentTaskWorkspaceRouteRole.REVIEWER,
                        "Продуктовая стратегия",
                        "Объединяет фидбек, feature gap, качество и cost drivers в продуктовые варианты действий.",
                        List.of("product-portfolio-strategy.md", "portfolio-options.json"),
                        List.of("PRODUCT_STRATEGY_CHECK")
                ),
                new RouteStepSpec(
                        "roi-synthesis",
                        "product-portfolio-strategy",
                        "roi-synthesizer",
                        AgentTaskWorkspaceRouteRole.REVIEWER,
                        "ROI и рекомендации",
                        "Считает ROI вариантов, связывает финансовые, инженерные и продуктовые метрики и выделяет лучшие инвестиции.",
                        List.of("roi-synthesis-report.md", "initiative-roi-scorecard.json"),
                        List.of("ROI_SYNTHESIS_CHECK")
                ),
                new RouteStepSpec(
                        "sprint-plan",
                        "roi-synthesis",
                        "sprint-planner",
                        AgentTaskWorkspaceRouteRole.WORKER,
                        "Фокус спринта",
                        "Переводит паттерны багов, тренды дефектов и ROI в практичный фокус ближайшего спринта.",
                        List.of("sprint-focus-plan.md", "sprint-risk-map.json"),
                        List.of("SPRINT_PLAN_CHECK")
                ),
                new RouteStepSpec(
                        "strategic-initiative-plan",
                        "sprint-plan",
                        "strategic-initiative-planner",
                        AgentTaskWorkspaceRouteRole.REVIEWER,
                        "План инициатив",
                        "Формирует квартальный план инициатив с приоритетами, зависимостями, владельцами и ожидаемым эффектом.",
                        List.of("quarterly-initiative-plan.md", "strategic-initiative-roadmap.json"),
                        List.of("STRATEGIC_INITIATIVE_CHECK")
                ),
                new RouteStepSpec(
                        "quality-gate",
                        "strategic-initiative-plan",
                        "test-quality-gate",
                        AgentTaskWorkspaceRouteRole.GATE,
                        "Quality gate",
                        "Блокирует принятие стратегии без метрик, evidence, UI proof, закрытых дефектов и ретеста после ошибок.",
                        List.of("quality-gate-verdict.json"),
                        List.of("PORTFOLIO_STRATEGY_QUALITY_CHECK", "UI_CODEX_BROWSER", "EXTERNAL_APPROVAL")
                )
        );
    }

    private List<RouteStepSpec> architectureHealthRoute() {
        return List.of(
                new RouteStepSpec(
                        "architecture-health-scope",
                        null,
                        "architectural-health-governor",
                        AgentTaskWorkspaceRouteRole.ORCHESTRATOR,
                        "Границы архитектурного аудита",
                        "Фиксирует цель аудита, область проекта, read-only режим и критерии архитектурного здоровья.",
                        List.of("architecture-health-scope.md", "architecture-health-context.json"),
                        List.of("ARCHITECTURE_SCOPE_CHECK", "UI_CODEX_BROWSER")
                ),
                new RouteStepSpec(
                        "maintenance-scan",
                        "architecture-health-scope",
                        "autonomous-maintenance",
                        AgentTaskWorkspaceRouteRole.WORKER,
                        "Сканирование техдолга",
                        "Собирает первичный список зон техдолга и подозрительных мест без изменения кода.",
                        List.of("maintenance-findings.md", "technical-debt-candidates.json"),
                        List.of("MAINTENANCE_SCAN_CHECK")
                ),
                new RouteStepSpec(
                        "git-change-map",
                        "maintenance-scan",
                        "git-inspector",
                        AgentTaskWorkspaceRouteRole.WORKER,
                        "Карта изменений Git",
                        "Определяет измененные файлы и связывает их с областью архитектурного анализа.",
                        List.of("git-change-map.md", "changed-files-impact.json"),
                        List.of("GIT_CHANGE_MAP_CHECK")
                ),
                new RouteStepSpec(
                        "code-structure-parse",
                        "git-change-map",
                        "code-parser",
                        AgentTaskWorkspaceRouteRole.WORKER,
                        "Структура кода",
                        "Парсит ключевые Java-файлы, публичные методы и владение изменениями для дальнейшего анализа.",
                        List.of("code-structure-map.json", "public-methods-blame.md"),
                        List.of("CODE_STRUCTURE_CHECK")
                ),
                new RouteStepSpec(
                        "dependency-graph-build",
                        "code-structure-parse",
                        "dependency-graph-builder",
                        AgentTaskWorkspaceRouteRole.WORKER,
                        "Граф зависимостей сборки",
                        "Строит граф зависимостей из файлов сборки и отмечает рискованные связи.",
                        List.of("dependency-graph.json", "dependency-risk-map.md"),
                        List.of("DEPENDENCY_GRAPH_CHECK")
                ),
                new RouteStepSpec(
                        "knowledge-dependency-map",
                        "dependency-graph-build",
                        "dependency-graph",
                        AgentTaskWorkspaceRouteRole.WORKER,
                        "Граф знаний зависимостей",
                        "Готовит представление зависимостей для базы знаний и объясняет ключевые связи между модулями.",
                        List.of("knowledge-dependency-map.cypher", "dependency-graph-summary.md"),
                        List.of("KNOWLEDGE_DEPENDENCY_CHECK")
                ),
                new RouteStepSpec(
                        "architecture-drift",
                        "knowledge-dependency-map",
                        "arch-consistency-mapper",
                        AgentTaskWorkspaceRouteRole.WORKER,
                        "Архитектурные отклонения",
                        "Сравнивает текущий код с целевой архитектурой и отмечает нарушения слоев, границ и зависимостей.",
                        List.of("architecture-drift-report.md", "architecture-drift-map.json"),
                        List.of("ARCH_CONSISTENCY_CHECK")
                ),
                new RouteStepSpec(
                        "component-impact",
                        "architecture-drift",
                        "impact-analyzer",
                        AgentTaskWorkspaceRouteRole.WORKER,
                        "Влияние на компоненты",
                        "Определяет, какие компоненты и тестовые зоны могут быть затронуты изменениями и архитектурными отклонениями.",
                        List.of("component-impact-report.md", "impacted-components.json"),
                        List.of("COMPONENT_IMPACT_CHECK")
                ),
                new RouteStepSpec(
                        "code-quality-risk",
                        "component-impact",
                        "code-quality-impact-estimator",
                        AgentTaskWorkspaceRouteRole.WORKER,
                        "Риск качества кода",
                        "Оценивает риск регрессии и техдолга по статическим метрикам, истории дефектов и измененным областям.",
                        List.of("code-quality-risk-score.json", "regression-risk-report.md"),
                        List.of("CODE_QUALITY_RISK_CHECK")
                ),
                new RouteStepSpec(
                        "performance-bottlenecks",
                        "code-quality-risk",
                        "performance-bottleneck-finder",
                        AgentTaskWorkspaceRouteRole.WORKER,
                        "Узкие места производительности",
                        "Ищет известные performance-антипаттерны, например N+1, лишние циклы и дорогие вызовы.",
                        List.of("performance-bottlenecks.md", "performance-antipatterns.json"),
                        List.of("PERFORMANCE_BOTTLENECK_CHECK")
                ),
                new RouteStepSpec(
                        "performance-forecast",
                        "performance-bottlenecks",
                        "performance-predictor",
                        AgentTaskWorkspaceRouteRole.WORKER,
                        "Прогноз производительности",
                        "Оценивает вероятное влияние изменений на latency, CPU, memory и емкость системы.",
                        List.of("performance-forecast.json", "capacity-risk-report.md"),
                        List.of("PERFORMANCE_FORECAST_CHECK")
                ),
                new RouteStepSpec(
                        "refactoring-diff-preview",
                        "performance-forecast",
                        "code-refactoring",
                        AgentTaskWorkspaceRouteRole.WORKER,
                        "Preview refactoring diff",
                        "Готовит безопасный preview возможного diff-патча без применения изменений в код.",
                        List.of("refactoring-diff-preview.patch", "refactoring-diff-notes.md"),
                        List.of("REFACTORING_DIFF_PREVIEW_CHECK")
                ),
                new RouteStepSpec(
                        "refactoring-strategy",
                        "refactoring-diff-preview",
                        "refactoring-strategist",
                        AgentTaskWorkspaceRouteRole.REVIEWER,
                        "Стратегия рефакторинга",
                        "Группирует findings в понятные инициативы рефакторинга с риском, выгодой и порядком выполнения.",
                        List.of("refactoring-strategy.md", "refactoring-initiatives.json"),
                        List.of("REFACTORING_STRATEGY_CHECK")
                ),
                new RouteStepSpec(
                        "architecture-verdict",
                        "refactoring-strategy",
                        "architecture-review-synthesizer",
                        AgentTaskWorkspaceRouteRole.REVIEWER,
                        "Архитектурный вердикт",
                        "Собирает отчеты зависимостей, drift, impact, качества и производительности в единый архитектурный вывод.",
                        List.of("architecture-verdict.md", "architecture-risk-register.json"),
                        List.of("ARCHITECTURE_VERDICT_CHECK")
                ),
                new RouteStepSpec(
                        "prioritized-backlog",
                        "architecture-verdict",
                        "prioritization",
                        AgentTaskWorkspaceRouteRole.REVIEWER,
                        "Приоритетный backlog",
                        "Превращает архитектурный вердикт в приоритетный backlog с быстрыми победами, рисками и зависимостями.",
                        List.of("prioritized-architecture-backlog.md", "architecture-roadmap.json"),
                        List.of("ARCHITECTURE_PRIORITIZATION_CHECK")
                ),
                new RouteStepSpec(
                        "quality-gate",
                        "prioritized-backlog",
                        "test-quality-gate",
                        AgentTaskWorkspaceRouteRole.GATE,
                        "Quality gate",
                        "Блокирует результат без архитектурного verdict, evidence, UI proof, закрытых дефектов и ретеста после ошибок.",
                        List.of("quality-gate-verdict.json"),
                        List.of("ARCHITECTURE_HEALTH_QUALITY_CHECK", "UI_CODEX_BROWSER")
                )
        );
    }

    private List<RouteStepSpec> bugTriageRoute() {
        return List.of(
                new RouteStepSpec(
                        "bug-triage-scope",
                        null,
                        "incident-commander",
                        AgentTaskWorkspaceRouteRole.ORCHESTRATOR,
                        "План разбора бага",
                        "Фиксирует границы triage: какой симптом проверяем, какие логи и артефакты нужны, что нельзя менять без workspace и gate.",
                        List.of("bug-triage-plan.md", "bug-triage-scope.json"),
                        List.of("BUG_TRIAGE_SCOPE_CHECK", "UI_CODEX_BROWSER")
                ),
                new RouteStepSpec(
                        "bug-report-summary",
                        "bug-triage-scope",
                        "bug-report-summarizer",
                        AgentTaskWorkspaceRouteRole.WORKER,
                        "Структура баг-репорта",
                        "Преобразует сырой баг-репорт в понятную структуру: симптомы, окружение, шаги, ожидаемый и фактический результат.",
                        List.of("bug-report-summary.md", "bug-report-structured.json"),
                        List.of("BUG_REPORT_STRUCTURE_CHECK")
                ),
                new RouteStepSpec(
                        "bug-duplicate-scan",
                        "bug-report-summary",
                        "bug-duplicate-detector",
                        AgentTaskWorkspaceRouteRole.WORKER,
                        "Поиск дублей",
                        "Ищет похожие баги и объясняет, какие признаки совпадают, а какие отличают текущий дефект.",
                        List.of("duplicate-bug-candidates.json", "duplicate-analysis.md"),
                        List.of("BUG_DUPLICATE_CHECK")
                ),
                new RouteStepSpec(
                        "bug-report-enhancement",
                        "bug-duplicate-scan",
                        "bug-report-enhancer",
                        AgentTaskWorkspaceRouteRole.WORKER,
                        "Улучшение описания бага",
                        "Добавляет недостающий контекст, влияние на пользователя, severity, evidence map и понятное описание для дальнейшей работы.",
                        List.of("enhanced-bug-report.md", "bug-evidence-map.json"),
                        List.of("BUG_REPORT_ENRICHMENT_CHECK")
                ),
                new RouteStepSpec(
                        "bug-repro-preview",
                        "bug-report-enhancement",
                        "bug-repro-script-generator",
                        AgentTaskWorkspaceRouteRole.WORKER,
                        "Preview воспроизведения",
                        "Готовит воспроизводимые шаги и RestAssured/API repro test как preview без применения тестового кода.",
                        List.of("repro-steps.md", "bug-repro-restassured-test.patch"),
                        List.of("BUG_REPRO_PREVIEW_CHECK", "BACKEND_TEST")
                ),
                new RouteStepSpec(
                        "root-cause-analysis",
                        "bug-repro-preview",
                        "root-cause-analyzer",
                        AgentTaskWorkspaceRouteRole.REVIEWER,
                        "Гипотеза первопричины",
                        "Связывает симптом, логи, diff, trace и repro с наиболее вероятной причиной дефекта.",
                        List.of("root-cause-analysis.md", "failure-evidence.json"),
                        List.of("ROOT_CAUSE_EVIDENCE_CHECK")
                ),
                new RouteStepSpec(
                        "quality-gate",
                        "root-cause-analysis",
                        "test-quality-gate",
                        AgentTaskWorkspaceRouteRole.GATE,
                        "Quality gate",
                        "Блокирует результат без структурированного баг-репорта, evidence, UI proof, закрытых дефектов и ретеста после ошибок.",
                        List.of("quality-gate-verdict.json"),
                        List.of("BUG_TRIAGE_QUALITY_CHECK", "UI_CODEX_BROWSER")
                )
        );
    }

    private List<RouteStepSpec> securityRbacRoute() {
        return List.of(
                new RouteStepSpec(
                        "security-policy-scope",
                        null,
                        "policy-guardian",
                        AgentTaskWorkspaceRouteRole.ORCHESTRATOR,
                        "Границы security-проверки",
                        "Фиксирует область проверки доступа, ограничения read-only режима и правила, которые нельзя менять без gate.",
                        List.of("security-policy-scope.md"),
                        List.of("SECURITY_POLICY_CHECK", "UI_CODEX_BROWSER")
                ),
                new RouteStepSpec(
                        "rbac-extraction",
                        "security-policy-scope",
                        "rbac-extractor",
                        AgentTaskWorkspaceRouteRole.WORKER,
                        "Извлечение RBAC/ACL",
                        "Извлекает правила ролей, разрешений и ACL из измененного кода или описания API.",
                        List.of("rbac-rules.json", "acl-map.md"),
                        List.of("RBAC_EXTRACTION_CHECK")
                ),
                new RouteStepSpec(
                        "auth-risk-analysis",
                        "rbac-extraction",
                        "auth-risk-detector",
                        AgentTaskWorkspaceRouteRole.WORKER,
                        "Риски авторизации",
                        "Ищет опасные комбинации прав, обходы доступа, IDOR-риск и роли с лишними разрешениями.",
                        List.of("auth-risk-report.md"),
                        List.of("AUTH_RISK_CHECK")
                ),
                new RouteStepSpec(
                        "sast-scan",
                        "auth-risk-analysis",
                        "sast",
                        AgentTaskWorkspaceRouteRole.WORKER,
                        "SAST проверка",
                        "Проверяет измененный Java-код на security-антипаттерны и уязвимости, связанные с доступом.",
                        List.of("sast-security-findings.json"),
                        List.of("SAST_CHECK")
                ),
                new RouteStepSpec(
                        "auth-test-build",
                        "sast-scan",
                        "auth-test-builder",
                        AgentTaskWorkspaceRouteRole.WORKER,
                        "Preview тестов авторизации",
                        "Готовит RestAssured/API проверки для найденных RBAC/ACL правил без применения кода без gate.",
                        List.of("auth-restassured-tests.patch"),
                        List.of("AUTH_TEST_PREVIEW_CHECK")
                ),
                new RouteStepSpec(
                        "idor-fuzzing",
                        "auth-test-build",
                        "fuzzing-test-generator",
                        AgentTaskWorkspaceRouteRole.WORKER,
                        "IDOR fuzzing",
                        "Готовит негативные проверки, которые симулируют попытку доступа к чужим данным или объектам.",
                        List.of("idor-fuzzing-test.patch"),
                        List.of("FUZZING_TEST_PREVIEW_CHECK")
                ),
                new RouteStepSpec(
                        "security-report",
                        "idor-fuzzing",
                        "security-report-aggregator",
                        AgentTaskWorkspaceRouteRole.REVIEWER,
                        "Сводный security-отчет",
                        "Собирает RBAC правила, риски, SAST findings и preview тестов в приоритизированный отчет.",
                        List.of("security-aggregate-report.md"),
                        List.of("SECURITY_REPORT_CHECK")
                ),
                new RouteStepSpec(
                        "quality-gate",
                        "security-report",
                        "test-quality-gate",
                        AgentTaskWorkspaceRouteRole.GATE,
                        "Quality gate",
                        "Блокирует применение тестов или security-выводов без evidence, UI proof и ретеста после ошибок.",
                        List.of("quality-gate-verdict.json"),
                        List.of("SECURITY_QUALITY_CHECK", "UI_CODEX_BROWSER")
                )
        );
    }

    private List<RouteStepSpec> securityComplianceRoute() {
        return List.of(
                new RouteStepSpec(
                        "security-compliance-scope",
                        null,
                        "policy-guardian",
                        AgentTaskWorkspaceRouteRole.ORCHESTRATOR,
                        "Границы compliance-проверки",
                        "Фиксирует область проверки, read-only режим, внешние ограничения и правила, которые нельзя менять без gate.",
                        List.of("security-compliance-scope.md"),
                        List.of("SECURITY_POLICY_CHECK", "UI_CODEX_BROWSER")
                ),
                new RouteStepSpec(
                        "privacy-compliance",
                        "security-compliance-scope",
                        "privacy-compliance-checker",
                        AgentTaskWorkspaceRouteRole.WORKER,
                        "Privacy и PII",
                        "Проверяет обработку персональных данных, GDPR/CCPA риски и нарушения политики конфиденциальности.",
                        List.of("privacy-compliance-report.md", "pii-risk-map.json"),
                        List.of("PRIVACY_COMPLIANCE_CHECK")
                ),
                new RouteStepSpec(
                        "geo-legal-check",
                        "privacy-compliance",
                        "geo-legal-navigator",
                        AgentTaskWorkspaceRouteRole.WORKER,
                        "Гео-правовые риски",
                        "Проверяет, есть ли отличия требований для регионов, например GDPR, CCPA и локальные ограничения хранения данных.",
                        List.of("geo-legal-risk-map.md"),
                        List.of("GEO_LEGAL_CHECK")
                ),
                new RouteStepSpec(
                        "data-contract-check",
                        "geo-legal-check",
                        "data-contract-enforcer",
                        AgentTaskWorkspaceRouteRole.WORKER,
                        "DTO-контракты",
                        "Сравнивает версии DTO и находит ломающие изменения контракта, влияющие на потребителей API.",
                        List.of("data-contract-compatibility.md", "dto-breaking-changes.json"),
                        List.of("DATA_CONTRACT_CHECK")
                ),
                new RouteStepSpec(
                        "sca-compliance",
                        "data-contract-check",
                        "sca-compliance",
                        AgentTaskWorkspaceRouteRole.WORKER,
                        "Проверка зависимостей",
                        "Проверяет лицензии и политики зависимостей, чтобы не пропустить compliance-риск в поставке.",
                        List.of("sca-license-compliance.json", "dependency-compliance-report.md"),
                        List.of("SCA_COMPLIANCE_CHECK")
                ),
                new RouteStepSpec(
                        "dast-preview",
                        "sca-compliance",
                        "dast-test-generator",
                        AgentTaskWorkspaceRouteRole.WORKER,
                        "DAST preview",
                        "Готовит негативные API-проверки для контроллеров без применения тестового кода до финального gate.",
                        List.of("dast-negative-tests.patch"),
                        List.of("DAST_TEST_PREVIEW_CHECK")
                ),
                new RouteStepSpec(
                        "security-log-analysis",
                        "dast-preview",
                        "security-log-analyzer",
                        AgentTaskWorkspaceRouteRole.WORKER,
                        "Security-логи",
                        "Анализирует логи приложения на аномалии, подозрительные попытки доступа и признаки security-проблем.",
                        List.of("security-log-anomalies.md"),
                        List.of("SECURITY_LOG_CHECK")
                ),
                new RouteStepSpec(
                        "security-risk-score",
                        "security-log-analysis",
                        "security-risk-scorer",
                        AgentTaskWorkspaceRouteRole.REVIEWER,
                        "Оценка риска",
                        "Сводит найденные privacy, contract, dependency, DAST и log findings в общий риск-скоринг.",
                        List.of("security-risk-score.json"),
                        List.of("SECURITY_RISK_SCORE_CHECK")
                ),
                new RouteStepSpec(
                        "compliance-report",
                        "security-risk-score",
                        "compliance-report-generator",
                        AgentTaskWorkspaceRouteRole.REVIEWER,
                        "Audit report",
                        "Собирает доказательства в итоговый compliance-отчет, пригодный для ревью и аудита.",
                        List.of("compliance-audit-report.md"),
                        List.of("COMPLIANCE_REPORT_CHECK")
                ),
                new RouteStepSpec(
                        "quality-gate",
                        "compliance-report",
                        "test-quality-gate",
                        AgentTaskWorkspaceRouteRole.GATE,
                        "Quality gate",
                        "Блокирует результат без UI proof, evidence, закрытых дефектов и ретеста после ошибок.",
                        List.of("quality-gate-verdict.json"),
                        List.of("COMPLIANCE_QUALITY_CHECK", "UI_CODEX_BROWSER")
                )
        );
    }

    private List<RouteStepSpec> defaultRoute(AgentTaskRuntimeProfileSnapshot profile) {
        List<String> agents = profile == null || profile.allowedAgentIds().isEmpty()
                ? List.of("autonomous-developer", "test-quality-gate")
                : profile.allowedAgentIds();
        String orchestrator = agents.get(0);
        String gate = agents.stream()
                .filter(agent -> agent.contains("gate") || agent.contains("guardian"))
                .findFirst()
                .orElse(agents.get(agents.size() - 1));
        return List.of(
                new RouteStepSpec(
                        "orchestrator-plan",
                        null,
                        orchestrator,
                        AgentTaskWorkspaceRouteRole.ORCHESTRATOR,
                        "Планировщик",
                        "Выбирает безопасный план выполнения из frozen profile.",
                        List.of("route-plan.md"),
                        List.of("BUILD")
                ),
                new RouteStepSpec(
                        "quality-gate",
                        "orchestrator-plan",
                        gate,
                        AgentTaskWorkspaceRouteRole.GATE,
                        "Quality gate",
                        "Проверяет evidence, checks, дефекты и готовность к merge.",
                        List.of("quality-gate-verdict.json"),
                        List.of("BUILD", "UI_CODEX_BROWSER")
                )
        );
    }


}
