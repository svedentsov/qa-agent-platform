package com.svedentsov.qa.iam.domain;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Build-time source of truth for permission literals used by the application.
 * Forward-only Flyway permission seeds mirror this catalog and a contract test prevents drift.
 */
public final class IamPermissionCatalog {

    public static final String PLATFORM_USE = "PLATFORM_USE";
    public static final String PROJECT_VIEW = "PROJECT_VIEW";
    public static final String PROJECT_CREATE = "PROJECT_CREATE";
    public static final String PROJECT_EDIT = "PROJECT_EDIT";
    public static final String PROJECT_ARCHIVE = "PROJECT_ARCHIVE";
    public static final String PROJECT_DELETE = "PROJECT_DELETE";
    public static final String IAM_USERS_VIEW = "IAM_USERS_VIEW";
    public static final String IAM_USERS_MANAGE = "IAM_USERS_MANAGE";
    public static final String IAM_ROLES_VIEW = "IAM_ROLES_VIEW";
    public static final String IAM_ROLES_MANAGE = "IAM_ROLES_MANAGE";
    public static final String SYSTEM_SETTINGS_VIEW = "SYSTEM_SETTINGS_VIEW";
    public static final String SYSTEM_SETTINGS_MANAGE = "SYSTEM_SETTINGS_MANAGE";
    public static final String AUDIT_VIEW = "AUDIT_VIEW";
    public static final String AUDIT_VIEW_SENSITIVE = "AUDIT_VIEW_SENSITIVE";
    public static final String AUDIT_EXPORT = "AUDIT_EXPORT";
    public static final String AUDIT_ADMIN = "AUDIT_ADMIN";
    public static final String INTEGRATION_VIEW = "INTEGRATION_VIEW";
    public static final String INTEGRATION_MANAGE = "INTEGRATION_MANAGE";
    public static final String INTEGRATION_RUN = "INTEGRATION_RUN";

    public static final String PUSH_QUALITY_PROFILE_READ =
            "PUSH_QUALITY_PROFILE_READ";
    public static final String PUSH_QUALITY_PROFILE_EDIT =
            "PUSH_QUALITY_PROFILE_EDIT";
    public static final String PUSH_QUALITY_PROMPT_EDIT =
            "PUSH_QUALITY_PROMPT_EDIT";
    public static final String PUSH_QUALITY_PROFILE_PUBLISH =
            "PUSH_QUALITY_PROFILE_PUBLISH";
    public static final String PUSH_QUALITY_LLM_TRACE_READ =
            "PUSH_QUALITY_LLM_TRACE_READ";
    public static final String PUSH_QUALITY_EVALUATOR_CREATE =
            "PUSH_QUALITY_EVALUATOR_CREATE";
    public static final String PUSH_QUALITY_EVALUATOR_EDIT =
            "PUSH_QUALITY_EVALUATOR_EDIT";
    public static final String PUSH_QUALITY_EVALUATOR_ARCHIVE =
            "PUSH_QUALITY_EVALUATOR_ARCHIVE";
    public static final String PUSH_QUALITY_EVALUATOR_RESTORE =
            "PUSH_QUALITY_EVALUATOR_RESTORE";
    public static final String PUSH_QUALITY_EVALUATOR_DELETE =
            "PUSH_QUALITY_EVALUATOR_DELETE";
    public static final String PUSH_QUALITY_DATASET_READ =
            "PUSH_QUALITY_DATASET_READ";
    public static final String PUSH_QUALITY_DATASET_CREATE =
            "PUSH_QUALITY_DATASET_CREATE";
    public static final String PUSH_QUALITY_DATASET_EDIT =
            "PUSH_QUALITY_DATASET_EDIT";
    public static final String PUSH_QUALITY_DATASET_RUN =
            "PUSH_QUALITY_DATASET_RUN";
    public static final String PUSH_QUALITY_DICTIONARY_EDIT =
            "PUSH_QUALITY_DICTIONARY_EDIT";
    public static final String PUSH_QUALITY_EVALUATION_READ =
            "PUSH_QUALITY_EVALUATION_READ";
    public static final String PUSH_QUALITY_ORACLE_READ =
            "PUSH_QUALITY_ORACLE_READ";
    public static final String PUSH_QUALITY_ANNOTATE =
            "PUSH_QUALITY_ANNOTATE";
    public static final String PUSH_QUALITY_ADJUDICATE =
            "PUSH_QUALITY_ADJUDICATE";
    public static final String PUSH_QUALITY_EVALUATOR_APPROVE =
            "PUSH_QUALITY_EVALUATOR_APPROVE";
    public static final String PUSH_QUALITY_EVALUATOR_APPROVE_OVERRIDE =
            "PUSH_QUALITY_EVALUATOR_APPROVE_OVERRIDE";
    public static final String PUSH_QUALITY_EVALUATION_POLICY_MANAGE =
            "PUSH_QUALITY_EVALUATION_POLICY_MANAGE";
    public static final String PUSH_QUALITY_GOLDEN_CURATE =
            "PUSH_QUALITY_GOLDEN_CURATE";

