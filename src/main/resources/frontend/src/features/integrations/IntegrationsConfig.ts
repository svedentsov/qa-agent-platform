import { Github, Server, Plug, Box, Code2, Trello, MessageSquare, Share2 } from 'lucide-react';
import React from 'react';

export type IntegrationTypeId = 'JIRA' | 'GITHUB' | 'CONFLUENCE' | 'JENKINS' | 'ACCESSIBILITY' | 'NEO4J' | 'CUSTOM' | 'SONARQUBE';

/**
 * Ключи DTO, куда можно маппить поля формы.
 * 'custom' означает, что поле попадет в JSON-объект customParams.
 */
export type DtoMappingKey = 'baseUrl' | 'username' | 'token' | 'syncFrequency' | 'custom';

export interface IntegrationFieldDef {
    id: string;          // Уникальный ID поля (ключ в JSON для customParams)
    label: string;
    description?: string;
    type: 'text' | 'password' | 'url' | 'number' | 'multiselect'; // Добавил multiselect (пока рендерится как text для простоты)
    placeholder?: string;
    dtoKey: DtoMappingKey; // Куда сохранять значение
    defaultValue?: string;
}

export interface IntegrationDef {
    id: IntegrationTypeId;
    name: string;
    category: string;
    description: string;
    icon: React.ElementType;
    fields: IntegrationFieldDef[];
}

