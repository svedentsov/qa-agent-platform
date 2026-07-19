-- Stable system roles. ADMIN uses a runtime HUMAN permission wildcard and therefore
-- intentionally has no rows in iam_role_permissions.
INSERT INTO iam_roles (
    id, code, name, description, is_system, is_default, is_editable, is_archived
) VALUES
    ('00000000-0000-0000-0000-000000000001', 'ADMIN', 'Администратор',
     'Полный доступ ко всем активным HUMAN permissions; системная роль.', TRUE, FALSE, FALSE, FALSE),
    ('00000000-0000-0000-0000-000000000002', 'USER', 'Пользователь',
     'Роль по умолчанию для интерактивных пользователей.', TRUE, TRUE, TRUE, FALSE);

INSERT INTO iam_permissions (
    id, code, category, name, description, risk_level, audience,
    grant_policy, direct_grant_allowed, display_order, enabled
) VALUES
    ('10000000-0000-0000-0000-000000000001', 'PLATFORM_USE', 'PLATFORM',
     'Работа в платформе', 'Базовый доступ к неадминистративным разделам.', 'LOW', 'HUMAN',
     'BASELINE', FALSE, 10, TRUE),
    ('10000000-0000-0000-0000-000000000002', 'IAM_USERS_VIEW', 'IAM',
     'Просмотр пользователей', 'Список и карточки пользователей без секретов.', 'HIGH', 'HUMAN',
     'ADMIN_ONLY', FALSE, 100, TRUE),
    ('10000000-0000-0000-0000-000000000003', 'IAM_USERS_MANAGE', 'IAM',
     'Управление пользователями', 'Создание, изменение статуса и доступа пользователей.', 'CRITICAL', 'HUMAN',
     'ADMIN_ONLY', FALSE, 110, TRUE),
    ('10000000-0000-0000-0000-000000000004', 'IAM_ROLES_VIEW', 'IAM',
     'Просмотр прав и ролей', 'Просмотр ролей, каталога и эффективного доступа.', 'HIGH', 'HUMAN',
     'ADMIN_ONLY', FALSE, 120, TRUE),
    ('10000000-0000-0000-0000-000000000005', 'IAM_ROLES_MANAGE', 'IAM',
     'Управление правами и ролями', 'Изменение набора разрешений редактируемой роли.', 'CRITICAL', 'HUMAN',
     'ADMIN_ONLY', FALSE, 130, TRUE),
    ('10000000-0000-0000-0000-000000000006', 'SYSTEM_SETTINGS_VIEW', 'SYSTEM',
     'Просмотр системных настроек', 'Просмотр безопасной части системных настроек.', 'HIGH', 'HUMAN',
     'ADMIN_ONLY', FALSE, 200, TRUE),
    ('10000000-0000-0000-0000-000000000007', 'SYSTEM_SETTINGS_MANAGE', 'SYSTEM',
     'Управление системными настройками', 'Изменение и сброс системных настроек.', 'CRITICAL', 'HUMAN',
     'ADMIN_ONLY', FALSE, 210, TRUE),

    ('10000000-0000-0000-0000-000000000101', 'AGENTOPS_VIEW', 'AGENTOPS',
     'Просмотр AgentOps', 'Просмотр моделей, запусков и метрик AgentOps.', 'LOW', 'HUMAN',
     'ASSIGNABLE', TRUE, 300, TRUE),
    ('10000000-0000-0000-0000-000000000102', 'AGENTOPS_MANAGE', 'AGENTOPS',
     'Управление AgentOps', 'Административные операции предметной области AgentOps.', 'HIGH', 'HUMAN',
     'ASSIGNABLE', TRUE, 310, TRUE),
    ('10000000-0000-0000-0000-000000000103', 'AGENTOPS_MODEL_EDIT', 'AGENTOPS',
     'Редактирование моделей', 'Изменение моделей и конфигураций оценки.', 'MEDIUM', 'HUMAN',
     'ASSIGNABLE', TRUE, 320, TRUE),
    ('10000000-0000-0000-0000-000000000104', 'AGENTOPS_MODEL_PUBLISH', 'AGENTOPS',
     'Публикация моделей', 'Публикация и продвижение версий моделей.', 'HIGH', 'HUMAN',
     'ASSIGNABLE', TRUE, 330, TRUE),
    ('10000000-0000-0000-0000-000000000105', 'AGENTOPS_TEMPLATE_APPLY', 'AGENTOPS',
     'Применение шаблонов', 'Применение шаблонов к метрикам и моделям.', 'MEDIUM', 'HUMAN',
     'ASSIGNABLE', TRUE, 340, TRUE),
    ('10000000-0000-0000-0000-000000000106', 'AGENTOPS_SOURCE_HEALTH_VIEW', 'AGENTOPS',
     'Просмотр здоровья источников', 'Просмотр состояния источников данных.', 'LOW', 'HUMAN',
     'ASSIGNABLE', TRUE, 350, TRUE),
    ('10000000-0000-0000-0000-000000000107', 'AGENTOPS_SOURCE_HEALTH_ADMIN', 'AGENTOPS',
     'Управление здоровьем источников', 'Восстановление и административные операции источников.', 'HIGH', 'HUMAN',
     'ASSIGNABLE', TRUE, 360, TRUE),

    ('10000000-0000-0000-0000-000000000201', 'ORCHESTRATION_VIEW', 'ORCHESTRATION',
     'Просмотр оркестрации', 'Просмотр запусков и состояния оркестрации.', 'LOW', 'HUMAN',
     'ASSIGNABLE', TRUE, 400, TRUE),
    ('10000000-0000-0000-0000-000000000202', 'ORCHESTRATION_EXECUTE', 'ORCHESTRATION',
     'Запуск оркестрации', 'Запуск пользовательских процессов оркестрации.', 'MEDIUM', 'HUMAN',
     'ASSIGNABLE', TRUE, 410, TRUE),
    ('10000000-0000-0000-0000-000000000203', 'ORCHESTRATION_MANAGE', 'ORCHESTRATION',
     'Управление оркестрацией', 'Изменение конфигурации и управление запусками.', 'HIGH', 'HUMAN',
     'ASSIGNABLE', TRUE, 420, TRUE),
    ('10000000-0000-0000-0000-000000000204', 'ORCHESTRATION_APPROVE', 'ORCHESTRATION',
     'Подтверждение операций', 'Подтверждение чувствительных шагов оркестрации.', 'HIGH', 'HUMAN',
     'ASSIGNABLE', TRUE, 430, TRUE),
    ('10000000-0000-0000-0000-000000000205', 'ORCHESTRATION_WORKER', 'ORCHESTRATION',
     'Выполнение worker-задач', 'Техническая capability неинтерактивного worker.', 'CRITICAL', 'SERVICE',
     'NON_ASSIGNABLE', FALSE, 440, TRUE),
    ('10000000-0000-0000-0000-000000000206', 'ORCHESTRATION_ADMIN', 'ORCHESTRATION',
     'Администрирование оркестрации', 'Полное управление пользовательской оркестрацией.', 'CRITICAL', 'HUMAN',
     'ASSIGNABLE', TRUE, 450, TRUE);