    public static final String AGENTOPS_VIEW = "AGENTOPS_VIEW";
    public static final String AGENTOPS_MANAGE = "AGENTOPS_MANAGE";
    public static final String AGENTOPS_MODEL_EDIT = "AGENTOPS_MODEL_EDIT";
    public static final String AGENTOPS_MODEL_PUBLISH = "AGENTOPS_MODEL_PUBLISH";
    public static final String AGENTOPS_TEMPLATE_APPLY = "AGENTOPS_TEMPLATE_APPLY";
    public static final String AGENTOPS_SOURCE_HEALTH_VIEW = "AGENTOPS_SOURCE_HEALTH_VIEW";
    public static final String AGENTOPS_SOURCE_HEALTH_ADMIN = "AGENTOPS_SOURCE_HEALTH_ADMIN";

    public static final String ORCHESTRATION_VIEW = "ORCHESTRATION_VIEW";
    public static final String ORCHESTRATION_EXECUTE = "ORCHESTRATION_EXECUTE";
    public static final String ORCHESTRATION_MANAGE = "ORCHESTRATION_MANAGE";
    public static final String ORCHESTRATION_APPROVE = "ORCHESTRATION_APPROVE";
    public static final String ORCHESTRATION_WORKER = "ORCHESTRATION_WORKER";
    public static final String ORCHESTRATION_ADMIN = "ORCHESTRATION_ADMIN";

    private static final Map<String, PermissionDefinition> DEFINITIONS = buildDefinitions();

    private IamPermissionCatalog() {
    }

    public static List<PermissionDefinition> definitions() {
        return DEFINITIONS.values().stream()
                .sorted(Comparator.comparingInt(PermissionDefinition::displayOrder)
                        .thenComparing(PermissionDefinition::code))
                .toList();
    }

    public static Set<String> codes() {
        return DEFINITIONS.keySet();
    }

    public static PermissionDefinition requireDefinition(String code) {
        PermissionDefinition definition = DEFINITIONS.get(code);
        if (definition == null) {
            throw new UnknownPermissionException(code);
        }
        return definition;
    }

    public static Set<String> expandDependencies(Collection<String> requestedCodes) {
        LinkedHashSet<String> effective = new LinkedHashSet<>();
        Deque<String> pending = new ArrayDeque<>(requestedCodes);
        while (!pending.isEmpty()) {
            String code = pending.removeFirst();
            PermissionDefinition definition = requireDefinition(code);
            if (!definition.enabled()) {
                throw new UnknownPermissionException(code);
            }
            if (effective.add(code)) {
                pending.addAll(definition.dependencies());
            }
        }
        return Collections.unmodifiableSet(effective);
    }

    public static Set<String> humanAdminWildcard() {
        LinkedHashSet<String> permissions = new LinkedHashSet<>();
        definitions().stream()
                .filter(PermissionDefinition::enabled)
                .filter(definition -> definition.audience() == PermissionAudience.HUMAN)
                .map(PermissionDefinition::code)
                .forEach(permissions::add);
        return Collections.unmodifiableSet(permissions);
    }

