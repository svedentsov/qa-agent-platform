import React, { FC, useState, useEffect } from 'react';
import {
    Palette, Settings2, Database, Cpu, ShieldCheck, Plug,
    ScrollText, Bot, FileText, Activity, Wrench
} from 'lucide-react';
import { usePageTitleStore } from '../../state/usePageTitleStore';
import { SettingsShell, NavItemDef } from './layouts/SettingsShell';
import { SettingsActions } from './SettingsActions';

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
    { id: 'llm', label: 'Подключение к LLM', icon: Cpu, category: 'Система & AI' },
    { id: 'rag', label: 'Поиск (RAG)', icon: Settings2, category: 'Система & AI' },
    { id: 'ingest', label: 'Индексация', icon: FileText, category: 'Система & AI' },
    { id: 'agents', label: 'Конфиг Агентов', icon: Bot, category: 'Система & AI' },
    { id: 'db', label: 'База данных', icon: Database, category: 'Система & AI' },
    { id: 'logs', label: 'Логирование', icon: ScrollText, category: 'Система & AI' },
    { id: 'maintenance', label: 'Обслуживание', icon: Wrench, category: 'Администрирование' },
    { id: 'sec', label: 'Безопасность', icon: ShieldCheck, category: 'Администрирование' },
    { id: 'int', label: 'Интеграции', icon: Plug, category: 'Администрирование' },
    { id: 'gen', label: 'Общие', icon: Activity, category: 'Администрирование' },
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

    // Убрали <SettingsProvider>
    return (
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
    );
};
