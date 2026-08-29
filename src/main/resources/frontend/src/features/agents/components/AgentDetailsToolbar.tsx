import React, { FC } from 'react';
import { Button, Tabs } from '../../../components';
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
                <Button variant="ghost" iconOnly className={styles.backButton} onClick={onBack} title="Назад" aria-label="Вернуться к каталогу агентов" icon={<ArrowLeft size={18} />} />
                <div className={styles.agentInfo}>
                    <div className={styles.agentAvatar}><Bot size={20} /></div>
                    <div className={styles.textInfo}>
                        <h2 className={styles.agentName}>{agent.name}</h2>
                        <span className={styles.agentRole}>{agent.description}</span>
                    </div>
                </div>
            </div>

            <div className={styles.rightSection}>
                <Tabs
                    className={styles.toggleGroup}
                    activeTab={viewMode}
                    onChange={(value) => setViewMode(value as 'run' | 'build')}
                    ariaLabel="Режим работы с агентом"
                    tabs={[
                        { id: 'run', label: 'Запуск', icon: <Play size={14} /> },
                        { id: 'build', label: 'Сборка', icon: <Hammer size={14} /> },
                    ]}
                />

                {viewMode === 'build' && activeTab === 'prompt' && (
                    <>
                        <Button
                            variant="secondary"
                            onClick={onReset}
                            title="Сбросить к дефолту"
                            icon={<RotateCcw size={16} />}
                        >
                            Сбросить
                        </Button>
                        <Button
                            variant="primary"
                            onClick={onSave}
                            disabled={!isDirty}
                            loading={isSaving}
                            icon={<Save size={16} />}
                        >
                            Сохранить
                        </Button>
                    </>
                )}
            </div>
        </div>
    );
};
