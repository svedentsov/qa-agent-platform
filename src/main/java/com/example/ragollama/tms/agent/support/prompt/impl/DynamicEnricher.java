package com.example.ragollama.tms.agent.support.prompt.impl;

import com.example.ragollama.tms.agent.support.prompt.AbstractPromptEnricher;
import com.example.ragollama.tms.agent.support.prompt.EnrichmentContext;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.*;
import java.util.regex.Pattern;

/**
 * Динамический обогатитель промптов.
 * <p>
 * Анализирует контекст запроса и автоматически добавляет релевантную информацию:
 * - Определяет тип операции и добавляет соответствующие инструкции
 * - Добавляет доменные знания на основе ключевых слов
 * - Предлагает примеры для few-shot learning
 * - Добавляет ограничения и правила валидации
 * <p>
 * Работает в паре с UnifiedTmsAgent для обеспечения адаптивного обогащения.
 */
@Slf4j
@Component
public class DynamicEnricher extends AbstractPromptEnricher {

    // Паттерны для определения типа операции
    private static final Pattern GENERATION_PATTERN = Pattern.compile(
            "(генерир|создай|создать|generate|create|make|новый|new)",
            Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE
    );
    private static final Pattern ANALYSIS_PATTERN = Pattern.compile(
            "(анализ|analysis|анализир|провер|check|evaluate|оцен)",
            Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE
    );
    private static final Pattern REVIEW_PATTERN = Pattern.compile(
            "(ревью|review|качеств|quality|audit|аудит)",
            Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE
    );
    private static final Pattern SIMILARITY_PATTERN = Pattern.compile(
            "(похож|similar|дубликат|duplicate|схожесть)",
            Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE
    );
    private static final Pattern CLUSTERING_PATTERN = Pattern.compile(
            "(кластер|cluster|группир|group|категориз)",
            Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE
    );
    private static final Pattern INTEGRATION_PATTERN = Pattern.compile(
            "(jira|confluence|интеграц|integrat|синхрониз|sync|экспорт|export)",
            Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE
    );

