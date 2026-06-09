package com.svedentsov.qa.knowledge.agent.catalog;

import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

@Component
public class KnowledgeAgentCatalog {

    private static final List<KnowledgeAgentDefinition> DEFINITIONS = List.of(
            l4("knowledge-analytics-decomposition-orchestrator", "Главный оркестратор полной декомпозиции аналитики", "План выполнения декомпозиции", "Координирует полный конвейер декомпозиции аналитики: разбор структуры, извлечение специалистами, ревью, quality gate и передачу в тестовую модель.", true),
            l4("analysis-fragment-assembly-orchestrator", "Собирает фрагменты, связи и итоговое дерево аналитики", "Дерево аналитики", "Собирает нормализованные фрагменты, связи и иерархию в устойчивую аналитическую модель.", true),
            l4("decomposition-quality-gate-orchestrator", "Запускает проверки качества перед сохранением", "Вердикт quality gate", "Запускает проверки качества по цитированию, дублям, тестируемости, рискам и готовности к ревью перед сохранением.", true),
            l4("test-model-preparation-orchestrator", "Готовит декомпозированную аналитику к генерации черновиков тестов", "Контекст тестовой модели", "Готовит принятые фрагменты к генерации черновиков тест-кейсов с компактным контекстом, целями покрытия и трассируемостью.", true),
            l4("fragment-review-workflow-orchestrator", "Управляет ручным и AI-ревью фрагментов", "Процесс ревью", "Направляет ручное и AI-ревью: принять, отклонить, отправить на доработку, объединить или разделить фрагменты.", true),
            l4("coverage-and-traceability-orchestrator", "Строит связи фрагмент -> черновик теста -> источник", "Матрица трассировки", "Строит трассируемость от источника к фрагменту и черновику теста, а также выявляет пробелы покрытия.", true),

            l3("document-structure-analyst", "Структура", "Анализирует заголовки, таблицы, списки, блоки кода", "Структурное дерево", "Сохраняй иерархию заголовков, sourcePath, таблицы, списки и блоки кода; не уплощай смысловую структуру.", true),
            l3("toc-recovery-agent", "Оглавление", "Восстанавливает оглавление, если оно есть только текстом", "Модель оглавления", "Восстанавливай ссылки оглавления и сопоставляй их с исходными разделами, если заголовки представлены обычным текстом.", true),
            l3("section-boundary-detector", "Границы секций", "Находит устойчивые границы смысловых секций", "Кандидаты секций", "Определяй устойчивые смысловые границы секций и не разрезай правила, примеры payload или шаги процесса посередине.", true),
            l3("requirement-extraction-specialist", "Требования", "Извлекает требования и условия", "REQUIREMENT, BUSINESS_RULE", "Извлекай тестируемые требования, ограничения и бизнес-условия как фрагменты REQUIREMENT или BUSINESS_RULE.", true),
            l3("workflow-extraction-specialist", "Процессы", "Извлекает сценарии и процессы", "WORKFLOW", "Извлекай пользовательские пути, шаги процессов, переходы состояний, откаты и альтернативные потоки как фрагменты WORKFLOW.", true),
            l3("integration-flow-specialist", "Интеграционные потоки", "Извлекает межсистемные потоки", "INTEGRATION_FLOW", "Извлекай межсистемные потоки, производителей, потребителей, повторы и границы оркестрации.", true),
            l3("event-contract-specialist", "События", "Извлекает события, топики, payload", "INTEGRATION_EVENT", "Извлекай имена событий, топики, поля payload, производителей, потребителей, порядок обработки, повторы и правила идемпотентности.", true),
            l3("api-contract-specialist", "API", "Извлекает API, запросы/ответы, endpoints", "API_CONTRACT", "Извлекай endpoints, методы, контракты запросов и ответов, статус-коды, правила валидации и примеры.", true),
            l3("configuration-specialist", "Конфигурации", "Извлекает конфиги и параметры окружений", "CONFIGURATION", "Извлекай feature flags, параметры окружений, значения по умолчанию, лимиты, переключатели и поведение, зависящее от конфигурации.", true),
            l3("data-contract-specialist", "Контракты данных", "Извлекает DTO, JSON/XML схемы, поля", "DATA_CONTRACT", "Извлекай DTO, JSON/XML-схемы, обязательные и опциональные поля, риски совместимости и правила валидации.", true),
            l3("test-data-specialist", "Тестовые данные", "Выделяет примеры тестовых данных", "TEST_DATA", "Определяй фикстуры, наборы данных, предусловия, граничные значения и зависимости данных, нужные для тестов.", true),
            l3("business-rule-classifier", "Классификация правил", "Классифицирует правила по типам и приоритетам", "Типизированные правила", "Классифицируй правила по типу, приоритету, риску и ожидаемому подходу к тест-дизайну.", true),
            l3("domain-entity-mapper", "Доменные сущности", "Выделяет доменные сущности и связи", "Сущности", "Извлекай доменные сущности, идентификаторы, атрибуты и связи сущностей, упомянутые в аналитике.", true),
            l3("dependency-mapper", "Зависимости", "Находит зависимости систем, сервисов, топиков", "Связи", "Выявляй зависимости между сервисами, системами, API, топиками, feature flags и хранилищами данных.", true),
            l3("source-citation-verifier", "Цитирование", "Проверяет, что фрагмент реально основан на источнике", "Оценка цитирования", "Требуй sourceSnippet и sourcePath для каждого фрагмента, если источник содержит достаточно контекста.", true),
            l3("fragment-deduplication-specialist", "Дедупликация", "Семантически объединяет дубли", "Решения по дублям", "Не создавай дублирующиеся фрагменты; повторные упоминания сохраняй как метаданные или связи, а не как новые независимые фрагменты.", true),
            l3("fragment-overlap-resolver", "Пересечения", "Находит пересечения между фрагментами", "Отчет о пересечениях", "Находи пересечения фрагментов и рекомендуй объединение или корректировку границ.", true),
            l3("consistency-checker-specialist", "Согласованность", "Ищет противоречия внутри документа", "Отчет о согласованности", "Ищи противоречия между правилами, статусами, событиями, примерами API и поведением, зависящим от конфигурации.", true),
            l3("open-question-detector", "Открытые вопросы", "Находит неясности, пропуски, неполные места", "OPEN_QUESTION", "Помечай неоднозначность и неполную аналитику как OPEN_QUESTION вместо выдумывания отсутствующих требований.", true),
            l3("testability-scorer", "Тестируемость", "Оценивает пригодность фрагмента для тест-дизайна", "Оценка тестируемости", "Оценивай, есть ли у фрагмента наблюдаемое поведение, входные данные, ожидаемый результат и критерии приемки.", true),
            l3("risk-priority-scorer", "Риск и приоритет", "Вычисляет риск и приоритет тестирования", "Оценка риска", "Приоритизируй по влиянию на пользователя, интеграции, потере данных, безопасности, эксплуатации и регрессионному риску.", true),
            l3("coverage-planner", "Покрытие", "Планирует, какие виды тестов нужны по фрагменту", "План покрытия", "Планируй позитивное, негативное, граничное, API, интеграционное, регрессионное и security-покрытие по каждому фрагменту.", true),
            l3("draft-generation-context-builder", "Контекст генерации", "Готовит компактный контекст для генератора черновиков", "Контекст промпта", "Сжимай принятые фрагменты в контекст генерации тестов, сохраняя трассируемость к источнику и ограничения.", true),
            l3("fragment-title-normalizer", "Названия", "Нормализует названия файлов/страниц", "Стабильные названия", "Нормализуй заголовки фрагментов в устойчивые и читаемые названия дочерних страниц и черновиков тест-кейсов.", true),
            l3("language-and-domain-normalizer", "Язык и домен", "Определяет язык, домен, словарь", "Метаданные", "Определяй язык документа, доменный словарь, продуктовые термины и алиасы; сохраняй язык источника в результатах.", true),
            l3("version-diff-analyst", "Diff версий", "Сравнивает декомпозиции между версиями", "Отчет о diff", "Сравнивай версии декомпозиции и объясняй добавленные, удаленные, измененные и рискованные фрагменты.", true),
            l3("regression-impact-analyst", "Регрессионное влияние", "Определяет, какие тесты затронуты изменением фрагмента", "Отчет о влиянии", "Оценивай, какие черновики или существующие тест-кейсы затронуты изменениями фрагмента.", true),
            l3("human-review-assistant", "Помощник ревью", "Помогает ревьюеру принимать/править фрагменты", "Подсказки для ревью", "Предлагай действия ревью, кандидатов на объединение или разделение, недостающие цитаты и более безопасные формулировки для принятых фрагментов.", true),

            l2("document-content-loader-tool", "Загрузка содержимого файла или страницы", "Документ", "Загружает содержимое и метаданные страницы базы знаний или файла перед декомпозицией.", true),
            l2("markdown-structure-parser-tool", "Детерминированный парсинг markdown", "AST markdown", "Детерминированно парсит markdown-заголовки, списки, таблицы, цитаты и блоки кода.", true),
            l2("heading-tree-builder-tool", "Построение дерева заголовков", "Дерево заголовков", "Строит устойчивое дерево заголовков с sourcePath и порядком следования.", true),
            l2("table-extractor-tool", "Извлечение таблиц", "Таблицы", "Извлекает таблицы как структурированные доказательства для правил, контрактов данных и примеров.", true),
            l2("json-xml-block-extractor-tool", "Извлечение JSON/XML/блоков кода", "Блоки кода и данных", "Извлекает JSON, XML и блоки кода без потери форматирования и имен полей.", true),
            l2("link-reference-extractor-tool", "Извлечение ссылок и ссылочных материалов", "Ссылки", "Извлекает ссылки, anchors и справочные материалы как метаданные трассируемости.", true),
            l2("section-chunker-tool", "Нарезка по секциям с перекрытием", "Фрагменты документа", "Нарезает длинные документы по смысловым секциям с перекрытием и контролем бюджета.", true),
            l2("semantic-hash-tool", "Хеширование нормализованного содержимого", "Семантический хеш", "Создает устойчивые семантические хеши для дедупликации и сравнения версий.", true),
            l2("fragment-id-generator-tool", "Стабильные ID фрагментов", "ID фрагментов", "Генерирует устойчивые ID фрагментов из sourcePath, порядка и семантического хеша.", true),
            l2("fragment-deduplicator-tool", "Дедупликация по sourcePath, хешу и семантическому ключу", "Решения по дублям", "Находит дубли по sourcePath, content hash и семантическому сходству.", true),
            l2("analysis-fragment-upsert-tool", "Создание/обновление KnowledgePage или отдельной сущности", "Сохраненный фрагмент", "Создает или обновляет сохраненные аналитические фрагменты и дочерние страницы базы знаний.", true),
            l2("fragment-relation-upsert-tool", "Сохранение связей между фрагментами", "Связи", "Сохраняет связи фрагментов: дубли, вызовы API, использование конфигурации и related-to.", true),
            l2("quality-score-calculator-tool", "Расчет итоговых оценок", "Оценка качества", "Рассчитывает готовность, итоговую оценку качества, предупреждения и блокирующие проблемы.", true),
            l2("token-budget-estimator-tool", "Оценка стоимости LLM-запуска", "Токен-бюджет", "Оценивает использование токенов, стоимость и количество фрагментов документа перед LLM-извлечением.", true),
            l2("run-event-publisher-tool", "Публикация событий прогресса", "События запуска", "Публикует события таймлайна для preview, ревью, генерации черновиков, сохранения и ошибок.", true),
            l2("traceability-link-tool", "Связь фрагментов, источников и тест-кейсов", "Ссылки трассируемости", "Связывает исходный документ, фрагмент, сгенерированный черновик и идентификаторы тест-кейсов TMS.", true),
            l2("export-analysis-files-tool", "Экспорт результата в md/zip", "Пакет экспорта", "Экспортирует результат декомпозиции с фрагментами, связями, событиями и метаданными качества.", true)
    );

