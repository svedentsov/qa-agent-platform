import React, { FC, useState, useEffect } from 'react';
import { Palette, Settings2, Database, Cpu, ShieldCheck, Plug, ScrollText, Bot, FileText } from 'lucide-react';
import { usePageTitleStore } from '../../state/usePageTitleStore';
import { UiSettings } from './components/UiSettings';
import { LlmConnectionSettings } from './components/LlmConnectionSettings';
import { DatabaseSettings } from './components/DatabaseSettings';
import { LoggingSettings } from './components/LoggingSettings';
import { StorageSettings } from './components/StorageSettings';
import { SecuritySettings } from './components/SecuritySettings';
import { IntegrationsSettings } from './components/IntegrationsSettings';
import { GeneralSettings } from './components/GeneralSettings';
import { IngestionSettings } from './components/IngestionSettings';
import { AgentConfigSettings } from './components/AgentConfigSettings';
import styles from './SettingsPage.module.css';

type SettingsTab = 'ui' | 'llm_connection' | 'database' | 'logging' | 'rag' | 'ingestion' | 'agents' | 'general' | 'security' | 'integrations';

export const SettingsPage: FC = () => {
    const [activeTab, setActiveTab] = useState<SettingsTab>('ui');
    const setTitle = usePageTitleStore(state => state.setTitle);

    useEffect(() => {
        setTitle('Системные настройки');
        return () => setTitle(null);
    }, [setTitle]);

    const renderContent = () => {
        switch (activeTab) {
            case 'ui':
                return <UiSettings />;
            case 'llm_connection':
                return <LlmConnectionSettings />;
            case 'database':
                return <DatabaseSettings />;
            case 'logging':
                return <LoggingSettings />;
            case 'rag':
                return <StorageSettings />;
            case 'ingestion':
                return <IngestionSettings />;
            case 'agents':
                return <AgentConfigSettings />;
            case 'security':
                return <SecuritySettings />;
            case 'integrations':
                return <IntegrationsSettings />;
            case 'general':
                return <GeneralSettings />;
            default:
                return null;
        }
    };

    const NavButton = ({ id, label, icon: Icon }: { id: SettingsTab; label: string; icon: any }) => (
        <button
            className={`${styles.tabButton} ${activeTab === id ? styles.active : ''}`}
            onClick={() => setActiveTab(id)}
        >
            <Icon size={18} className={styles.tabIcon} />
            {label}
        </button>
    );

    return (
        <div className={styles.pageContainer}>
            <aside className={styles.settingsSidebar}>
                <div className={styles.sidebarHeader}>Внешний вид</div>
                <NavButton id="ui" label="Интерфейс" icon={Palette} />

                <div className={styles.sidebarHeader} style={{marginTop: '1rem'}}>Система & AI</div>
                <NavButton id="llm_connection" label="Подключение к LLM" icon={Cpu} />
                <NavButton id="rag" label="Поиск (RAG)" icon={Settings2} />
                <NavButton id="ingestion" label="Индексация" icon={FileText} />
                <NavButton id="agents" label="Конфиг Агентов" icon={Bot} />
                <NavButton id="database" label="База данных" icon={Database} />
                <NavButton id="logging" label="Логирование" icon={ScrollText} />

                <div className={styles.sidebarHeader} style={{marginTop: '1rem'}}>Администрирование</div>
                <NavButton id="security" label="Безопасность" icon={ShieldCheck} />
                <NavButton id="integrations" label="Интеграции" icon={Plug} />
                <NavButton id="general" label="Общие" icon={Settings2} />
            </aside>

            <main className={`${styles.contentArea} customScrollbar`}>
                <div className={styles.contentWrapper}>
                    {renderContent()}
                </div>
            </main>
        </div>
    );
};