    // Доменные знания
    private static final Map<String, String> DOMAIN_KNOWLEDGE = Map.ofEntries(
            // Тестирование
            Map.entry("test-cases", """
                    ## Контекст тест-кейсов
                    Тест-кейс должен содержать: ID, название, предусловия, шаги, ожидаемый результат.
                    Приоритеты: P0 (критический), P1 (высокий), P2 (средний), P3 (низкий).
                    Статусы: Draft, Active, Deprecated, Archived.
                    
                    Обязательные поля:
                    - ID: уникальный идентификатор (формат: TC-XXX-NNN)
                    - Title: краткое описание (до 100 символов)
                    - Preconditions: условия выполнения
                    - Steps: пронумерованные шаги
                    - Expected Result: ожидаемый результат
                    
                    Опциональные поля:
                    - Tags: категории и метки
                    - Priority: P0-P3
                    - Type: POSITIVE, NEGATIVE, EDGE_CASE, EXPLORATORY
                    - Automation: автоматизирован/ручной
                    """),
            Map.entry("similarity", """
                    ## Анализ схожести
                    Схожесть тест-кейсов оценивается по: названию, описанию, шагам, ожидаемым результатам.
                    Порог схожести > 0.7 указывает на потенциальный дубликат.
                    При схожести > 0.9 рекомендуется объединение.
                    
                    Алгоритм оценки:
                    1. Текстовая схожесть (Jaccard, Levenshtein)
                    2. Семантическая схожесть (embeddings)
                    3. Структурная схожесть (шаги)
                    
                    Веса компонентов:
                    - Название: 0.30
                    - Описание: 0.25
                    - Шаги: 0.30
                    - Ожидаемый результат: 0.15
                    """),
            Map.entry("deduplication", """
                    ## Дедупликация
                    Дубликаты бывают: полные (идентичное содержание), частичные (разные формулировки, одна логика),
                    семантические (разные шаги, тот же сценарий).
                    Рекомендации: объединить, архивировать, оставить как есть.
                    
                    Классификация дубликатов:
                    - EXACT (схожесть > 0.95): идентичное содержание
                    - PARTIAL (схожесть 0.7-0.95): разные формулировки, одна логика
                    - SEMANTIC (схожесть 0.5-0.7): разные шаги, тот же сценарий
                    - UNIQUE (схожесть < 0.5): разные тест-кейсы
                    
                    Действия:
                    - EXACT: архивировать дубликат
                    - PARTIAL: объединить с сохранением метаданных
                    - SEMANTIC: оставить, добавить связь
                    """),
            Map.entry("quality", """
                    ## Качество тест-кейсов
                    Критерии качества: ясность шагов, проверяемость результатов, полнота покрытия,
                    отсутствие избыточности, актуальность.
                    Шкала оценки: 0-100 (низкое < 40, среднее 40-70, высокое > 70).
                    
                    Чек-лист качества:
                    1. Ясность (0-25): понятные формулировки, отсутствие двусмысленности
                    2. Полнота (0-25): все необходимые шаги, данные, условия
                    3. Проверяемость (0-25): чёткие ожидаемые результаты
                    4. Актуальность (0-25): соответствует текущей версии системы
                    
                    Типичные проблемы:
                    - Отсутствие предусловий
                    - Нечёткие ожидаемые результаты
                    - Слишком длинные шаги
                    - Отсутствие тестовых данных
                    """),
            Map.entry("priority", """
                    ## Приоритизация тест-кейсов
                    Факторы: бизнес-критичность, частота использования, риск дефекта,
                    сложность реализации, зависимости.
                    
                    Матрица приоритетов:
                    P0 (Critical):
                    - Smoke/Sanity тесты
                    - Критические бизнес-сценарии
                    - Регрессионные тесты для баг-фиксов
                    
                    P1 (High):
                    - Основные сценарии использования
                    - Интеграционные тесты
                    - Тесты для новых фич
                    
                    P2 (Medium):
                    - Edge cases
                    - Альтернативные сценарии
                    - Negative tests
                    
                    P3 (Low):
                    - Редко используемые функции
                    - Exploratory тесты
                    - Nice-to-have покрытия
                    
                    Формула расчёта:
                    Priority = (BusinessImpact × 0.4) + (UsageFrequency × 0.3) + (RiskScore × 0.3)
                    """),
            Map.entry("templates", """
                    ## Шаблоны тест-кейсов
                    Структура: [ID] Название | Предусловия | Шаги | Ожидаемый результат
                    Типы: позитивные, негативные, граничные, исследовательские.
                    Best practices: один тест-кейс = один сценарий, атомарные шаги.
                    
                    Шаблон позитивного теста:
                    ```
                    TC-XXX-001: [Действие] - [Ожидаемый результат]
                    Предусловия: [Состояние системы]
                    Шаги:
                    1. [Действие 1]
                    2. [Действие 2]
                    Ожидаемый результат: [Результат]
                    ```
                    
                    Шаблон негативного теста:
                    ```
                    TC-XXX-002: [Некорректное действие] - [Ошибка]
                    Предусловия: [Состояние системы]
                    Шаги:
                    1. [Некорректное действие]
                    Ожидаемый результат: [Сообщение об ошибке]
                    ```
                    
                    Шаблон edge case:
                    ```
                    TC-XXX-003: [Граничное условие] - [Результат]
                    Предусловия: [Граничное состояние]
                    Шаги:
                    1. [Действие на границе]
                    Ожидаемый результат: [Корректная обработка]
                    ```
                    """),
            Map.entry("best-practices", """
                    ## Best Practices тестирования
                    - Принцип FIRST: Fast, Independent, Repeatable, Self-validating, Timely
                    - Принцип AAA: Arrange, Act, Assert
                    - Избегать зависимостей между тестами
                    - Использовать data-driven подход для параметризации
                    
                    Принципы написания:
                    1. Один тест - один сценарий
                    2. Атомарные шаги
                    3. Ясные ожидаемые результаты
                    4. Независимость от порядка выполнения
                    5. Воспроизводимость
                    
                    Анти-паттерны:
                    - Слишком длинные тесты (> 20 шагов)
                    - Зависимость от внешних систем
                    - Нечёткие ожидаемые результаты
                    - Дублирование тестовых данных
                    - Отсутствие cleanup
                    
                    Рекомендации по автоматизации:
                    - Page Object Model для UI тестов
                    - Builder Pattern для тестовых данных
                    - Parameterized tests для data-driven
                    - Retry mechanism для flaky tests
                    """),
            // Интеграции
            Map.entry("jira", """
                    ## Интеграция с Jira
                    Поддерживаемые операции: создание задач, синхронизация статусов, привязка тест-кейсов.
                    Маппинг полей: summary, description, priority, status, labels.
                    Связи: test-case -> jira-issue (bidirectional sync).
                    
                    Маппинг приоритетов:
                    - P0 → Blocker/Critical
                    - P1 → Major
                    - P2 → Minor
                    - P3 → Trivial
                    
                    Маппинг статусов:
                    - Draft → Open
                    - Active → In Progress/Verified
                    - Deprecated → Closed
                    - Archived → Resolved
                    
                    Типы связей:
                    - tests: тест-кейс проверяет задачу
                    - validated-by: задача валидирована тестом
                    - blocked-by: тест заблокирован задачей
                    """),
            Map.entry("confluence", """
                    ## Интеграция с Confluence
                    Поддерживаемые операции: импорт тест-кейсов из страниц, экспорт отчётов.
                    Формат страниц: таблицы с колонками (Step, Action, Expected Result).
                    Пространства: TEST, QA, DOCS.
                    
                    Формат импорта:
                    | Step | Action | Expected Result |
                    |------|--------|-----------------|
                    | 1    | ...    | ...             |
                    
                    Формат экспорта отчётов:
                    - Test Execution Report
                    - Coverage Report
                    - Quality Dashboard
                    
                    Макросы:
                    - {test-case} - встраивание тест-кейса
                    - {test-report} - встраивание отчёта
                    - {coverage-matrix} - матрица покрытия
                    """),
            Map.entry("integrations", """
                    ## Интеграции
                    Доступные интеграции: Jira, Confluence, Git, CI/CD.
                    Синхронизация: двусторонняя, по расписанию, по событию.
                    Аутентификация: OAuth 2.0, API Token.
                    
                    Поддерживаемые системы:
                    - Jira (Cloud, Data Center)
                    - Confluence (Cloud, Data Center)
                    - Git (GitHub, GitLab, Bitbucket)
                    - CI/CD (Jenkins, GitLab CI, GitHub Actions)
                    - TestRail, Zephyr, Xray
                    
                    События синхронизации:
                    - OnCreate: при создании тест-кейса
                    - OnUpdate: при обновлении
                    - OnStatusChange: при смене статуса
                    - Scheduled: по расписанию
                    
                    Конфликт resolution:
                    - Source wins: приоритет источнику
                    - Target wins: приоритет приёмнику
                    - Latest wins: приоритет последнему изменению
                    - Manual: ручное разрешение
                    """),
            // Аналитика
            Map.entry("analytics", """
                    ## Аналитика тестирования
                    Метрики: покрытие требований, процент прохождения, время выполнения,
                    количество дефектов, flaky tests.
                    Тренды: улучшение/ухудшение качества, техдолг.
                    
                    Ключевые метрики:
                    - Test Coverage: % требований с тестами
                    - Pass Rate: % успешных прогонов
                    - Defect Detection Rate: % найденных багов
                    - Test Execution Time: среднее время
                    - Flakiness Rate: % нестабильных тестов
                    
                    Дашборды:
                    - Executive Dashboard: высокоуровневые метрики
                    - QA Dashboard: детальная статистика
                    - Sprint Dashboard: метрики спринта
                    - Release Dashboard: готовность к релизу
                    
                    Алерты:
                    - Pass Rate < 80%
                    - Flakiness Rate > 5%
                    - Coverage < 70%
                    - New critical bugs
                    """),
            Map.entry("metrics", """
                    ## Метрики TMS
                    - Test Coverage: % требований с тест-кейсами
                    - Pass Rate: % успешных прогонов
                    - Defect Density: дефекты на 1000 строк кода
                    - Test Execution Time: среднее время прогона
                    - Flakiness Rate: % нестабильных тестов
                    
                    Формулы расчёта:
                    - Test Coverage = (Covered Requirements / Total Requirements) × 100
                    - Pass Rate = (Passed Tests / Total Tests) × 100
                    - Defect Density = (Defects Found / KLOC) × 1000
                    - Flakiness Rate = (Flaky Tests / Total Tests) × 100
                    
                    Тренды:
                    - Week-over-Week: сравнение с прошлой неделей
                    - Sprint-over-Sprint: сравнение со спринтом
                    - Release-over-Release: сравнение с релизом
                    
                    Бенчмарки:
                    - Pass Rate: > 95% (healthy), 80-95% (attention), < 80% (critical)
                    - Coverage: > 80% (good), 60-80% (acceptable), < 60% (poor)
                    - Flakiness: < 2% (good), 2-5% (attention), > 5% (critical)
                    """),
            Map.entry("reports", """
                    ## Отчёты
                    Типы: Executive Summary, Quality Report, Coverage Report, Trend Analysis.
                    Форматы: PDF, HTML, JSON, Excel.
                    Периодичность: daily, weekly, sprint, release.
                    
                    Структура Executive Summary:
                    1. Общая статистика
                    2. Ключевые метрики
                    3. Тренды
                    4. Риски и рекомендации
                    
                    Структура Quality Report:
                    1. Детальная статистика
                    2. Анализ качества тест-кейсов
                    3. Проблемные области
                    4. План улучшений
                    
                    Структура Coverage Report:
                    1. Матрица покрытия
                    2. Непокрытые области
                    3. Приоритеты покрытия
                    4. Рекомендации
                    
                    Экспорт:
                    - PDF: для презентаций
                    - HTML: для веб-просмотра
                    - JSON: для интеграций
                    - Excel: для анализа данных
                    """),
            // Дополнительные домены
            Map.entry("automation", """
                    ## Автоматизация тестов
                    Уровни автоматизации:
                    - Unit: изолированные тесты компонентов
                    - Integration: тесты взаимодействия компонентов
                    - E2E: тесты пользовательских сценариев
                    - API: тесты REST/GraphQL endpoints
                    
                    Критерии для автоматизации:
                    - Частота выполнения: > 5 раз в спринт
                    - Стабильность: низкий риск flakiness
                    - Ценность: высокий ROI
                    - Сложность: умеренная
                    
                    Стек технологий:
                    - UI: Playwright, Cypress, Selenium
                    - API: RestAssured, Postman, Karate
                    - Unit: JUnit 5, TestNG, Mockito
                    - Performance: JMeter, Gatling, k6
                    
                    Best Practices:
                    - Page Object Model
                    - Test Data Builders
                    - Parallel Execution
                    - Retry Mechanisms
                    """),
            Map.entry("test-data", """
                    ## Тестовые данные
                    Типы данных:
                    - Static: фиксированные наборы
                    - Dynamic: генерируемые на лету
                    - Synthetic: искусственные данные
                    - Production-like: анонимизированные прод
                    
                    Стратегии управления:
                    - Centralized: единый репозиторий
                    - Decentralized: данные в тестах
                    - Hybrid: комбинация подходов
                    
                    Генерация данных:
                    - Faker: случайные данные
                    - Builders: паттерн Builder
                    - Factories: фабрики объектов
                    - Templates: шаблоны данных
                    
                    Масскировка PII:
                    - Email: test***@example.com
                    - Phone: +7-XXX-XXX-XX-XX
                    - Name: Test User XXX
                    - Address: Test Address XXX
                    """),
            Map.entry("security-testing", """
                    ## Тестирование безопасности
                    Типы тестов:
                    - SAST: статический анализ кода
                    - DAST: динамический анализ
                    - Penetration: тесты на проникновение
                    - Compliance: проверка соответствия
                    
                    OWASP Top 10:
                    1. Injection (SQL, NoSQL, LDAP)
                    2. Broken Authentication
                    3. Sensitive Data Exposure
                    4. XML External Entities
                    5. Broken Access Control
                    6. Security Misconfiguration
                    7. Cross-Site Scripting (XSS)
                    8. Insecure Deserialization
                    9. Using Components with Known Vulnerabilities
                    10. Insufficient Logging & Monitoring
                    
                    Тест-кейсы безопасности:
                    - Authentication bypass
                    - Authorization bypass
                    - Input validation
                    - Session management
                    - Data protection
                    """),
            Map.entry("performance-testing", """
                    ## Тестирование производительности
                    Типы тестов:
                    - Load: нагрузочное тестирование
                    - Stress: стресс-тестирование
                    - Spike: тестирование пиковых нагрузок
                    - Soak: тестирование на длительность
                    - Volume: тестирование объёмом данных
                    
                    Метрики:
                    - Response Time: время отклика
                    - Throughput: пропускная способность
                    - Latency: задержка
                    - Error Rate: процент ошибок
                    - Resource Utilization: использование ресурсов
                    
                    Инструменты:
                    - JMeter: HTTP/HTTPS нагрузка
                    - Gatling: Scala-based нагрузка
                    - k6: JavaScript-based нагрузка
                    - Locust: Python-based нагрузка
                    
                    Критерии приёмки:
                    - Response Time: < 2s (p95)
                    - Error Rate: < 1%
                    - Throughput: > 100 RPS
                    """)
    );

