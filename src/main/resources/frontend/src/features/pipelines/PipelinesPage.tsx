import React, { FC, useEffect, useState } from 'react';
import { X, Play, GitBranch, Loader2, BarChart3, History, AlertCircle, CheckCircle, Clock } from 'lucide-react';
import { PipelineDefinition, PipelineStats, PipelineExecution } from '../../types';
import { usePipelinesStore } from './usePipelinesStore';
import { useThemeStore } from '../../state/useThemeStore';
import { usePageTitleStore } from '../../state/usePageTitleStore';
import { api } from '../../api';
import { PipelineGraph } from './components/PipelineGraph';
import { PipelineStatsChart } from './components/PipelineStatsChart';
import sharedStyles from '../knowledge/styles/shared.module.css';
import styles from './PipelinesPage.module.css';

type DetailTab = 'structure' | 'stats' | 'history';

const StatusBadge: FC<{ status: string }> = ({ status }) => {
    const getStatusStyle = () => {
        switch (status) {
            case 'COMPLETED': return { bg: 'rgba(16, 185, 129, 0.1)', color: '#10b981', icon: CheckCircle };
            case 'FAILED': return { bg: 'rgba(239, 68, 68, 0.1)', color: '#ef4444', icon: AlertCircle };
            case 'RUNNING': return { bg: 'rgba(245, 158, 11, 0.1)', color: '#f59e0b', icon: Loader2 };
            default: return { bg: 'rgba(100, 116, 139, 0.1)', color: '#64748b', icon: Clock };
        }
    };
    const { bg, color, icon: Icon } = getStatusStyle();
    return (
        <span style={{ backgroundColor: bg, color, padding: '0.125rem 0.5rem', borderRadius: '4px', fontSize: '0.625rem', display: 'inline-flex', alignItems: 'center', gap: '0.25rem' }}>
            <Icon size={10} className={status === 'RUNNING' ? styles.spinning : ''} />
            {status}
        </span>
    );
};

const PipelineDetailPanel: FC<{
    pipeline: PipelineDefinition;
    onClose: () => void;
}> = ({ pipeline, onClose }) => {
    const { runPipeline, isRunning, runResult } = usePipelinesStore();
    const [inputJson, setInputJson] = useState('{}');
    const [activeTab, setActiveTab] = useState<DetailTab>('structure');
    const [stats, setStats] = useState<PipelineStats | null>(null);
    const [executions, setExecutions] = useState<PipelineExecution[]>([]);
    const [loadingStats, setLoadingStats] = useState(false);
    const [loadingHistory, setLoadingHistory] = useState(false);

    useEffect(() => {
        if (activeTab === 'stats' && !stats) {
            setLoadingStats(true);
            api.getPipelineStats(pipeline.name)
                .then(setStats)
                .catch(console.error)
                .finally(() => setLoadingStats(false));
        }
        if (activeTab === 'history') {
            setLoadingHistory(true);
            api.getPipelineExecutions(pipeline.name, 0, 20)
                .then(setExecutions)
                .catch(console.error)
                .finally(() => setLoadingHistory(false));
        }
    }, [activeTab, pipeline.name]);

    const handleRun = () => {
        try {
            const args = JSON.parse(inputJson);
            runPipeline(pipeline.name, args);
        } catch (e) {
            alert('Некорректный JSON');
        }
    };

    const formatDate = (dateStr: string) => {
        return new Date(dateStr).toLocaleString('ru-RU', {
            day: '2-digit',
            month: '2-digit',
            hour: '2-digit',
            minute: '2-digit'
        });
    };

    const formatDuration = (ms: number | null | undefined) => {
        if (!ms) return '-';
        if (ms < 1000) return `${ms}мс`;
        return `${(ms / 1000).toFixed(1)}с`;
    };

    return (
        <>
            <div className={styles.overlay} onClick={onClose} />
            <div className={styles.detailPanel}>
                <div className={styles.detailHeader}>
                    <h3 className={styles.detailTitle}>{pipeline.name}</h3>
                    <button className={styles.closeButton} onClick={onClose}>
                        <X size={20} />
                    </button>
                </div>

                {/* Tabs */}
                <div className={styles.tabs}>
                    <button
                        className={`${styles.tab} ${activeTab === 'structure' ? styles.activeTab : ''}`}
                        onClick={() => setActiveTab('structure')}
                    >
                        <GitBranch size={14} />
                        Структура
                    </button>
                    <button
                        className={`${styles.tab} ${activeTab === 'stats' ? styles.activeTab : ''}`}
                        onClick={() => setActiveTab('stats')}
                    >
                        <BarChart3 size={14} />
                        Статистика
                    </button>
                    <button
                        className={`${styles.tab} ${activeTab === 'history' ? styles.activeTab : ''}`}
                        onClick={() => setActiveTab('history')}
                    >
                        <History size={14} />
                        История
                    </button>
                </div>

                <div className={styles.detailBody}>
                    {activeTab === 'structure' && (
                        <>
                            <div className={styles.section}>
                                <div className={styles.sectionTitle}>Описание</div>
                                <p style={{ color: 'var(--text-secondary)', fontSize: '0.875rem' }}>
                                    {pipeline.description || 'Нет описания'}
                                </p>
                            </div>

                            <div className={styles.section}>
                                <div className={styles.sectionTitle}>
                                    <GitBranch size={14} style={{ marginRight: '0.5rem' }} />
                                    Визуализация этапов
                                </div>
                                <PipelineGraph stages={pipeline.stages || []} />
                            </div>

                            <div className={styles.section}>
                                <div className={styles.sectionTitle}>
                                    <Play size={14} style={{ marginRight: '0.5rem' }} />
                                    Запуск
                                </div>
                                <div className={styles.runSection}>
                                    <textarea
                                        className={styles.runInput}
                                        value={inputJson}
                                        onChange={e => setInputJson(e.target.value)}
                                        placeholder='{"key": "value"}'
                                    />
                                    <button
                                        className={styles.runButton}
                                        onClick={handleRun}
                                        disabled={isRunning}
                                    >
                                        {isRunning ? (
                                            <>
                                                <Loader2 size={16} className={styles.spinning} style={{ marginRight: '0.5rem' }} />
                                                Выполняется...
                                            </>
                                        ) : (
                                            <>
                                                <Play size={16} style={{ marginRight: '0.5rem' }} />
                                                Запустить пайплайн
                                            </>
                                        )}
                                    </button>

                                    {runResult && (
                                        <div className={styles.resultBlock}>
                                            <div className={styles.resultTitle}>Результат</div>
                                            <pre className={styles.resultJson}>
                                                {JSON.stringify(runResult, null, 2)}
                                            </pre>
                                        </div>
                                    )}
                                </div>
                            </div>
                        </>
                    )}

                    {activeTab === 'stats' && (
                        <div className={styles.section}>
                            {loadingStats ? (
                                <div className={styles.centered}><Loader2 className={styles.spinning} /></div>
                            ) : (
                                <PipelineStatsChart stats={stats} pipelineName={pipeline.name} />
                            )}
                        </div>
                    )}

                    {activeTab === 'history' && (
                        <div className={styles.section}>
                            <div className={styles.sectionTitle}>Последние запуски</div>
                            {loadingHistory ? (
                                <div className={styles.centered}><Loader2 className={styles.spinning} /></div>
                            ) : executions.length === 0 ? (
                                <p className={styles.noData}>Нет записей о запусках</p>
                            ) : (
                                <div className={styles.historyList}>
                                    {executions.map(exec => (
                                        <div key={exec.id} className={styles.historyItem}>
                                            <div className={styles.historyHeader}>
                                                <StatusBadge status={exec.status} />
                                                <span className={styles.historyDate}>
                                                    {formatDate(exec.startedAt)}
                                                </span>
                                            </div>
                                            <div className={styles.historyMeta}>
                                                <span>Длительность: {formatDuration(exec.durationMs)}</span>
                                                {exec.triggeredBy && <span>Запустил: {exec.triggeredBy}</span>}
                                            </div>
                                            {exec.errorMessage && (
                                                <div className={styles.historyError}>
                                                    {exec.errorMessage}
                                                </div>
                                            )}
                                        </div>
                                    ))}
                                </div>
                            )}
                        </div>
                    )}
                </div>
            </div>
        </>
    );
};