    public static Set<String> defaultUserPermissions() {
        return Set.of(
                PLATFORM_USE,
                PROJECT_VIEW,
                PROJECT_CREATE,
                PROJECT_EDIT,
                PROJECT_ARCHIVE
        );
    }

    private static Map<String, PermissionDefinition> buildDefinitions() {
        List<PermissionDefinition> definitions = new ArrayList<>();
        definitions.add(permission(PLATFORM_USE, "PLATFORM", "Работа в платформе",
                "Базовый доступ к неадминистративным разделам.", PermissionRiskLevel.LOW,
                PermissionAudience.HUMAN, PermissionGrantPolicy.BASELINE, false, 10));
        definitions.add(permission(PROJECT_VIEW, "PROJECTS", "Просмотр проектов",
                "Просмотр доступных проектов и их метаданных в разрешённой области.",
                PermissionRiskLevel.LOW, PermissionAudience.HUMAN,
                PermissionGrantPolicy.ASSIGNABLE, true, 20, PLATFORM_USE));
        definitions.add(permission(PROJECT_CREATE, "PROJECTS", "Создание проектов",
                "Создание новых проектов платформы.", PermissionRiskLevel.MEDIUM,
                PermissionAudience.HUMAN, PermissionGrantPolicy.ASSIGNABLE, true, 30,
                PROJECT_VIEW));
        definitions.add(permission(PROJECT_EDIT, "PROJECTS", "Редактирование проектов",
                "Изменение метаданных проектов, которыми владеет пользователь.",
                PermissionRiskLevel.MEDIUM, PermissionAudience.HUMAN,
                PermissionGrantPolicy.ASSIGNABLE, true, 40, PROJECT_VIEW));
        definitions.add(permission(PROJECT_ARCHIVE, "PROJECTS", "Архивация проектов",
                "Архивация и восстановление проектов, которыми владеет пользователь.",
                PermissionRiskLevel.HIGH, PermissionAudience.HUMAN,
                PermissionGrantPolicy.ASSIGNABLE, true, 50, PROJECT_VIEW));
        definitions.add(permission(PROJECT_DELETE, "PROJECTS", "Удаление проектов",
                "Безвозвратное удаление проекта и связанных данных при выполнении защитных проверок.",
                PermissionRiskLevel.CRITICAL, PermissionAudience.HUMAN,
                PermissionGrantPolicy.ASSIGNABLE, true, 60, PROJECT_VIEW));
        definitions.add(permission(IAM_USERS_VIEW, "IAM", "Просмотр пользователей",
                "Список и карточки пользователей без секретов.", PermissionRiskLevel.HIGH,
                PermissionAudience.HUMAN, PermissionGrantPolicy.ADMIN_ONLY, false, 100));
        definitions.add(permission(IAM_USERS_MANAGE, "IAM", "Управление пользователями",
                "Создание, изменение статуса и доступа пользователей.", PermissionRiskLevel.CRITICAL,
                PermissionAudience.HUMAN, PermissionGrantPolicy.ADMIN_ONLY, false, 110,
                IAM_USERS_VIEW));
        definitions.add(permission(IAM_ROLES_VIEW, "IAM", "Просмотр прав и ролей",
                "Просмотр ролей, каталога и эффективного доступа.", PermissionRiskLevel.HIGH,
                PermissionAudience.HUMAN, PermissionGrantPolicy.ADMIN_ONLY, false, 120));
        definitions.add(permission(IAM_ROLES_MANAGE, "IAM", "Управление правами и ролями",
                "Изменение набора разрешений редактируемой роли.", PermissionRiskLevel.CRITICAL,
                PermissionAudience.HUMAN, PermissionGrantPolicy.ADMIN_ONLY, false, 130,
                IAM_ROLES_VIEW, IAM_USERS_VIEW));
        definitions.add(permission(SYSTEM_SETTINGS_VIEW, "SYSTEM", "Просмотр системных настроек",
                "Просмотр безопасной части системных настроек.", PermissionRiskLevel.HIGH,
                PermissionAudience.HUMAN, PermissionGrantPolicy.ADMIN_ONLY, false, 200));
        definitions.add(permission(SYSTEM_SETTINGS_MANAGE, "SYSTEM", "Управление системными настройками",
                "Изменение и сброс системных настроек.", PermissionRiskLevel.CRITICAL,
                PermissionAudience.HUMAN, PermissionGrantPolicy.ADMIN_ONLY, false, 210,
                SYSTEM_SETTINGS_VIEW));
        definitions.add(permission(AUDIT_VIEW, "AUDIT", "Просмотр аудита",
                "Просмотр списка и обычных деталей событий аудита.", PermissionRiskLevel.HIGH,
                PermissionAudience.HUMAN, PermissionGrantPolicy.ADMIN_ONLY, false, 500));
        definitions.add(permission(AUDIT_VIEW_SENSITIVE, "AUDIT", "Просмотр чувствительного аудита",
                "Раскрытие чувствительных полей после повторной аутентификации.", PermissionRiskLevel.CRITICAL,
                PermissionAudience.HUMAN, PermissionGrantPolicy.ADMIN_ONLY, false, 510,
                AUDIT_VIEW));
        definitions.add(permission(AUDIT_EXPORT, "AUDIT", "Экспорт аудита",
                "Создание и скачивание защищённых выгрузок аудита.", PermissionRiskLevel.CRITICAL,
                PermissionAudience.HUMAN, PermissionGrantPolicy.ADMIN_ONLY, false, 520,
                AUDIT_VIEW));
        definitions.add(permission(AUDIT_ADMIN, "AUDIT", "Администрирование аудита",
                "Управление retention, восстановлением и операционными настройками аудита.",
                PermissionRiskLevel.CRITICAL, PermissionAudience.HUMAN,
                PermissionGrantPolicy.ADMIN_ONLY, false, 530,
                AUDIT_VIEW, AUDIT_VIEW_SENSITIVE, AUDIT_EXPORT));

        definitions.add(permission(INTEGRATION_VIEW, "INTEGRATIONS", "Просмотр интеграций",
                "Просмотр доступных пользователю конфигураций интеграций без секретов.",
                PermissionRiskLevel.MEDIUM, PermissionAudience.HUMAN,
                PermissionGrantPolicy.ASSIGNABLE, true, 600));
        definitions.add(permission(INTEGRATION_RUN, "INTEGRATIONS", "Запуск интеграций",
                "Запуск разрешённой синхронизации или crawler без изменения credentials.",
                PermissionRiskLevel.HIGH, PermissionAudience.HUMAN,
                PermissionGrantPolicy.ASSIGNABLE, true, 610,
                INTEGRATION_VIEW));
        definitions.add(permission(INTEGRATION_MANAGE, "INTEGRATIONS", "Управление интеграциями",
                "Изменение URL, credentials, ролей доступа и удаление интеграций.",
                PermissionRiskLevel.CRITICAL, PermissionAudience.HUMAN,
                PermissionGrantPolicy.ADMIN_ONLY, false, 620,
                INTEGRATION_VIEW, INTEGRATION_RUN));

        definitions.add(permission(PUSH_QUALITY_PROFILE_READ, "PUSH_QUALITY",
                "Просмотр профилей push-проверки",
                "Просмотр каталога, версий и статусов профилей оценки push-уведомлений.",
                PermissionRiskLevel.LOW, PermissionAudience.HUMAN,
                PermissionGrantPolicy.ASSIGNABLE, true, 700,
                PLATFORM_USE));
        definitions.add(permission(PUSH_QUALITY_PROFILE_EDIT, "PUSH_QUALITY",
                "Редактирование профилей push-проверки",
                "Создание, изменение и проверка черновиков профилей оценки.",
                PermissionRiskLevel.MEDIUM, PermissionAudience.HUMAN,
                PermissionGrantPolicy.ASSIGNABLE, true, 710,
                PUSH_QUALITY_PROFILE_READ));
        definitions.add(permission(PUSH_QUALITY_EVALUATOR_CREATE, "PUSH_QUALITY",
                "Создание push-проверок",
                "Создание project-scoped проверок только из разрешённых серверных шаблонов.",
                PermissionRiskLevel.HIGH, PermissionAudience.HUMAN,
                PermissionGrantPolicy.ASSIGNABLE, true, 711,
                PUSH_QUALITY_PROFILE_READ));
        definitions.add(permission(PUSH_QUALITY_EVALUATOR_EDIT, "PUSH_QUALITY",
                "Редактирование push-проверок",
                "Версионное изменение метаданных project-scoped проверок.",
                PermissionRiskLevel.HIGH, PermissionAudience.HUMAN,
                PermissionGrantPolicy.ASSIGNABLE, true, 712,
                PUSH_QUALITY_PROFILE_READ));
        definitions.add(permission(PUSH_QUALITY_EVALUATOR_ARCHIVE, "PUSH_QUALITY",
                "Архивация push-проверок",
                "Исключение проверки из новых bindings с сохранением исторической lineage.",
                PermissionRiskLevel.HIGH, PermissionAudience.HUMAN,
                PermissionGrantPolicy.ASSIGNABLE, true, 713,
                PUSH_QUALITY_PROFILE_READ));
        definitions.add(permission(PUSH_QUALITY_EVALUATOR_RESTORE, "PUSH_QUALITY",
                "Восстановление push-проверок",
                "Возврат архивной проверки после повторной серверной валидации.",
                PermissionRiskLevel.HIGH, PermissionAudience.HUMAN,
                PermissionGrantPolicy.ASSIGNABLE, true, 714,
                PUSH_QUALITY_PROFILE_READ));
        definitions.add(permission(PUSH_QUALITY_EVALUATOR_DELETE, "PUSH_QUALITY",
                "Удаление черновиков push-проверок",
                "Физическое удаление только пустого никогда не использованного project draft.",
                PermissionRiskLevel.CRITICAL, PermissionAudience.HUMAN,
                PermissionGrantPolicy.ASSIGNABLE, true, 715,
                PUSH_QUALITY_PROFILE_READ));
        definitions.add(permission(PUSH_QUALITY_DATASET_READ, "PUSH_QUALITY",
                "Просмотр наборов push-проверки",
                "Просмотр доступных наборов, строк, версий и результатов запусков.",
                PermissionRiskLevel.LOW, PermissionAudience.HUMAN,
                PermissionGrantPolicy.ASSIGNABLE, true, 716,
                PLATFORM_USE));
        definitions.add(permission(PUSH_QUALITY_DATASET_CREATE, "PUSH_QUALITY",
                "Создание наборов push-проверки",
                "Создание наборов и новых строк в наборах.",
                PermissionRiskLevel.MEDIUM, PermissionAudience.HUMAN,
                PermissionGrantPolicy.ASSIGNABLE, true, 717,
                PUSH_QUALITY_DATASET_READ));
        definitions.add(permission(PUSH_QUALITY_DATASET_EDIT, "PUSH_QUALITY",
                "Изменение наборов push-проверки",
                "Изменение, архивирование и версионирование наборов и их строк.",
                PermissionRiskLevel.HIGH, PermissionAudience.HUMAN,
                PermissionGrantPolicy.ASSIGNABLE, true, 718,
                PUSH_QUALITY_DATASET_READ));
        definitions.add(permission(PUSH_QUALITY_DATASET_RUN, "PUSH_QUALITY",
                "Запуск наборов push-проверки",
                "Запуск проверок и повторный запуск результатов для наборов.",
                PermissionRiskLevel.HIGH, PermissionAudience.HUMAN,
                PermissionGrantPolicy.ASSIGNABLE, true, 719,
                PUSH_QUALITY_DATASET_READ));
        definitions.add(permission(PUSH_QUALITY_PROMPT_EDIT, "PUSH_QUALITY",
                "Редактирование промптов push-проверки",
                "Просмотр и изменение сырых промптов только в черновиках профилей.",
                PermissionRiskLevel.HIGH, PermissionAudience.HUMAN,
                PermissionGrantPolicy.ASSIGNABLE, true, 720,
                PUSH_QUALITY_PROFILE_EDIT));
        definitions.add(permission(PUSH_QUALITY_PROFILE_PUBLISH, "PUSH_QUALITY",
                "Публикация профилей push-проверки",
                "Публикация, назначение по умолчанию и вывод версий из использования.",
                PermissionRiskLevel.CRITICAL, PermissionAudience.HUMAN,
                PermissionGrantPolicy.ASSIGNABLE, true, 740,
                PUSH_QUALITY_PROFILE_EDIT));
        definitions.add(permission(PUSH_QUALITY_LLM_TRACE_READ, "PUSH_QUALITY",
                "Просмотр LLM-трассировки push-проверки",
                "Расшифровка точного запроса и принятого структурированного ответа LLM для аудита push-контента.",
                PermissionRiskLevel.CRITICAL, PermissionAudience.HUMAN,
                PermissionGrantPolicy.ADMIN_ONLY, false, 750,
                PLATFORM_USE));
        definitions.add(permission(PUSH_QUALITY_DICTIONARY_EDIT, "PUSH_QUALITY",
                "Редактирование справочников push-контента",
                "Создание, изменение и публикация версионируемых справочников проекта.",
                PermissionRiskLevel.HIGH, PermissionAudience.HUMAN,
                PermissionGrantPolicy.ASSIGNABLE, true, 760,
                PUSH_QUALITY_PROFILE_EDIT));
        definitions.add(permission(PUSH_QUALITY_EVALUATION_READ, "PUSH_QUALITY",
                "Просмотр качества push-проверок",
                "Просмотр Matrix, динамики, метрик и системных рекомендаций без скрытого oracle.",
                PermissionRiskLevel.LOW, PermissionAudience.HUMAN,
                PermissionGrantPolicy.ASSIGNABLE, true, 770,
                PLATFORM_USE));
        definitions.add(permission(PUSH_QUALITY_ORACLE_READ, "PUSH_QUALITY",
                "Просмотр oracle push-проверок",
                "Просмотр held-out и adjudicated oracle с разрешёнными строками evidence.",
                PermissionRiskLevel.CRITICAL, PermissionAudience.HUMAN,
                PermissionGrantPolicy.ASSIGNABLE, true, 780,
                PUSH_QUALITY_EVALUATION_READ));
        definitions.add(permission(PUSH_QUALITY_ANNOTATE, "PUSH_QUALITY",
                "Разметка production-выборок",
                "Получение blind assignment и отправка собственного независимого vote.",
                PermissionRiskLevel.MEDIUM, PermissionAudience.HUMAN,
                PermissionGrantPolicy.ASSIGNABLE, true, 790,
                PUSH_QUALITY_EVALUATION_READ));
        definitions.add(permission(PUSH_QUALITY_ADJUDICATE, "PUSH_QUALITY",
                "Adjudication production-разметки",
                "Просмотр расхождений после двух votes и отправка независимого adjudication.",
                PermissionRiskLevel.HIGH, PermissionAudience.HUMAN,
                PermissionGrantPolicy.ASSIGNABLE, true, 800,
                PUSH_QUALITY_EVALUATION_READ));
        definitions.add(permission(PUSH_QUALITY_EVALUATOR_APPROVE, "PUSH_QUALITY",
                "Approval версий push-проверок",
                "Финальный human verdict без возможности обхода hard gates.",
                PermissionRiskLevel.CRITICAL, PermissionAudience.HUMAN,
                PermissionGrantPolicy.ASSIGNABLE, true, 810,
                PUSH_QUALITY_EVALUATION_READ));
        definitions.add(permission(PUSH_QUALITY_EVALUATOR_APPROVE_OVERRIDE, "PUSH_QUALITY",
                "Override soft-регрессии push-проверок",
                "Обоснованный approval при soft regression; hard gates нельзя обойти.",
                PermissionRiskLevel.CRITICAL, PermissionAudience.HUMAN,
                PermissionGrantPolicy.ASSIGNABLE, true, 820,
                PUSH_QUALITY_EVALUATOR_APPROVE));
        definitions.add(permission(PUSH_QUALITY_EVALUATION_POLICY_MANAGE, "PUSH_QUALITY",
                "Управление quality policy",
                "Создание и публикация quality policy, pin и unpin golden baseline.",
                PermissionRiskLevel.CRITICAL, PermissionAudience.HUMAN,
                PermissionGrantPolicy.ASSIGNABLE, true, 830,
                PUSH_QUALITY_EVALUATION_READ));
        definitions.add(permission(PUSH_QUALITY_GOLDEN_CURATE, "PUSH_QUALITY",
                "Подготовка Golden-набора push-проверок",
                "Фиксация состава, независимого корпуса и публикация HELD_OUT Golden-набора после всех жёстких проверок.",
                PermissionRiskLevel.CRITICAL, PermissionAudience.HUMAN,
                PermissionGrantPolicy.ASSIGNABLE, true, 840,
                PUSH_QUALITY_EVALUATION_READ));
        definitions.add(permission(AGENTOPS_VIEW, "AGENTOPS", "Просмотр AgentOps",
                "Просмотр моделей, запусков и метрик AgentOps.", PermissionRiskLevel.LOW,
                PermissionAudience.HUMAN, PermissionGrantPolicy.ASSIGNABLE, true, 300));
        definitions.add(permission(AGENTOPS_MANAGE, "AGENTOPS", "Управление AgentOps",
                "Административные операции предметной области AgentOps.", PermissionRiskLevel.HIGH,
                PermissionAudience.HUMAN, PermissionGrantPolicy.ASSIGNABLE, true, 310,
                AGENTOPS_VIEW, AGENTOPS_MODEL_EDIT, AGENTOPS_MODEL_PUBLISH,
                AGENTOPS_TEMPLATE_APPLY, AGENTOPS_SOURCE_HEALTH_VIEW,
                AGENTOPS_SOURCE_HEALTH_ADMIN));
        definitions.add(permission(AGENTOPS_MODEL_EDIT, "AGENTOPS", "Редактирование моделей",
                "Изменение моделей и конфигураций оценки.", PermissionRiskLevel.MEDIUM,
                PermissionAudience.HUMAN, PermissionGrantPolicy.ASSIGNABLE, true, 320,
                AGENTOPS_VIEW));
        definitions.add(permission(AGENTOPS_MODEL_PUBLISH, "AGENTOPS", "Публикация моделей",
                "Публикация и продвижение версий моделей.", PermissionRiskLevel.HIGH,
                PermissionAudience.HUMAN, PermissionGrantPolicy.ASSIGNABLE, true, 330,
                AGENTOPS_MODEL_EDIT));
        definitions.add(permission(AGENTOPS_TEMPLATE_APPLY, "AGENTOPS", "Применение шаблонов",
                "Применение шаблонов к метрикам и моделям.", PermissionRiskLevel.MEDIUM,
                PermissionAudience.HUMAN, PermissionGrantPolicy.ASSIGNABLE, true, 340,
                AGENTOPS_VIEW));
        definitions.add(permission(AGENTOPS_SOURCE_HEALTH_VIEW, "AGENTOPS", "Просмотр здоровья источников",
                "Просмотр состояния источников данных.", PermissionRiskLevel.LOW,
                PermissionAudience.HUMAN, PermissionGrantPolicy.ASSIGNABLE, true, 350,
                AGENTOPS_VIEW));
        definitions.add(permission(AGENTOPS_SOURCE_HEALTH_ADMIN, "AGENTOPS", "Управление здоровьем источников",
                "Восстановление и административные операции источников.", PermissionRiskLevel.HIGH,
                PermissionAudience.HUMAN, PermissionGrantPolicy.ASSIGNABLE, true, 360,
                AGENTOPS_SOURCE_HEALTH_VIEW));

        definitions.add(permission(ORCHESTRATION_VIEW, "ORCHESTRATION", "Просмотр оркестрации",
                "Просмотр запусков и состояния оркестрации.", PermissionRiskLevel.LOW,
                PermissionAudience.HUMAN, PermissionGrantPolicy.ASSIGNABLE, true, 400));
        definitions.add(permission(ORCHESTRATION_EXECUTE, "ORCHESTRATION", "Запуск оркестрации",
                "Запуск пользовательских процессов оркестрации.", PermissionRiskLevel.MEDIUM,
                PermissionAudience.HUMAN, PermissionGrantPolicy.ASSIGNABLE, true, 410,
                ORCHESTRATION_VIEW));
        definitions.add(permission(ORCHESTRATION_MANAGE, "ORCHESTRATION", "Управление оркестрацией",
                "Изменение конфигурации и управление запусками.", PermissionRiskLevel.HIGH,
                PermissionAudience.HUMAN, PermissionGrantPolicy.ASSIGNABLE, true, 420,
                ORCHESTRATION_VIEW, ORCHESTRATION_EXECUTE));
        definitions.add(permission(ORCHESTRATION_APPROVE, "ORCHESTRATION", "Подтверждение операций",
                "Подтверждение чувствительных шагов оркестрации.", PermissionRiskLevel.HIGH,
                PermissionAudience.HUMAN, PermissionGrantPolicy.ASSIGNABLE, true, 430,
                ORCHESTRATION_VIEW));
        definitions.add(permission(ORCHESTRATION_WORKER, "ORCHESTRATION", "Выполнение worker-задач",
                "Техническая capability неинтерактивного worker.", PermissionRiskLevel.CRITICAL,
                PermissionAudience.SERVICE, PermissionGrantPolicy.NON_ASSIGNABLE, false, 440));
        definitions.add(permission(ORCHESTRATION_ADMIN, "ORCHESTRATION", "Администрирование оркестрации",
                "Полное управление пользовательской оркестрацией.", PermissionRiskLevel.CRITICAL,
                PermissionAudience.HUMAN, PermissionGrantPolicy.ASSIGNABLE, true, 450,
                ORCHESTRATION_EXECUTE, ORCHESTRATION_MANAGE, ORCHESTRATION_APPROVE));

        LinkedHashMap<String, PermissionDefinition> result = new LinkedHashMap<>();
        for (PermissionDefinition definition : definitions) {
            if (result.putIfAbsent(definition.code(), definition) != null) {
                throw new IllegalStateException("Duplicate permission code: " + definition.code());
            }
        }
        validateGraph(result);
        return Collections.unmodifiableMap(result);
    }

