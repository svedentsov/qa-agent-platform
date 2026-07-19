INSERT INTO iam_permissions (
    id, code, category, name, description, risk_level, audience,
    grant_policy, direct_grant_allowed, display_order, enabled
) VALUES
    ('10000000-0000-0000-0000-000000000301', 'AUDIT_VIEW', 'AUDIT',
     'Просмотр аудита', 'Просмотр списка и обычных деталей событий аудита.', 'HIGH', 'HUMAN',
     'ADMIN_ONLY', FALSE, 500, TRUE),
    ('10000000-0000-0000-0000-000000000302', 'AUDIT_VIEW_SENSITIVE', 'AUDIT',
     'Просмотр чувствительного аудита', 'Раскрытие чувствительных полей после повторной аутентификации.', 'CRITICAL', 'HUMAN',
     'ADMIN_ONLY', FALSE, 510, TRUE),
    ('10000000-0000-0000-0000-000000000303', 'AUDIT_EXPORT', 'AUDIT',
     'Экспорт аудита', 'Создание и скачивание защищённых выгрузок аудита.', 'CRITICAL', 'HUMAN',
     'ADMIN_ONLY', FALSE, 520, TRUE),
    ('10000000-0000-0000-0000-000000000304', 'AUDIT_ADMIN', 'AUDIT',
     'Администрирование аудита', 'Управление retention, восстановлением и операционными настройками аудита.', 'CRITICAL', 'HUMAN',
     'ADMIN_ONLY', FALSE, 530, TRUE)
ON CONFLICT (code) DO NOTHING;

INSERT INTO iam_permission_dependencies (permission_id, required_permission_id)
SELECT permission.id, required.id
FROM (VALUES
    ('AUDIT_VIEW_SENSITIVE', 'AUDIT_VIEW'),
    ('AUDIT_EXPORT', 'AUDIT_VIEW'),
    ('AUDIT_ADMIN', 'AUDIT_VIEW'),
    ('AUDIT_ADMIN', 'AUDIT_VIEW_SENSITIVE'),
    ('AUDIT_ADMIN', 'AUDIT_EXPORT')
) AS edge(permission_code, required_code)
JOIN iam_permissions permission ON permission.code = edge.permission_code
JOIN iam_permissions required ON required.code = edge.required_code
ON CONFLICT DO NOTHING;

UPDATE iam_authorization_state
   SET catalog_version = GREATEST(catalog_version, 2),
       updated_at = now()
 WHERE singleton_id = 1;