export const PipelinesPage: FC = () => {
    const {
        pipelines,
        isLoading,
        error,
        selectedPipeline,
        fetchPipelines,
        selectPipeline,
        reset
    } = usePipelinesStore();

    const contentLayout = useThemeStore(state => state.contentLayout);
    const setTitle = usePageTitleStore(state => state.setTitle);

    useEffect(() => {
        fetchPipelines();
        return () => {
            reset();
            setTitle(null);
        };
    }, [fetchPipelines, reset, setTitle]);

    useEffect(() => {
        setTitle(null);
    }, [setTitle]);

    const renderContent = () => {
        if (isLoading && pipelines.length === 0) {
            return (
                <div className={styles.centered}>
                    <div className={styles.spinner} />
                </div>
            );
        }

        if (error) {
            return (
                <div className={styles.centered}>
                    <div className={styles.errorAlert}>
                        Не удалось загрузить пайплайны: {error.message}
                    </div>
                </div>
            );
        }

        if (pipelines.length === 0) {
            return (
                <div className={styles.centered}>
                    <p>Нет зарегистрированных пайплайнов</p>
                </div>
            );
        }

        return (
            <div className={styles.grid}>
                {pipelines.map(pipeline => (
                    <div
                        key={pipeline.name}
                        className={styles.pipelineCard}
                        onClick={() => selectPipeline(pipeline)}
                    >
                        <div className={styles.cardHeader}>
                            <h4 className={styles.cardTitle}>{pipeline.name}</h4>
                            <span className={styles.stageCount}>
                                {pipeline.stages?.length || 0} этапов
                            </span>
                        </div>
                        <p className={styles.cardDescription}>
                            {pipeline.description || 'Нет описания'}
                        </p>
                        <div className={styles.graphPreview}>
                            <PipelineGraph stages={pipeline.stages?.slice(0, 3) || []} />
                        </div>
                    </div>
                ))}
            </div>
        );
    };

    const containerClass = `${sharedStyles.pageContainer} ${contentLayout === 'centered' ? sharedStyles.centeredLayout : ''}`;

    return (
        <div className={containerClass}>
            <div className={sharedStyles.layout}>
                <div className={sharedStyles.content}>
                    <div className={sharedStyles.contentInner}>
                        {/* Page Header */}
                        <div className={sharedStyles.pageHeader}>
                            <h1 className={sharedStyles.pageTitle}>Пайплайны ({pipelines.length})</h1>
                            <div className={sharedStyles.pageHeaderActions}>
                            </div>
                        </div>

                        {renderContent()}
                    </div>
                </div>
            </div>

            {selectedPipeline && (
                <PipelineDetailPanel
                    pipeline={selectedPipeline}
                    onClose={() => selectPipeline(null)}
                />
            )}
        </div>
    );
};
