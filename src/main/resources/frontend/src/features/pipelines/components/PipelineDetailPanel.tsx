import React, { useState, useEffect, useMemo, FC, useCallback } from 'react';
import { 
    ArrowLeft, ChevronUp, ChevronDown, Play, BarChart3, Trash2, 
    Loader2, X, CheckCircle, XCircle, Clock, Sparkles, Loader2 as Spinner 
} from 'lucide-react';
import { useQuery } from '@tanstack/react-query';
import type { PipelineDefinition, PipelineExecution, PipelineStats } from '../types/pipelineApiTypes';
import { api } from '../../../api';
import { usePipelinesStore } from '../usePipelinesStore';
import { PipelineGraph } from './PipelineGraph';
import { PipelineStatsChart } from './PipelineStatsChart';
import styles from '../PipelinesPage.module.css';

interface PipelineDetailPanelProps {
    pipeline: PipelineDefinition;
    allPipelines: PipelineDefinition[];
    onClose: () => void;
}

const formatDuration = (ms: number | null | undefined): string => {
    if (!ms) return '-';
    if (ms < 1000) return `${ms}ms`;
    if (ms < 60000) return `${(ms / 1000).toFixed(1)}s`;
    return `${(ms / 60000).toFixed(1)}min`;
};

const formatDateTime = (dateStr: string | null): string => {
    if (!dateStr) return '-';
    return new Date(dateStr).toLocaleString('ru-RU', {
        day: '2-digit', month: '2-digit', hour: '2-digit', minute: '2-digit'
    });
};

const StatusBadge: FC<{ status: string }> = ({ status }) => {
    const getStatusStyle = () => {
        switch (status) {
            case 'COMPLETED': return { bg: 'hsl(142 70% 45% / 0.1)', color: '#10b981', icon: CheckCircle };
            case 'FAILED': return { bg: 'hsl(0 84% 60% / 0.1)', color: '#ef4444', icon: XCircle };
            case 'RUNNING': return { bg: 'hsl(38 92% 50% / 0.1)', color: '#f59e0b', icon: Loader2 };
            default: return { bg: 'hsl(215 20% 65% / 0.1)', color: '#64748b', icon: Clock };
        }
    };
    const { bg, color, icon: Icon } = getStatusStyle();
    return (
        <span style={{ 
            backgroundColor: bg, 
            color, 
            padding: '0.125rem 0.5rem', 
            borderRadius: '4px', 
            fontSize: '0.625rem', 
            display: 'inline-flex', 
            alignItems: 'center', 
            gap: '0.25rem' 
        }}>
            <Icon size={10} className={status === 'RUNNING' ? styles.spinning : ''} />
            {status === 'COMPLETED' ? 'Выполнен' : status === 'FAILED' ? 'Ошибка' : status === 'RUNNING' ? 'Запущен' : 'Ожидает'}
        </span>
    );
};

const SectionHeader: FC<{ title: string; actions?: React.ReactNode }> = ({ title, actions }) => (
    <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', marginBottom: '0.75rem' }}>
        <h4 style={{ margin: 0, fontSize: '0.875rem', fontWeight: 600, color: 'hsl(var(--muted-foreground))' }}>
            {title}
        </h4>
        {actions}
    </div>
);

