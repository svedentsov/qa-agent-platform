import React, { FC } from 'react';
import { Button, Spinner, Tab, TabList } from '@fluentui/react-components';
import { ArrowLeft, Bot, Play, Hammer, Save, RotateCcw } from 'lucide-react';
import type { AgentDefinition } from '../types';
import styles from './AgentDetailsToolbar.module.css';

interface AgentDetailsToolbarProps {
    agent: AgentDefinition;
    onBack: () => void;
    viewMode: 'run' | 'build';
    setViewMode: (mode: 'run' | 'build') => void;
    activeTab: string;
    isDirty?: boolean;
    isSaving?: boolean;
    onSave?: () => void;
    onReset?: () => void;
}

export const AgentDetailsToolbar: FC<AgentDetailsToolbarProps> = ({
    agent,
    onBack,
    viewMode,
    setViewMode,
    activeTab,
    isDirty,
    isSaving,
    onSave,
    onReset
}) => {
    return (
        <div className={styles.toolbarContainer}>
            <div className={styles.leftSection}>
                <Button appearance="subtle" className={styles.backButton} onClick={onBack} title="Назад" aria-label="Вернуться к каталогу агентов" icon={<ArrowLeft size={18} />} />
                <div className={styles.agentInfo}>
                    <div className={styles.agentAvatar}><Bot size={20} /></div>
                    <div className={styles.textInfo}>
                        <h2 className={styles.agentName}>{agent.name}</h2>
                        <span className={styles.agentRole}>{agent.description}</span>
                    </div>
                </div>
            </div>

            <div className={styles.rightSection}>
                <TabList
                    className={styles.toggleGroup}
                    selectedValue={viewMode}
                    onTabSelect={(_, data) => setViewMode(data.value as 'run' | 'build')}
                    aria-label="Режим работы с агентом"
                >
                    <Tab
                        value="run"
                        className={`${styles.toggleButton} ${viewMode === 'run' ? styles.active : ''}`}
                        icon={<Play size={14} />}
                    >
                        Запуск
                    </Tab>
                    <Tab
                        value="build"
                        className={`${styles.toggleButton} ${viewMode === 'build' ? styles.active : ''}`}
                        icon={<Hammer size={14} />}
                    >
                        Сборка
                    </Tab>
                </TabList>

                {viewMode === 'build' && activeTab === 'prompt' && (
                    <>
                        <Button
                            appearance="secondary"
                            className={styles.secondaryButton}
                            onClick={onReset}
                            title="Сбросить к дефолту"
                            icon={<RotateCcw size={16} />}
                        >
                            Сбросить
                        </Button>
                        <Button
                            appearance="primary"
                            className={styles.saveButton}
                            onClick={onSave}
                            disabled={!isDirty || isSaving}
                            icon={isSaving ? <Spinner size="tiny" /> : <Save size={16} />}
                        >
                            Сохранить
                        </Button>
                    </>
                )}
            </div>
        </div>
    );
};
