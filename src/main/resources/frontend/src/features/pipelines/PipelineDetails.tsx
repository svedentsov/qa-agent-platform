import React, { FC, useState, useEffect, useRef, useCallback } from 'react';
import { GitBranch, BarChart3, History, Loader2, Play, AlertCircle, CheckCircle, XCircle, Clock } from 'lucide-react';
import { useMutation, useQuery } from '@tanstack/react-query';
import { api } from '../../api';
import type { AgentResult } from '../agents/types';
import type { PipelineDefinition, PipelineExecution, PipelineStats } from './types/pipelineApiTypes';
import toast from 'react-hot-toast';
import { usePageTitleStore } from '../../state/usePageTitleStore';
import { usePipelinesStore } from './usePipelinesStore';
import { parsePipelineRunArguments, pipelineRunArgumentsErrorMessage } from './pipelineRunArguments';
import { PipelineGraph } from './components/PipelineGraph';
import { PipelineStatsChart } from './components/PipelineStatsChart';
import { PipelineDetailsToolbar } from './components/PipelineDetailsToolbar';
import styles from './PipelineDetails.module.css';

const formatDuration = (ms: number | null | undefined): string => {
    if (!ms) return '-';
    if (ms < 1000) return `${ms}ms`;
    if (ms < 60000) return `${(ms / 1000).toFixed(2)}s`;
    const minutes = Math.floor(ms / 60000);
    const seconds = Math.floor((ms % 60000) / 1000);
    return `${minutes}m ${seconds}s`;
};

const formatDateTime = (dateStr: string | null): string => {
    if (!dateStr) return '-';
    return new Date(dateStr).toLocaleString('ru-RU', {
        day: '2-digit', month: '2-digit', hour: '2-digit', minute: '2-digit'
    });
};

const StructureView: FC<{ pipeline: PipelineDefinition }> = ({ pipeline }) => {
    return (
        <div className={styles.structureContainer}>
            <div className={styles.section}>
                <div className={styles.sectionHeader}>
                    <GitBranch size={18} />
                    <h4>Описание</h4>
                </div>
                <p className={styles.sectionDesc}>
                    {pipeline.description || 'Нет описания'}
                </p>
            </div>

            <div className={styles.section}>
                <div className={styles.sectionHeader}>
                    <GitBranch size={18} />
                    <h4>Этапы пайплайна</h4>
                </div>
                <PipelineGraph stages={pipeline.stages || []} />
            </div>
        </div>
    );
};

const StatsView: FC<{ pipeline: PipelineDefinition }> = ({ pipeline }) => {
    const { data: stats, isLoading: statsLoading } = useQuery({
        queryKey: ['pipeline-stats', pipeline.name],
        queryFn: () => api.getPipelineStats(pipeline.name),
    });

    const { data: executions, isLoading: historyLoading } = useQuery({
        queryKey: ['pipeline-history', pipeline.name],
        queryFn: () => api.getPipelineExecutions(pipeline.name, 0, 20),
    });

    if (statsLoading || historyLoading) {
        return <div className={styles.loadingCenter}><Loader2 className="animate-spin" /></div>;
    }

    const successRate = stats && stats.total > 0 ? (stats.completed / stats.total) * 100 : 0;

    return (
        <div className={styles.statsContainer}>
            {stats && (
                <div className={styles.statsCard}>
                    <div className={styles.statItem}>
                        <BarChart3 size={20} className={styles.statIcon} />
                        <div>
                            <div className={styles.statValue}>{stats.total}</div>
                            <div className={styles.statLabel}>Всего запусков</div>
                        </div>
                    </div>
                    <div className={styles.statItem}>
                        <CheckCircle size={20} className={styles.statIconSuccess} />
                        <div>
                            <div className={styles.statValueSuccess}>{stats.completed}</div>
                            <div className={styles.statLabel}>Выполнено</div>
                        </div>
                    </div>
                    <div className={styles.statItem}>
                        <XCircle size={20} className={styles.statIconDanger} />
                        <div>
                            <div className={styles.statValueDanger}>{stats.failed}</div>
                            <div className={styles.statLabel}>Ошибок</div>
                        </div>
                    </div>
                    <div className={styles.statItem}>
                        <Clock size={20} className={styles.statIcon} />
                        <div>
                            <div className={styles.statValue}>{successRate.toFixed(1)}%</div>
                            <div className={styles.statLabel}>Успешность</div>
                        </div>
                    </div>
                </div>
            )}

            {stats && (
                <div className={styles.statsChart}>
                    <PipelineStatsChart 
                        stats={{
                            total: stats.total,
                            completed: stats.completed,
                            failed: stats.failed,
                            avgDuration: null
                        }}
                        pipelineName={pipeline.name}
                    />
                </div>
            )}

            <div className={styles.historySection}>
                <h4 className={styles.sectionTitle}>Последние запуски</h4>
                {executions && executions.length > 0 ? (
                    <div className={styles.historyList}>
                        {executions.map((exec: PipelineExecution) => (
                            <div key={exec.id} className={styles.historyItem}>
                                <div className={styles.historyStatus}>
                                    {exec.status === 'COMPLETED' ? (
                                        <CheckCircle size={14} className={styles.statusSuccess} />
                                    ) : exec.status === 'FAILED' ? (
                                        <XCircle size={14} className={styles.statusDanger} />
                                    ) : (
                                        <Clock size={14} className={styles.statusRunning} />
                                    )}
                                </div>
                                <div className={styles.historyInfo}>
                                    <span className={styles.historyDuration}>{formatDuration(exec.durationMs)}</span>
                                    <span className={styles.historyTime}>{formatDateTime(exec.startedAt)}</span>
                                </div>
                                {exec.errorMessage && (
                                    <span className={styles.historyError} title={exec.errorMessage}>
                                        {exec.errorMessage.substring(0, 50)}...
                                    </span>
                                )}
                            </div>
                        ))}
                    </div>
                ) : (
                    <p className={styles.noHistory}>Нет истории запусков</p>
                )}
            </div>
        </div>
    );
};