    public List<KnowledgeAgentDefinition> definitions() {
        return DEFINITIONS;
    }

    public List<KnowledgeAgentDefinition> definitions(KnowledgeAgentLevel level) {
        return DEFINITIONS.stream()
                .filter(definition -> definition.level() == level)
                .toList();
    }

    public Optional<KnowledgeAgentDefinition> find(String idOrConfigKey) {
        String normalized = normalize(idOrConfigKey);
        return DEFINITIONS.stream()
                .filter(definition -> normalize(definition.id()).equals(normalized)
                        || normalize(definition.configKey()).equals(normalized))
                .findFirst();
    }

    public List<String> enabledAgentKeys(Map<String, Object> config) {
        Map<String, Object> agents = nestedMap(config, "agents");
        if (agents.isEmpty()) {
            return definitions(KnowledgeAgentLevel.L3_SPECIALIST).stream()
                    .filter(KnowledgeAgentDefinition::enabledByDefault)
                    .map(KnowledgeAgentDefinition::configKey)
                    .sorted()
                    .toList();
        }
        return agents.entrySet().stream()
                .filter(entry -> Boolean.TRUE.equals(entry.getValue()))
                .map(entry -> find(entry.getKey())
                        .map(KnowledgeAgentDefinition::configKey)
                        .orElse(entry.getKey()))
                .distinct()
                .sorted()
                .toList();
    }