INSERT INTO iam_permission_dependencies (permission_id, required_permission_id)
SELECT permission.id, required.id
FROM (VALUES
    ('IAM_USERS_MANAGE', 'IAM_USERS_VIEW'),
    ('IAM_ROLES_MANAGE', 'IAM_ROLES_VIEW'),
    ('IAM_ROLES_MANAGE', 'IAM_USERS_VIEW'),
    ('SYSTEM_SETTINGS_MANAGE', 'SYSTEM_SETTINGS_VIEW'),
    ('AGENTOPS_MANAGE', 'AGENTOPS_VIEW'),
    ('AGENTOPS_MANAGE', 'AGENTOPS_MODEL_EDIT'),
    ('AGENTOPS_MANAGE', 'AGENTOPS_MODEL_PUBLISH'),
    ('AGENTOPS_MANAGE', 'AGENTOPS_TEMPLATE_APPLY'),
    ('AGENTOPS_MANAGE', 'AGENTOPS_SOURCE_HEALTH_VIEW'),
    ('AGENTOPS_MANAGE', 'AGENTOPS_SOURCE_HEALTH_ADMIN'),
    ('AGENTOPS_MODEL_EDIT', 'AGENTOPS_VIEW'),
    ('AGENTOPS_MODEL_PUBLISH', 'AGENTOPS_MODEL_EDIT'),
    ('AGENTOPS_TEMPLATE_APPLY', 'AGENTOPS_VIEW'),
    ('AGENTOPS_SOURCE_HEALTH_VIEW', 'AGENTOPS_VIEW'),
    ('AGENTOPS_SOURCE_HEALTH_ADMIN', 'AGENTOPS_SOURCE_HEALTH_VIEW'),
    ('ORCHESTRATION_EXECUTE', 'ORCHESTRATION_VIEW'),
    ('ORCHESTRATION_MANAGE', 'ORCHESTRATION_VIEW'),
    ('ORCHESTRATION_MANAGE', 'ORCHESTRATION_EXECUTE'),
    ('ORCHESTRATION_APPROVE', 'ORCHESTRATION_VIEW'),
    ('ORCHESTRATION_ADMIN', 'ORCHESTRATION_EXECUTE'),
    ('ORCHESTRATION_ADMIN', 'ORCHESTRATION_MANAGE'),
    ('ORCHESTRATION_ADMIN', 'ORCHESTRATION_APPROVE')
) AS edge(permission_code, required_code)
JOIN iam_permissions permission ON permission.code = edge.permission_code
JOIN iam_permissions required ON required.code = edge.required_code;

INSERT INTO iam_role_permissions (role_id, permission_id, reason)
SELECT role.id, permission.id, 'Locked baseline permission for the default USER role'
  FROM iam_roles role
  JOIN iam_permissions permission ON permission.code = 'PLATFORM_USE'
 WHERE role.code = 'USER';

-- Seed creation is one catalog revision regardless of the number of inserted rows.
UPDATE iam_authorization_state
   SET catalog_version = 1,
       updated_at = now()
 WHERE singleton_id = 1;
