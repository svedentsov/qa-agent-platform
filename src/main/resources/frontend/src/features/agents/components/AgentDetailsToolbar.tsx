import React, { FC } from 'react';
import { ArrowLeft, Bot, Play, Hammer, Save, RotateCcw, Loader2 } from 'lucide-react';
import { AgentDefinition } from '../../../types';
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
                <button className={styles.backButton} onClick={onBack} title="Назад">
                    <ArrowLeft size={18} />
                </button>
                <div className={styles.agentInfo}>
                    <div className={styles.agentAvatar}><Bot size={20} /></div>
                    <div className={styles.textInfo}>
                        <h2 className={styles.agentName}>{agent.name}</h2>
                        <span className={styles.agentRole}>{agent.description}</span>
                    </div>
                </div>
            </div>

            <div className={styles.rightSection}>
                <div className={styles.toggleGroup}>
                    <button
                        className={`${styles.toggleButton} ${viewMode === 'run' ? styles.active : ''}`}
                        onClick={() => setViewMode('run')}
                    >
                        <Play size={14} /> Запуск
                    </button>
                    <button
                        className={`${styles.toggleButton} ${viewMode === 'build' ? styles.active : ''}`}
                        onClick={() => setViewMode('build')}
                    >
                        <Hammer size={14} /> Сборка
                    </button>
                </div>

                {viewMode === 'build' && activeTab === 'prompt' && (
                    <>
                        <button
                            className={styles.secondaryButton}
                            onClick={onReset}
                            title="Сбросить к дефолту"
                        >
                            <RotateCcw size={16} />
                            <span>Сбросить</span>
                        </button>
                        <button
                            className={styles.saveButton}
                            onClick={onSave}
                            disabled={!isDirty || isSaving}
                        >
                            {isSaving ? <Loader2 size={16} className="animate-spin" /> : <Save size={16} />}
                            <span>Сохранить</span>
                        </button>
                    </>
                )}
            </div>
        </div>
    );
};