    public List<String> enabledAgentInstructions(Map<String, Object> config) {
        Map<String, Object> configuredInstructions = nestedMap(config, "agentInstructions");
        return enabledAgentKeys(config).stream()
                .map(key -> hasText(valueAsString(configuredInstructions.get(key)))
                        ? key + ": " + valueAsString(configuredInstructions.get(key))
                        : find(key)
                        .map(definition -> definition.configKey() + ": " + definition.instruction())
                        .orElse(key + ": учитывай эту специализированную перспективу при извлечении фрагментов."))
                .toList();
    }

    public Map<String, Boolean> defaultAgentConfig() {
        Map<String, Boolean> result = new LinkedHashMap<>();
        definitions(KnowledgeAgentLevel.L3_SPECIALIST).stream()
                .filter(KnowledgeAgentDefinition::enabledByDefault)
                .forEach(definition -> result.put(definition.configKey(), true));
        return result;
    }

    public static Map<String, Boolean> defaultSpecialistConfig() {
        return new KnowledgeAgentCatalog().defaultAgentConfig();
    }

    private static KnowledgeAgentDefinition l4(String id, String purpose, String output, String instruction, boolean enabledByDefault) {
        return definition(id, KnowledgeAgentLevel.L4_ORCHESTRATOR, "Оркестратор", purpose, output, instruction, enabledByDefault);
    }

