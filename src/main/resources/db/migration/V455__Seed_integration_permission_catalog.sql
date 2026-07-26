INSERT INTO iam_permissions (
    id, code, category, name, description, risk_level, audience,
    grant_policy, direct_grant_allowed, display_order, enabled
) VALUES
    ('10000000-0000-0000-0000-000000000401', 'INTEGRATION_VIEW', 'INTEGRATIONS',
     'Просмотр интеграций', 'Просмотр доступных пользователю конфигураций интеграций без секретов.',
     'MEDIUM', 'HUMAN', 'ASSIGNABLE', TRUE, 600, TRUE),
    ('10000000-0000-0000-0000-000000000402', 'INTEGRATION_RUN', 'INTEGRATIONS',
     'Запуск интеграций', 'Запуск разрешённой синхронизации или crawler без изменения credentials.',
     'HIGH', 'HUMAN', 'ASSIGNABLE', TRUE, 610, TRUE),
    ('10000000-0000-0000-0000-000000000403', 'INTEGRATION_MANAGE', 'INTEGRATIONS',
     'Управление интеграциями', 'Изменение URL, credentials, ролей доступа и удаление интеграций.',
     'CRITICAL', 'HUMAN', 'ADMIN_ONLY', FALSE, 620, TRUE)
ON CONFLICT (code) DO NOTHING;

INSERT INTO iam_permission_dependencies (permission_id, required_permission_id)
SELECT permission.id, required.id
FROM (VALUES
    ('INTEGRATION_RUN', 'INTEGRATION_VIEW'),
    ('INTEGRATION_MANAGE', 'INTEGRATION_VIEW'),
    ('INTEGRATION_MANAGE', 'INTEGRATION_RUN')
) AS edge(permission_code, required_code)
JOIN iam_permissions permission ON permission.code = edge.permission_code
JOIN iam_permissions required ON required.code = edge.required_code
ON CONFLICT DO NOTHING;

UPDATE iam_authorization_state
   SET catalog_version = GREATEST(catalog_version, 3),
       updated_at = now()
 WHERE singleton_id = 1;