    private static PermissionDefinition permission(
            String code,
            String category,
            String name,
            String description,
            PermissionRiskLevel riskLevel,
            PermissionAudience audience,
            PermissionGrantPolicy grantPolicy,
            boolean directGrantAllowed,
            int displayOrder,
            String... dependencies
    ) {
        return new PermissionDefinition(code, category, name, description, riskLevel, audience,
                grantPolicy, directGrantAllowed, displayOrder, true, Set.of(dependencies));
    }

    private static void validateGraph(Map<String, PermissionDefinition> definitions) {
        definitions.values().forEach(definition -> {
            for (String dependencyCode : definition.dependencies()) {
                PermissionDefinition dependency = definitions.get(dependencyCode);
                if (dependency == null) {
                    throw new IllegalStateException(definition.code()
                            + " depends on unknown permission " + dependencyCode);
                }
                if (definition.audience() == PermissionAudience.HUMAN
                        && definition.grantPolicy() == PermissionGrantPolicy.ASSIGNABLE
                        && (dependency.audience() != PermissionAudience.HUMAN
                        || (dependency.grantPolicy() != PermissionGrantPolicy.ASSIGNABLE
                        && dependency.grantPolicy() != PermissionGrantPolicy.BASELINE))) {
                    throw new IllegalStateException("Unsafe dependency boundary: "
                            + definition.code() + " -> " + dependency.code());
                }
            }
        });
        Set<String> visited = new LinkedHashSet<>();
        Set<String> active = new LinkedHashSet<>();
        for (String code : definitions.keySet()) {
            visit(code, definitions, visited, active);
        }
    }

    private static void visit(
            String code,
            Map<String, PermissionDefinition> definitions,
            Set<String> visited,
            Set<String> active
    ) {
        if (visited.contains(code)) {
            return;
        }
        if (!active.add(code)) {
            throw new IllegalStateException("Permission dependency cycle at " + code);
        }
        for (String dependency : definitions.get(code).dependencies()) {
            visit(dependency, definitions, visited, active);
        }
        active.remove(code);
        visited.add(code);
    }

    public static final class UnknownPermissionException extends IllegalArgumentException {
        public UnknownPermissionException(String code) {
            super("Unknown or disabled permission: " + code);
        }
    }
}