    // Примеры для few-shot learning
    private static final Map<String, List<String>> FEW_SHOT_EXAMPLES = Map.of(
            "generation", List.of(
                    """
                            Пример генерации тест-кейса:
                            Запрос: "Создай тест-кейс для проверки авторизации"
                            Результат:
                            TC-AUTH-001: Проверка успешной авторизации
                            Предусловия: Пользователь зарегистрирован в системе
                            Шаги:
                            1. Открыть страницу входа
                            2. Ввести корректный email
                            3. Ввести корректный пароль
                            4. Нажать кнопку "Войти"
                            Ожидаемый результат: Пользователь перенаправлен на главную страницу
                            """
            ),
            "similarity", List.of(
                    """
                            Пример анализа схожести:
                            TC-001: "Проверка входа в систему"
                            TC-002: "Тест авторизации пользователя"
                            Результат: Схожесть 0.85 - потенциальный дубликат
                            Рекомендация: Объединить в один тест-кейс с обобщённым названием
                            """
            ),
            "review", List.of(
                    """
                            Пример ревью тест-кейса:
                            TC-003: "Проверка корзины"
                            Оценка качества: 45/100
                            Проблемы:
                            - Отсутствуют предусловия
                            - Шаги не детализированы
                            - Ожидаемый результат не проверяемый
                            Рекомендации: Добавить конкретные данные, указать проверки
                            """
            )
    );