export const INTEGRATIONS_CONFIG: IntegrationDef[] = [
    {
        id: 'GITHUB',
        name: 'GitHub',
        category: 'Developer Tools',
        description: 'Анализ кода, вебхуки Pull Request и управление версиями.',
        icon: Github,
        fields: [
            { id: 'url', label: 'Repository URL', type: 'url', placeholder: 'https://github.com/org/repo.git', dtoKey: 'baseUrl', description: 'HTTP ссылка на репозиторий' },
            { id: 'token', label: 'Personal Access Token', type: 'password', placeholder: 'ghp_...', dtoKey: 'token', description: 'Токен с правами repo и read:user' },
            { id: 'webhookSecret', label: 'Webhook Secret', type: 'password', placeholder: 'random_string', dtoKey: 'custom', description: 'Секрет для проверки подписи вебхуков (X-Hub-Signature)' }
        ]
    },
    {
        id: 'JENKINS',
        name: 'Jenkins',
        category: 'CI/CD',
        description: 'Управление пайплайнами сборки и деплоя.',
        icon: Server,
        fields: [
            { id: 'url', label: 'Jenkins Base URL', type: 'url', placeholder: 'http://jenkins.internal:8080', dtoKey: 'baseUrl' },
            { id: 'user', label: 'Username', type: 'text', placeholder: 'admin', dtoKey: 'username' },
            { id: 'token', label: 'API Token', type: 'password', placeholder: 'TOKEN', dtoKey: 'token', description: 'Сгенерируйте токен в профиле пользователя Jenkins' },
            { id: 'rollbackJob', label: 'Rollback Job Name', type: 'text', placeholder: 'deploy-rollback', dtoKey: 'custom', description: 'Имя Job-ы для экстренного отката' }
        ]
    },
    {
        id: 'SONARQUBE',
        name: 'SonarQube',
        category: 'Developer Tools',
        description: 'Импорт метрик качества кода и технического долга.',
        icon: Code2,
        fields: [
            { id: 'url', label: 'SonarQube URL', type: 'url', placeholder: 'https://sonar.internal', dtoKey: 'baseUrl' },
            { id: 'token', label: 'Auth Token', type: 'password', placeholder: 'sqp_...', dtoKey: 'token' },
            { id: 'projectKey', label: 'Project Key', type: 'text', placeholder: 'my-project', dtoKey: 'custom', description: 'Ключ проекта в SonarQube' }
        ]
    },
    {
        id: 'CUSTOM',
        name: 'Custom Webhook',
        category: 'Developer Tools',
        description: 'Универсальная интеграция через входящие/исходящие вебхуки.',
        icon: Box,
        fields: [
            { id: 'url', label: 'Target URL', type: 'url', placeholder: 'https://api.external.com/webhook', dtoKey: 'baseUrl' },
            { id: 'authHeader', label: 'Auth Header Name', type: 'text', placeholder: 'Authorization', dtoKey: 'custom', defaultValue: 'Authorization' },
            { id: 'token', label: 'Header Value (Token)', type: 'password', placeholder: 'Bearer ...', dtoKey: 'token' }
        ]
    },
    {
        id: 'JIRA',
        name: 'Jira Software',
        category: 'Project Management',
        description: 'Синхронизация задач и баг-репортов.',
        icon: Trello,
        fields: [
            { id: 'url', label: 'Base URL', type: 'url', placeholder: 'https://company.atlassian.net', dtoKey: 'baseUrl' },
            { id: 'user', label: 'Email', type: 'text', placeholder: 'user@example.com', dtoKey: 'username' },
            { id: 'token', label: 'API Token', type: 'password', dtoKey: 'token' },
            { id: 'jqlFilter', label: 'JQL Filter', type: 'text', placeholder: 'project = PROJ AND status != Done', dtoKey: 'custom', description: 'JQL для фильтрации задач при синхронизации' }
        ]
    },
    {
        id: 'CONFLUENCE',
        name: 'Confluence',
        category: 'Knowledge Base',
        description: 'Индексация документации для базы знаний.',
        icon: MessageSquare,
        fields: [
            { id: 'url', label: 'Base URL', type: 'url', placeholder: 'https://wiki.my-company.com', dtoKey: 'baseUrl' },
            { id: 'user', label: 'Имя пользователя / Email', type: 'text', dtoKey: 'username', placeholder: 'integration_user' },
            { id: 'token', label: 'Пароль / API Token', type: 'password', dtoKey: 'token' },

            // --- Specific Parameters based on Image ---
            {
                id: 'spaces',
                label: 'Выбор пространств (Spaces)',
                type: 'text',
                placeholder: 'PRODUCTX, TEAM_DOCS, KNOWLEDGE_BASE',
                dtoKey: 'custom',
                description: 'Коды пространств для индексации через запятую'
            },
            {
                id: 'contentTypes',
                label: 'Типы контента',
                type: 'text',
                placeholder: 'page,blogpost,comment,attachment',
                dtoKey: 'custom',
                defaultValue: 'page,blogpost',
                description: 'Типы сущностей для синхронизации'
            },
            {
                id: 'cqlLabel',
                label: 'Фильтр по меткам (Labels)',
                type: 'text',
                placeholder: 'label in ("product-x", "api-docs")',
                dtoKey: 'custom',
                description: 'CQL фильтр для уточнения выборки страниц'
            }
        ]
    },
    {
        id: 'NEO4J',
        name: 'Neo4j',
        category: 'Database',
        description: 'Графовая база знаний.',
        icon: Share2,
        fields: [
            { id: 'url', label: 'Bolt URI', type: 'url', placeholder: 'bolt://localhost:7687', dtoKey: 'baseUrl' },
            { id: 'user', label: 'Username', type: 'text', placeholder: 'neo4j', dtoKey: 'username' },
            { id: 'pass', label: 'Password', type: 'password', dtoKey: 'token' }
        ]
    },
    {
        id: 'ACCESSIBILITY',
        name: 'Accessibility Scanner',
        category: 'Developer Tools',
        description: 'Инструмент аудита доступности.',
        icon: Plug,
        fields: [
            { id: 'url', label: 'Scanner URL', type: 'url', placeholder: 'http://localhost:8081', dtoKey: 'baseUrl' }
        ]
    }
];

export const CATEGORIES = ['All', 'Project Management', 'Developer Tools', 'Knowledge Base', 'CI/CD', 'Database'];