export const PipelineDetailPanel: FC<PipelineDetailPanelProps> = ({
    pipeline,
    allPipelines,
    onClose
}) => {
    const { runPipeline, isRunning, runResult } = usePipelinesStore();
    const [inputJson, setInputJson] = useState('{}');
    const [showRunSection, setShowRunSection] = useState(false);

    const { data: stats, isLoading: statsLoading } = useQuery({
        queryKey: ['pipeline-stats', pipeline.name],
        queryFn: () => api.getPipelineStats(pipeline.name),
    });

    const { data: executions, isLoading: executionsLoading } = useQuery({
        queryKey: ['pipeline-history', pipeline.name],
        queryFn: () => api.getPipelineExecutions(pipeline.name, 0, 10),
    });

    const currentIndex = useMemo(() => 
        allPipelines.findIndex(p => p.name === pipeline.name),
        [allPipelines, pipeline.name]
    );

    const hasPrev = currentIndex > 0;
    const hasNext = currentIndex < allPipelines.length - 1;

    const handlePrev = useCallback(() => {
        if (hasPrev) {
            const prevPipeline = allPipelines[currentIndex - 1];
            window.dispatchEvent(new CustomEvent('pipeline-detail-navigate', { detail: prevPipeline }));
        }
    }, [allPipelines, currentIndex, hasPrev]);

    const handleNext = useCallback(() => {
        if (hasNext) {
            const nextPipeline = allPipelines[currentIndex + 1];
            window.dispatchEvent(new CustomEvent('pipeline-detail-navigate', { detail: nextPipeline }));
        }
    }, [allPipelines, currentIndex, hasNext]);

    useEffect(() => {
        const isTypingTarget = (target: EventTarget | null) => {
            if (!(target instanceof HTMLElement)) return false;
            const tag = target.tagName.toLowerCase();
            return tag === 'input' || tag === 'textarea' || tag === 'select' || target.isContentEditable;
        };

        const blurActiveElement = () => {
            if (document.activeElement instanceof HTMLElement) {
                document.activeElement.blur();
            }
        };

        const onKeyDown = (event: KeyboardEvent) => {
            if (event.altKey || event.ctrlKey || event.metaKey || event.shiftKey) return;
            if (event.key === 'Escape') {
                event.preventDefault();
                onClose();
                return;
            }
            if (isTypingTarget(event.target)) return;

            if (event.key === 'ArrowUp' && hasPrev) {
                event.preventDefault();
                blurActiveElement();
                handlePrev();
            }
            if (event.key === 'ArrowDown' && hasNext) {
                event.preventDefault();
                blurActiveElement();
                handleNext();
            }
        };

        window.addEventListener('keydown', onKeyDown);
        return () => window.removeEventListener('keydown', onKeyDown);
    }, [handleNext, handlePrev, hasNext, hasPrev, onClose]);

    const handleRun = () => {
        try {
            const args = JSON.parse(inputJson);
            runPipeline(pipeline.name, args);
        } catch (e) {
            console.error('Некорректный JSON');
        }
    };

    const successRate = stats && stats.total > 0 
        ? Math.round((stats.completed / stats.total) * 100) 
        : 0;

    return (
        <div className={styles.detailPanelContainer}>
            <div className={styles.detailPanelHeader}>
                <button className={styles.detailBackButton} onClick={onClose}>
                    <ArrowLeft size={14} />
                    Назад
                </button>
                
                {allPipelines.length > 0 && (
                    <div className={styles.detailNavigation}>
                        <span className={styles.detailNavCounter}>
                            {currentIndex + 1}/{allPipelines.length}
                        </span>
                        <div className={styles.detailNavButtons}>
                            <button
                                className={styles.detailIconButton}
                                onClick={handlePrev}
                                disabled={!hasPrev}
                                title={hasPrev ? 'Предыдущий' : 'Нет предыдущего'}
                            >
                                <ChevronUp size={16} />
                            </button>
                            <button
                                className={styles.detailIconButton}
                                onClick={handleNext}
                                disabled={!hasNext}
                                title={hasNext ? 'Следующий' : 'Нет следующего'}
                            >
                                <ChevronDown size={16} />
                            </button>
                        </div>
                    </div>
                )}

                <div className={styles.detailHeaderRight}>
                    <button
                        className={styles.detailActionButton}
                        onClick={() => setShowRunSection(!showRunSection)}
                        title="Запустить"
                    >
                        <Play size={14} />
                    </button>
                    <button className={styles.detailActionButton} title="Статистика">
                        <BarChart3 size={14} />
                    </button>
                    <button className={`${styles.detailActionButton} ${styles.detailActionDanger}`} title="Удалить">
                        <Trash2 size={14} />
                    </button>
                </div>
            </div>

            <div className={styles.detailPanelContent}>
                <div className={styles.detailTitleSection}>
                    <h2 className={styles.detailPipelineName}>{pipeline.name}</h2>
                    <p className={styles.detailPipelineDesc}>
                        {pipeline.description || 'Нет описания'}
                    </p>
                    <div className={styles.detailPipelineMeta}>
                        <span style={{ color: 'hsl(var(--muted-foreground))' }}>
                            Этапов: {pipeline.stages?.length || 0}
                        </span>
                    </div>
                </div>

                <div className={styles.detailSection}>
                    <SectionHeader title="Структура пайплайна" />
                    <PipelineGraph stages={pipeline.stages || []} />
                </div>

                {statsLoading ? (
                    <div className={styles.detailLoading}>
                        <Spinner className={styles.spinning} size={20} />
                    </div>
                ) : stats && (
                    <div className={styles.detailSection}>
                        <SectionHeader title="Статистика" />
                        <div className={styles.detailStatsGrid}>
                            <div className={styles.detailStatItem}>
                                <span className={styles.detailStatValue}>{stats.total}</span>
                                <span className={styles.detailStatLabel}>Всего</span>
                            </div>
                            <div className={styles.detailStatItem}>
                                <span className={styles.detailStatSuccess}>{stats.completed}</span>
                                <span className={styles.detailStatLabel}>Выполнено</span>
                            </div>
                            <div className={styles.detailStatItem}>
                                <span className={styles.detailStatDanger}>{stats.failed}</span>
                                <span className={styles.detailStatLabel}>Ошибок</span>
                            </div>
                            <div className={styles.detailStatItem}>
                                <span className={styles.detailStatValue}>{successRate}%</span>
                                <span className={styles.detailStatLabel}>Успешность</span>
                            </div>
                        </div>
                    </div>
                )}

                <div className={styles.detailSection}>
                    <SectionHeader title="Последние запуски" />
                    {executionsLoading ? (
                        <div className={styles.detailLoading}>
                            <Spinner className={styles.spinning} size={16} />
                        </div>
                    ) : executions && executions.length > 0 ? (
                        <div className={styles.detailHistoryList}>
                            {executions.slice(0, 5).map((exec) => (
                                <div key={exec.id} className={styles.detailHistoryItem}>
                                    <div className={styles.detailHistoryHeader}>
                                        <StatusBadge status={exec.status} />
                                        <span className={styles.detailHistoryDate}>
                                            {formatDateTime(exec.startedAt)}
                                        </span>
                                    </div>
                                    <div className={styles.detailHistoryMeta}>
                                        <span>Длительность: {formatDuration(exec.durationMs)}</span>
                                        {exec.triggeredBy && <span>Запустил: {exec.triggeredBy}</span>}
                                    </div>
                                    {exec.errorMessage && (
                                        <div className={styles.detailHistoryError}>
                                            {exec.errorMessage.substring(0, 80)}...
                                        </div>
                                    )}
                                </div>
                            ))}
                        </div>
                    ) : (
                        <p className={styles.detailNoHistory}>Нет истории запусков</p>
                    )}
                </div>

                {showRunSection && (
                    <div className={styles.detailSection}>
                        <SectionHeader title="Запуск пайплайна" />
                        <div className={styles.detailRunSection}>
                            <textarea
                                className={styles.detailRunInput}
                                value={inputJson}
                                onChange={(e) => setInputJson(e.target.value)}
                                placeholder='{"key": "value"}'
                            />
                            <button
                                className={styles.detailRunButton}
                                onClick={handleRun}
                                disabled={isRunning}
                            >
                                {isRunning ? (
                                    <>
                                        <Loader2 size={14} className={styles.spinning} style={{ marginRight: '0.5rem' }} />
                                        Выполняется...
                                    </>
                                ) : (
                                    <>
                                        <Play size={14} style={{ marginRight: '0.5rem' }} />
                                        Запустить
                                    </>
                                )}
                            </button>
                            {runResult && (
                                <div className={styles.detailResultBlock}>
                                    <div className={styles.detailResultTitle}>Результат</div>
                                    <pre className={styles.detailResultJson}>
                                        {JSON.stringify(runResult, null, 2)}
                                    </pre>
                                </div>
                            )}
                        </div>
                    </div>
                )}
            </div>
        </div>
    );
};