    @Override
    public int getPriority() {
        // Высокий приоритет - выполняется после базового контекста
        return CONTEXT_PRIORITY + 10;
    }

    @Override
    public boolean canEnrich(EnrichmentContext context) {
        // Всегда можем обогатить, если есть запрос или skill
        return context.getUserQuery() != null || context.getSkillName() != null;
    }

    @Override
    public Mono<String> enrich(String prompt, EnrichmentContext context) {
        if (!canEnrich(context)) {
            return Mono.just(prompt);
        }

        StringBuilder enrichment = new StringBuilder();

        // 1. Добавляем инструкции на основе типа операции
        String operationInstructions = determineOperationInstructions(context);
        if (!operationInstructions.isEmpty()) {
            enrichment.append("\n\n## Инструкции для выполнения задачи\n");
            enrichment.append(operationInstructions);
        }

        // 2. Добавляем доменные знания
        String domainKnowledge = extractDomainKnowledge(context);
        if (!domainKnowledge.isEmpty()) {
            enrichment.append("\n\n## Доменные знания\n");
            enrichment.append(domainKnowledge);
        }

        // 3. Добавляем примеры если включены
        if (context.isExamplesEnabled()) {
            String examples = extractExamples(context);
            if (!examples.isEmpty()) {
                enrichment.append("\n\n## Примеры для ориентира\n");
                enrichment.append(examples);
            }
        }

        // 4. Добавляем валидацию результата
        String validationRules = getValidationRules(context);
        if (!validationRules.isEmpty()) {
            enrichment.append("\n\n## Требования к результату\n");
            enrichment.append(validationRules);
        }

        if (enrichment.length() == 0) {
            return Mono.just(prompt);
        }

        log.debug("Dynamic enrichment added {} chars for skill: {}",
                enrichment.length(), context.getSkillName());

        return Mono.just(prompt + enrichment);
    }

