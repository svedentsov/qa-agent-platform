import React, { FC, useState, useEffect } from 'react';
import {
    Palette, Settings2, Database, Cpu, ShieldCheck, Plug,
    ScrollText, Bot, FileText, Activity, Wrench
} from 'lucide-react';
import { usePageTitleStore } from '../../state/usePageTitleStore';
import { SettingsShell, NavItemDef } from './layouts/SettingsShell';
import { SettingsProvider } from './SettingsContext'; // Импорт контекста
import { SettingsActions } from './SettingsActions'; // Импорт кнопок действий

// Импорт Feature-панелей
import { UiSettingsPanel } from './features/UiSettingsPanel';
import { LlmConnectionPanel } from './features/LlmConnectionPanel';
import { DatabasePanel } from './features/DatabasePanel';
import { LoggingPanel } from './features/LoggingPanel';
import { RagSettingsPanel } from './features/RagSettingsPanel';
import { IngestionPanel } from './features/IngestionPanel';
import { AgentConfigPanel } from './features/AgentConfigPanel';
import { SecurityPanel } from './features/SecurityPanel';
import { IntegrationsPanel } from './features/IntegrationsPanel';
import { GeneralSettingsPanel } from './features/GeneralSettingsPanel';
import { MaintenancePanel } from './features/MaintenancePanel';

const NAV_ITEMS: NavItemDef[] = [
    {
        id: 'ui',
        label: 'Интерфейс',
        icon: Palette,
        category: 'Внешний вид',
        description: 'Настройка темы оформления, цветовой схемы, скругления углов и макета приложения.'
    },
    {
        id: 'llm',
        label: 'Подключение к LLM',
        icon: Cpu,
        category: 'Система & AI',
        description: 'Параметры подключения к серверу Ollama, выбор моделей для чата и эмбеддингов.'
    },
    {
        id: 'rag',
        label: 'Поиск (RAG)',
        icon: Settings2,
        category: 'Система & AI',
        description: 'Тонкая настройка параметров поиска: баланс гибридного поиска, Top-K и порог схожести.'
    },
    {
        id: 'ingest',
        label: 'Индексация',
        icon: FileText,
        category: 'Система & AI',
        description: 'Управление параметрами разбиения текста на чанки (Chunking) и стратегиями загрузки данных.'
    },
    {
        id: 'agents',
        label: 'Конфиг Агентов',
        icon: Bot,
        category: 'Система & AI',
        description: 'Настройка порогов срабатывания и параметров для аналитических AI-агентов.'
    },
    {
        id: 'db',
        label: 'База данных',
        icon: Database,
        category: 'Система & AI',
        description: 'Параметры подключения к PostgreSQL (R2DBC) и настройки векторного индекса HNSW.'
    },
    {
        id: 'logs',
        label: 'Логирование',
        icon: ScrollText,
        category: 'Система & AI',
        description: 'Управление уровнями логирования системы для отладки и мониторинга.'
    },
    {
        id: 'maintenance',
        label: 'Обслуживание',
        icon: Wrench,
        category: 'Администрирование',
        description: 'Ручной запуск задач очистки, оптимизации индекса и сброса кэшей.'
    },
    {
        id: 'sec',
        label: 'Безопасность',
        icon: ShieldCheck,
        category: 'Администрирование',
        description: 'Политики безопасности данных, маскирование PII и ограничения загрузки файлов.'
    },
    {
        id: 'int',
        label: 'Интеграции',
        icon: Plug,
        category: 'Администрирование',
        description: 'Настройка подключений к внешним системам: Jira, Confluence, Git.'
    },
    {
        id: 'gen',
        label: 'Общие',
        icon: Activity,
        category: 'Администрирование',
        description: 'Глобальные настройки системы, управление квотами (FinOps) и расписания фоновых задач.'
    },
];

export const SettingsPage: FC = () => {
    const [activeTab, setActiveTab] = useState<string>('ui');
    const setTitle = usePageTitleStore(state => state.setTitle);

    useEffect(() => {
        setTitle(null);
        return () => setTitle(null);
    }, [setTitle]);

    const activeItem = NAV_ITEMS.find(i => i.id === activeTab);

    const renderContent = () => {
        switch (activeTab) {
            case 'ui': return <UiSettingsPanel />;
            case 'llm': return <LlmConnectionPanel />;
            case 'db': return <DatabasePanel />;
            case 'logs': return <LoggingPanel />;
            case 'rag': return <RagSettingsPanel />;
            case 'ingest': return <IngestionPanel />;
            case 'agents': return <AgentConfigPanel />;
            case 'maintenance': return <MaintenancePanel />;
            case 'sec': return <SecurityPanel />;
            case 'int': return <IntegrationsPanel />;
            case 'gen': return <GeneralSettingsPanel />;
            default: return <div>Раздел в разработке</div>;
        }
    };

    return (
        <SettingsProvider>
            <SettingsShell
                navItems={NAV_ITEMS}
                activeTabId={activeTab}
                onTabChange={setActiveTab}
                pageTitle={activeItem?.label || 'Настройки'}
                pageDescription={activeItem?.description || 'Управление конфигурацией системы.'}
            >
                {renderContent()}
                <SettingsActions />
            </SettingsShell>
        </SettingsProvider>
    );
};