const RunView: FC<{ pipeline: PipelineDefinition }> = ({ pipeline }) => {
    const { runPipeline, isRunning, runResult } = usePipelinesStore();
    const [input, setInput] = useState('{}');

    const handleRun = () => {
        try {
            const args = parsePipelineRunArguments(input);
            runPipeline(pipeline.name, args);
        } catch (error) {
            toast.error(pipelineRunArgumentsErrorMessage(error));
        }
    };

    return (
        <div className={styles.runContainer}>
            <div className={styles.runSection}>
                <div className={styles.sectionHeader}>
                    <Play size={18} />
                    <h4>Входные данные</h4>
                </div>
                <textarea
                    className={styles.runInput}
                    value={input}
                    onChange={(e) => setInput(e.target.value)}
                    placeholder='{"key": "value"}'
                />
                <button
                    className={styles.runButton}
                    onClick={handleRun}
                    disabled={isRunning}
                >
                    {isRunning ? (
                        <>
                            <Loader2 size={16} className="animate-spin" style={{ marginRight: '0.5rem' }} />
                            Выполняется...
                        </>
                    ) : (
                        <>
                            <Play size={16} style={{ marginRight: '0.5rem' }} />
                            Запустить пайплайн
                        </>
                    )}
                </button>
            </div>

            {runResult && (
                <div className={styles.resultBlock}>
                    <div className={styles.resultTitle}>Результат</div>
                    <pre className={styles.resultJson}>
                        {JSON.stringify(runResult, null, 2)}
                    </pre>
                </div>
            )}
        </div>
    );
};

export const PipelineDetails: FC<{ pipeline: PipelineDefinition; onBack: () => void }> = ({ pipeline, onBack }) => {
    const [activeTab, setActiveTab] = useState('structure');
    const [viewMode, setViewMode] = useState<'run' | 'build'>('build');
    const { setToolbar, setTitle } = usePageTitleStore();

    useEffect(() => {
        setTitle(null);
        setToolbar(
            <PipelineDetailsToolbar
                pipeline={pipeline}
                onBack={onBack}
                viewMode={viewMode}
                setViewMode={setViewMode}
            />
        );
        return () => setToolbar(null);
    }, [pipeline, onBack, viewMode]);

    return (
        <div className={styles.container}>
            {viewMode === 'build' && (
                <div className={styles.sidebar}>
                    <div className={styles.menuList}>
                        {[
                            { id: 'structure', label: 'Структура', icon: GitBranch, desc: 'Этапы' },
                            { id: 'stats', label: 'Статистика', icon: BarChart3, desc: 'Метрики' },
                            { id: 'history', label: 'История', icon: History, desc: 'Запуски' }
                        ].map(item => (
                            <button key={item.id} className={`${styles.menuItem} ${activeTab === item.id ? styles.active : ''}`} onClick={() => setActiveTab(item.id)}>
                                <item.icon className={styles.menuIcon} />
                                <div style={{display:'flex', flexDirection:'column'}}>
                                    <span>{item.label}</span>
                                    <span style={{fontSize:'0.7rem', opacity:0.7}}>{item.desc}</span>
                                </div>
                            </button>
                        ))}
                    </div>
                </div>
            )}
            <div className={styles.content}>
                <div className={`${styles.scrollArea} customScrollbar`} style={{padding: viewMode === 'run' ? 0 : '1.5rem'}}>
                    {viewMode === 'run' ? (
                        <RunView pipeline={pipeline} />
                    ) : activeTab === 'structure' ? (
                        <StructureView pipeline={pipeline} />
                    ) : activeTab === 'stats' ? (
                        <StatsView pipeline={pipeline} />
                    ) : activeTab === 'history' ? (
                        <StatsView pipeline={pipeline} />
                    ) : (
                        <div className={styles.emptyState}>Раздел не найден</div>
                    )}
                </div>
            </div>
        </div>
    );
};