    /**
     * Определяет инструкции на основе типа операции.
     */
    private String determineOperationInstructions(EnrichmentContext context) {
        String query = context.getUserQuery();
        if (query == null) {
            query = "";
        }

        StringBuilder instructions = new StringBuilder();

        // На основе типа операции из контекста
        if (context.getOperationType() != null) {
            switch (context.getOperationType()) {
                case GENERATION -> instructions.append("""
                        Ты генерируешь тест-кейсы. Следуй принципам:
                        1. Каждый тест-кейс должен быть атомарным
                        2. Шаги должны быть детальными и воспроизводимыми
                        3. Ожидаемые результаты должны быть проверяемыми
                        4. Указывай приоритет и тип теста
                        """);
                case ANALYSIS -> instructions.append("""
                        Ты анализируешь тест-кейсы. Оцени:
                        1. Качество содержания
                        2. Полноту покрытия
                        3. Соответствие стандартам
                        4. Потенциальные проблемы
                        """);
                case REVIEW -> instructions.append("""
                        Ты проводишь ревью тест-кейсов. Проверь:
                        1. Ясность формулировок
                        2. Полноту шагов
                        3. Корректность ожидаемых результатов
                        4. Соответствие требованиям
                        """);
                case OPTIMIZATION -> instructions.append("""
                        Ты оптимизируешь тест-кейсы. Предложи:
                        1. Улучшения структуры
                        2. Устранение дублирования
                        3. Повышение эффективности
                        """);
                case RECOMMENDATION -> instructions.append("""
                        Ты формируешь рекомендации. Укажи:
                        1. Конкретные действия
                        2. Приоритет выполнения
                        3. Ожидаемый эффект
                        """);
                default -> instructions.append("""
                        Отвечай на вопрос, используя доступный контекст.
                        Будь точным и информативным.
                        """);
            }
        }

        // На основе skill
        String skillName = context.getSkillName();
        if (skillName != null) {
            String skillInstructions = getSkillInstructions(skillName);
            if (!skillInstructions.isEmpty()) {
                instructions.append("\n").append(skillInstructions);
            }
        }

        // На основе ключевых слов в запросе
        if (GENERATION_PATTERN.matcher(query).find()) {
            instructions.append("\nВнимание: это задача на генерацию. Создавай структурированный результат.\n");
        }
        if (SIMILARITY_PATTERN.matcher(query).find()) {
            instructions.append("\nВнимание: это задача на поиск схожести. Сравнивай по смыслу, а не только по тексту.\n");
        }
        if (CLUSTERING_PATTERN.matcher(query).find()) {
            instructions.append("\nВнимание: это задача на кластеризацию. Группируй по семантической близости.\n");
        }
        if (INTEGRATION_PATTERN.matcher(query).find()) {
            instructions.append("\nВнимание: это задача интеграции. Учитывай ограничения внешней системы.\n");
        }

        return instructions.toString();
    }

