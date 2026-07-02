import React, { FC } from 'react';
import { ArrowLeft, GitBranch, Play, Hammer } from 'lucide-react';
import type { PipelineDefinition } from '../types/pipelineApiTypes';
import styles from './PipelineDetailsToolbar.module.css';

interface PipelineDetailsToolbarProps {
    pipeline: PipelineDefinition;
    onBack: () => void;
    viewMode: 'run' | 'build';
    setViewMode: (mode: 'run' | 'build') => void;
}

export const PipelineDetailsToolbar: FC<PipelineDetailsToolbarProps> = ({
    pipeline,
    onBack,
    viewMode,
    setViewMode
}) => {
    return (
        <div className={styles.toolbarContainer}>
            <div className={styles.leftSection}>
                <button className={styles.backButton} onClick={onBack} title="Назад">
                    <ArrowLeft size={18} />
                </button>
                <div className={styles.pipelineInfo}>
                    <div className={styles.pipelineAvatar}><GitBranch size={20} /></div>
                    <div className={styles.textInfo}>
                        <h2 className={styles.pipelineName}>{pipeline.name}</h2>
                        <span className={styles.pipelineDesc}>{pipeline.description || 'Нет описания'}</span>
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
            </div>
        </div>
    );
};