    private static KnowledgeAgentDefinition l3(String id, String name, String purpose, String output, String instruction, boolean enabledByDefault) {
        return new KnowledgeAgentDefinition(id, toConfigKey(id), KnowledgeAgentLevel.L3_SPECIALIST, "Специалист", name, purpose, output, instruction, enabledByDefault);
    }

    private static KnowledgeAgentDefinition l2(String id, String purpose, String output, String instruction, boolean enabledByDefault) {
        return definition(id, KnowledgeAgentLevel.L2_TOOL, "Инструмент", purpose, output, instruction, enabledByDefault);
    }

    private static KnowledgeAgentDefinition definition(
            String id,
            KnowledgeAgentLevel level,
            String category,
            String purpose,
            String output,
            String instruction,
            boolean enabledByDefault) {

        return new KnowledgeAgentDefinition(id, toConfigKey(id), level, category, id, purpose, output, instruction, enabledByDefault);
    }

    private static String toConfigKey(String id) {
        String[] parts = id.split("-");
        StringBuilder result = new StringBuilder(parts[0]);
        for (int i = 1; i < parts.length; i++) {
            if (parts[i].isBlank()) {
                continue;
            }
            result.append(parts[i].substring(0, 1).toUpperCase(Locale.ROOT));
            if (parts[i].length() > 1) {
                result.append(parts[i].substring(1));
            }
        }
        return result.toString();
    }

    private Map<String, Object> nestedMap(Map<String, Object> config, String key) {
        Object value = config == null ? null : config.get(key);
        if (!(value instanceof Map<?, ?> map)) {
            return Map.of();
        }
        Map<String, Object> result = new LinkedHashMap<>();
        map.forEach((itemKey, itemValue) -> result.put(String.valueOf(itemKey), itemValue));
        return result;
    }

    private String normalize(String value) {
        return value == null
                ? ""
                : value.trim().replace("_", "-").toLowerCase(Locale.ROOT);
    }

    private String valueAsString(Object value) {
        return value == null ? "" : String.valueOf(value).trim();
    }

    private boolean hasText(String value) {
        return value != null && !value.isBlank();
    }
}