    /**
     * Возвращает инструкции для конкретного skill.
     */
    private String getSkillInstructions(String skillName) {
        String lower = skillName.toLowerCase();

        if (lower.contains("priority")) {
            return """
                    При определении приоритета учитывай:
                    - Бизнес-критичность функционала
                    - Частоту использования
                    - Риск возникновения дефекта
                    - Зависимости от других тестов
                    """;
        }
        if (lower.contains("review") || lower.contains("quality")) {
            return """
                    При ревью оценивай по критериям:
                    - Ясность (0-25 баллов)
                    - Полнота (0-25 баллов)
                    - Проверяемость (0-25 баллов)
                    - Актуальность (0-25 баллов)
                    """;
        }
        if (lower.contains("tag")) {
            return """
                    При тегировании используй категории:
                    - functional/non-functional
                    - smoke/regression/exploratory
                    - ui/api/database
                    - priority: p0/p1/p2/p3
                    """;
        }
        if (lower.contains("similarity")) {
            return """
                    При поиске схожести сравнивай:
                    - Семантику названия (вес 0.3)
                    - Смысл описания (вес 0.3)
                    - Структуру шагов (вес 0.25)
                    - Ожидаемые результаты (вес 0.15)
                    """;
        }
        if (lower.contains("dedup")) {
            return """
                    При дедупликации классифицируй:
                    - Полный дубликат (схожесть > 0.9)
                    - Частичный дубликат (схожесть 0.7-0.9)
                    - Не дубликат (схожесть < 0.7)
                    """;
        }
        if (lower.contains("cluster")) {
            return """
                    При кластеризации формируй группы:
                    - По функциональным областям
                    - По типам тестирования
                    - По приоритетам
                    - Выделяй выбросы (outliers)
                    """;
        }
        if (lower.contains("generation")) {
            return """
                    При генерации создавай:
                    - Позитивные тесты (happy path)
                    - Негативные тесты (error cases)
                    - Граничные тесты (edge cases)
                    """;
        }
        if (lower.contains("jira")) {
            return """
                    При работе с Jira:
                    - Проверяй существование задачи
                    - Соблюдай маппинг полей
                    - Устанавливай правильные связи
                    """;
        }
        if (lower.contains("confluence")) {
            return """
                    При работе с Confluence:
                    - Используй правильный формат таблиц
                    - Соблюдай структуру страницы
                    - Добавляй метаданные
                    """;
        }

        return "";
    }

