import { Github, Server, Plug, Box, Code2, Trello, MessageSquare, Share2 } from 'lucide-react';
import React from 'react';

export type IntegrationTypeId = 'JIRA' | 'GITHUB' | 'CONFLUENCE' | 'JENKINS' | 'ACCESSIBILITY' | 'NEO4J' | 'CUSTOM' | 'SONARQUBE';

export type DtoMappingKey = 'baseUrl' | 'username' | 'token' | 'syncFrequency' | 'custom';

export interface IntegrationFieldDef {
    id: string;
    label: string;
    description?: string;
    type: 'text' | 'password' | 'url' | 'number';
    placeholder?: string;
    dtoKey: DtoMappingKey;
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
        id: 'CONFLUENCE',
        name: 'Confluence',
        category: 'База знаний',
        description: 'Индексация документации для базы знаний.',
        icon: MessageSquare,
        fields: [
            { id: 'url', label: 'URL базового сервиса', type: 'url', placeholder: 'https://your-domain.atlassian.net', dtoKey: 'baseUrl' },
            { id: 'user', label: 'Имя пользователя (email)', type: 'text', placeholder: 'name@example.invalid', dtoKey: 'username' },
            { id: 'token', label: 'API-токен', type: 'password', dtoKey: 'token' },
            {
                id: 'spaceKey',
                label: 'Выбор пространств (Spaces)',
                type: 'text',
                placeholder: 'DS, ENGINEERING',
                dtoKey: 'custom',
                description: 'Коды пространств через запятую (например: DS)'
            },
            {
                id: 'contentTypes',
                label: 'Типы контента',
                type: 'text',
                defaultValue: 'page,blogpost',
                dtoKey: 'custom',
                description: 'Типы сущностей для синхронизации (page, blogpost)'
            },
            {
                id: 'cqlFilter',
                label: 'Фильтр по меткам (CQL)',
                type: 'text',
                placeholder: 'label in ("docs", "public")',
                dtoKey: 'custom',
                description: 'Дополнительный CQL фильтр'
            }
        ]
    },
    {
        id: 'JIRA',
        name: 'Jira Software',
        category: 'Управление проектами',
        description: 'Синхронизация задач и баг-репортов.',
        icon: Trello,
        fields: [
            { id: 'url', label: 'Базовый URL', type: 'url', placeholder: 'https://company.atlassian.net', dtoKey: 'baseUrl' },
            { id: 'user', label: 'Email', type: 'text', placeholder: 'user@example.com', dtoKey: 'username' },
            { id: 'token', label: 'API-токен', type: 'password', dtoKey: 'token' }
        ]
    },
    {
        id: 'GITHUB',
        name: 'GitHub',
        category: 'Инструменты разработки',
        description: 'Анализ кода и вебхуки.',
        icon: Github,
        fields: [
            { id: 'url', label: 'URL репозитория', type: 'url', dtoKey: 'baseUrl' },
            { id: 'token', label: 'Персональный токен доступа', type: 'password', dtoKey: 'token' }
        ]
    },
    {
        id: 'CUSTOM',
        name: 'Пользовательский вебхук',
        category: 'Инструменты разработки',
        description: 'Универсальная интеграция.',
        icon: Box,
        fields: [
            { id: 'url', label: 'Целевой URL', type: 'url', dtoKey: 'baseUrl' },
            { id: 'token', label: 'Токен авторизации', type: 'password', dtoKey: 'token' }
        ]
    },
    {
        id: 'JENKINS',
        name: 'Jenkins',
        category: 'CI/CD',
        description: 'Управление сборками.',
        icon: Server,
        fields: [
            { id: 'url', label: 'Jenkins URL', type: 'url', dtoKey: 'baseUrl' },
            { id: 'user', label: 'Имя пользователя', type: 'text', dtoKey: 'username' },
            { id: 'token', label: 'API-токен', type: 'password', dtoKey: 'token' }
        ]
    },
    {
        id: 'SONARQUBE',
        name: 'SonarQube',
        category: 'Инструменты разработки',
        description: 'Метрики качества кода.',
        icon: Code2,
        fields: [
            { id: 'url', label: 'SonarQube URL', type: 'url', dtoKey: 'baseUrl' },
            { id: 'token', label: 'Токен авторизации', type: 'password', dtoKey: 'token' }
        ]
    },
    {
        id: 'NEO4J',
        name: 'Neo4j',
        category: 'База данных',
        description: 'Графовая база знаний.',
        icon: Share2,
        fields: [
            { id: 'url', label: 'Bolt URI', type: 'url', dtoKey: 'baseUrl' },
            { id: 'user', label: 'Имя пользователя', type: 'text', dtoKey: 'username' },
            { id: 'pass', label: 'Пароль', type: 'password', dtoKey: 'token' }
        ]
    },
    {
        id: 'ACCESSIBILITY',
        name: 'Сканер доступности',
        category: 'Инструменты разработки',
        description: 'Инструмент аудита доступности.',
        icon: Plug,
        fields: [
            { id: 'url', label: 'URL сканера', type: 'url', dtoKey: 'baseUrl' }
        ]
    }
];

export const CATEGORIES = ['Все', 'Управление проектами', 'Инструменты разработки', 'База знаний', 'CI/CD', 'База данных'];
