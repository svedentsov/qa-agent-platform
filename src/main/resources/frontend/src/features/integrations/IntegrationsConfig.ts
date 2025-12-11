/**
 * Описание поля настройки интеграции.
 */
export interface IntegrationFieldDef {
    key: string;
    label: string;
    description?: string;
    type?: 'text' | 'password' | 'url';
    placeholder?: string;
}

/**
 * Описание самой интеграции.
 */
export interface IntegrationDef {
    id: string;
    title: string;
    type: string;
    description: string;
    iconName: 'jira' | 'github' | 'confluence' | 'ci' | 'accessibility' | 'neo4j';
    checkKey: string;
    fields: IntegrationFieldDef[];
}

export const INTEGRATIONS_CONFIG: IntegrationDef[] = [
    {
        id: 'jira',
        title: 'Jira Software',
        type: 'Issue Tracker',
        description: 'Синхронизация задач и баг-репортов.',
        iconName: 'jira',
        checkKey: 'app.integrations.jira.base-url',
        fields: [
            { key: 'app.integrations.jira.base-url', label: 'Base URL', type: 'url', placeholder: 'https://your-domain.atlassian.net' },
            { key: 'app.integrations.jira.api-user', label: 'Email / Username', type: 'text' },
            { key: 'app.integrations.jira.api-token', label: 'API Token', type: 'password' },
            { key: 'app.integrations.jira.webhook-secret-token', label: 'Webhook Secret', type: 'password' }
        ]
    },
    {
        id: 'confluence',
        title: 'Confluence',
        type: 'Knowledge Base',
        description: 'Индексация документации для RAG.',
        iconName: 'confluence',
        checkKey: 'app.integrations.confluence.base-url',
        fields: [
            { key: 'app.integrations.confluence.base-url', label: 'Base URL', type: 'url', placeholder: 'https://your-domain.atlassian.net/wiki' },
            { key: 'app.integrations.confluence.api-user', label: 'Email / Username', type: 'text' },
            { key: 'app.integrations.confluence.api-token', label: 'API Token', type: 'password' }
        ]
    },
    {
        id: 'git',
        title: 'Git & GitHub',
        type: 'VCS',
        description: 'Репозиторий кода, анализ diff и API для PR.',
        iconName: 'github',
        checkKey: 'app.integrations.git.repository-url',
        fields: [
            // Настройки JGit (клонирование)
            { key: 'app.integrations.git.repository-url', label: 'Git Repository URL', type: 'url', description: 'URL для клонирования (JGit).' },
            { key: 'app.integrations.git.personal-access-token', label: 'Git Personal Access Token', type: 'password', description: 'Токен для операций с Git (Clone/Fetch).' },
            // Настройки GitHub API (комментарии, вебхуки)
            { key: 'app.integrations.github.api-token', label: 'GitHub API Token', type: 'password', description: 'Токен для работы с GitHub API (PR comments).' },
            { key: 'app.integrations.github.webhook-secret', label: 'Webhook Secret', type: 'password', description: 'Секрет для валидации входящих вебхуков.' }
        ]
    },
    {
        id: 'neo4j',
        title: 'Neo4j Graph DB',
        type: 'Database',
        description: 'Граф знаний для сложных когнитивных операций.',
        iconName: 'neo4j',
        checkKey: 'app.integrations.neo4j.uri',
        fields: [
            { key: 'app.integrations.neo4j.uri', label: 'Bolt URI', type: 'url', placeholder: 'bolt://localhost:7687' },
            { key: 'app.integrations.neo4j.username', label: 'Username', type: 'text', placeholder: 'neo4j' },
            { key: 'app.integrations.neo4j.password', label: 'Password', type: 'password' }
        ]
    },
    {
        id: 'ci',
        title: 'Jenkins CI',
        type: 'CI/CD',
        description: 'Управление пайплайнами и деплоем.',
        iconName: 'ci',
        checkKey: 'app.integrations.ci.base-url',
        fields: [
            { key: 'app.integrations.ci.base-url', label: 'Jenkins URL', type: 'url' },
            { key: 'app.integrations.ci.username', label: 'Username', type: 'text' },
            { key: 'app.integrations.ci.api-token', label: 'API Token / Password', type: 'password' },
            { key: 'app.integrations.ci.rollback-job-name', label: 'Rollback Job Name', type: 'text' }
        ]
    },
    {
        id: 'accessibility',
        title: 'Accessibility Scanner',
        type: 'Audit Tool',
        description: 'Внешний сервис для аудита a11y.',
        iconName: 'accessibility',
        checkKey: 'app.integrations.accessibility-scanner.base-url',
        fields: [
            { key: 'app.integrations.accessibility-scanner.base-url', label: 'Scanner URL', type: 'url' }
        ]
    }
];