    /**
     * Извлекает доменные знания на основе контекста.
     */
    private String extractDomainKnowledge(EnrichmentContext context) {
        Set<String> relevantDomains = new LinkedHashSet<>();

        // Добавляем домены из контекста
        if (context.getKnowledgeDomains() != null) {
            relevantDomains.addAll(context.getKnowledgeDomains());
        }

        // Определяем домены из запроса
        String query = context.getUserQuery();
        if (query != null) {
            String lower = query.toLowerCase();

            if (lower.contains("тест") || lower.contains("test")) relevantDomains.add("test-cases");
            if (lower.contains("похож") || lower.contains("similar")) relevantDomains.add("similarity");
            if (lower.contains("дубликат") || lower.contains("duplicate")) relevantDomains.add("deduplication");
            if (lower.contains("качеств") || lower.contains("quality")) relevantDomains.add("quality");
            if (lower.contains("приоритет") || lower.contains("priority")) relevantDomains.add("priority");
            if (lower.contains("jira")) relevantDomains.add("jira");
            if (lower.contains("confluence")) relevantDomains.add("confluence");
            if (lower.contains("аналитик") || lower.contains("analytics")) relevantDomains.add("analytics");
            if (lower.contains("метрик") || lower.contains("metric")) relevantDomains.add("metrics");
            if (lower.contains("отчёт") || lower.contains("report")) relevantDomains.add("reports");
            if (lower.contains("шаблон") || lower.contains("template")) relevantDomains.add("templates");
        }

        // Добавляем домены из skill
        String skillName = context.getSkillName();
        if (skillName != null) {
            String lower = skillName.toLowerCase();

            if (lower.contains("similarity") || lower.contains("dedup")) relevantDomains.add("similarity");
            if (lower.contains("dedup")) relevantDomains.add("deduplication");
            if (lower.contains("cluster")) relevantDomains.add("analytics");
            if (lower.contains("quality") || lower.contains("review")) relevantDomains.add("quality");
            if (lower.contains("priority")) relevantDomains.add("priority");
            if (lower.contains("generation")) relevantDomains.add("templates");
            if (lower.contains("jira")) relevantDomains.add("jira");
            if (lower.contains("confluence")) relevantDomains.add("confluence");
        }

        // Собираем знания
        StringBuilder knowledge = new StringBuilder();
        for (String domain : relevantDomains) {
            String domainInfo = DOMAIN_KNOWLEDGE.get(domain);
            if (domainInfo != null) {
                knowledge.append(domainInfo).append("\n");
            }
        }

        return knowledge.toString();
    }

