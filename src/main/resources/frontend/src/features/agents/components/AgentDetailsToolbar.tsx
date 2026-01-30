import React, { FC } from 'react';
import { ArrowLeft, Bot, Play, Hammer, Save } from 'lucide-react';
import { AgentDefinition } from '../../../types';
import styles from './AgentDetailsToolbar.module.css';

interface AgentDetailsToolbarProps {
    agent: AgentDefinition;
    onBack: () => void;
    viewMode: 'run' | 'build';
    setViewMode: (mode: 'run' | 'build') => void;
}

export const AgentDetailsToolbar: FC<AgentDetailsToolbarProps> = ({ agent, onBack, viewMode, setViewMode }) => {
    return (
        <div className={styles.toolbarContainer}>
            <div className={styles.leftSection}>
                <button
                    className={styles.backButton}
                    onClick={onBack}
                    title="Назад к списку"
                >
                    <ArrowLeft size={18} strokeWidth={2} />
                </button>

                <div className={styles.agentInfo}>
                    <div className={styles.agentAvatar}>
                        <Bot size={20} strokeWidth={2} />
                    </div>
                    <div className={styles.textInfo}>
                        <h2 className={styles.agentName}>{agent.name}</h2>
                        <span className={styles.agentRole} title={agent.description}>
                            {agent.description}
                        </span>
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

                {viewMode === 'build' && (
                    <>
                        <select className={styles.modelSelect} defaultValue="gpt4">
                            <option value="gpt4">GPT 4o mini (latest)</option>
                            <option value="llama3">Llama 3 70b</option>
                        </select>

                        <button className={styles.publishButton}>
                            <Save size={16} />
                            <span>Сохранить</span>
                        </button>
                    </>
                )}
            </div>
        </div>
    );
};