    /**
     * Извлекает примеры для few-shot learning.
     */
    private String extractExamples(EnrichmentContext context) {
        List<String> examples = new ArrayList<>();

        // На основе типа операции
        if (context.getOperationType() != null) {
            switch (context.getOperationType()) {
                case GENERATION -> {
                    List<String> genExamples = FEW_SHOT_EXAMPLES.get("generation");
                    if (genExamples != null) examples.addAll(genExamples);
                }
                case ANALYSIS, REVIEW -> {
                    List<String> reviewExamples = FEW_SHOT_EXAMPLES.get("review");
                    if (reviewExamples != null) examples.addAll(reviewExamples);
                }
                default -> {
                }
            }
        }

        // На основе skill
        String skillName = context.getSkillName();
        if (skillName != null) {
            String lower = skillName.toLowerCase();
            if (lower.contains("similarity") || lower.contains("dedup")) {
                List<String> simExamples = FEW_SHOT_EXAMPLES.get("similarity");
                if (simExamples != null) examples.addAll(simExamples);
            }
            if (lower.contains("review") || lower.contains("quality")) {
                List<String> reviewExamples = FEW_SHOT_EXAMPLES.get("review");
                if (reviewExamples != null) examples.addAll(reviewExamples);
            }
            if (lower.contains("generation")) {
                List<String> genExamples = FEW_SHOT_EXAMPLES.get("generation");
                if (genExamples != null) examples.addAll(genExamples);
            }
        }

        return String.join("\n\n", examples);
    }

    /**
     * Возвращает правила валидации результата.
     */
    private String getValidationRules(EnrichmentContext context) {
        StringBuilder rules = new StringBuilder();

        String skillName = context.getSkillName();
        if (skillName != null) {
            String lower = skillName.toLowerCase();

            if (lower.contains("generation")) {
                rules.append("""
                        Результат должен содержать:
                        - Уникальный ID тест-кейса
                        - Чёткое название
                        - Список шагов (минимум 1)
                        - Ожидаемый результат для каждого шага
                        """);
            }
            if (lower.contains("similarity") || lower.contains("dedup")) {
                rules.append("""
                        Результат должен содержать:
                        - Оценку схожести (0-1)
                        - Классификацию (duplicate/potential/unique)
                        - Рекомендацию по действию
                        """);
            }
            if (lower.contains("review") || lower.contains("quality")) {
                rules.append("""
                        Результат должен содержать:
                        - Оценку качества (0-100)
                        - Список выявленных проблем
                        - Конкретные рекомендации по улучшению
                        """);
            }
            if (lower.contains("priority")) {
                rules.append("""
                        Результат должен содержать:
                        - Предлагаемый приоритет (P0-P3)
                        - Обоснование выбора
                        - Факторы, влияющие на приоритет
                        """);
            }
        }

        return rules.toString();
    }
}