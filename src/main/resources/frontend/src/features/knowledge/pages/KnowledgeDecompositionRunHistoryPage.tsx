import React, { useCallback, useEffect, useMemo, useState } from 'react';
import { Download, GitCompare, Loader2, RefreshCw, Square } from 'lucide-react';
import toast from 'react-hot-toast';
import { Button } from '../../../components';
import type {
    KnowledgeDecompositionRun,
    KnowledgeDecompositionRunComparisonResponse,
    KnowledgeDecompositionRunExportResponse,
} from '../../../types';
import * as knowledgeApi from '../api/knowledgeApi';
import styles from './KnowledgeDecompositionWorkspace.module.css';

const isActive = (run: KnowledgeDecompositionRun) => run.status === 'QUEUED' || run.status === 'RUNNING';

const saveExport = (data: KnowledgeDecompositionRunExportResponse) => {
    const blob = new Blob([JSON.stringify(data, null, 2)], { type: 'application/json' });
    const url = URL.createObjectURL(blob);
    const link = document.createElement('a');
    link.href = url;
    link.download = `knowledge-decomposition-run-${data.run.id}.json`;
    link.click();
    URL.revokeObjectURL(url);
};

export const KnowledgeDecompositionRunHistoryPage: React.FC = () => {
    const [runs, setRuns] = useState<KnowledgeDecompositionRun[]>([]);
    const [selectedRunId, setSelectedRunId] = useState<string | null>(null);
    const [baselineRunId, setBaselineRunId] = useState<string | null>(null);
    const [comparison, setComparison] = useState<KnowledgeDecompositionRunComparisonResponse | null>(null);
    const [exportPreview, setExportPreview] = useState<KnowledgeDecompositionRunExportResponse | null>(null);
    const [error, setError] = useState<string | null>(null);
    const [isLoading, setIsLoading] = useState(false);
    const [isBusy, setIsBusy] = useState(false);

    const selectedRun = useMemo(
        () => runs.find((run) => run.id === selectedRunId) ?? runs[0] ?? null,
        [runs, selectedRunId],
    );
    const baselineRun = useMemo(
        () => runs.find((run) => run.id === baselineRunId) ?? runs.find((run) => run.id !== selectedRun?.id) ?? null,
        [baselineRunId, runs, selectedRun?.id],
    );

    const loadRuns = useCallback(async () => {
        setIsLoading(true);
        setError(null);
        try {
            const loaded = await knowledgeApi.getKnowledgeDecompositionRuns(100);
            setRuns(loaded);
            setSelectedRunId((current) => current ?? loaded[0]?.id ?? null);
            setBaselineRunId((current) => current ?? loaded.find((run) => run.id !== loaded[0]?.id)?.id ?? null);
        } catch (loadError) {
            const message = loadError instanceof Error ? loadError.message : 'Не удалось загрузить историю запусков';
            setError(message);
        } finally {
            setIsLoading(false);
        }
    }, []);

    useEffect(() => {
        void loadRuns();
    }, [loadRuns]);

    const handleCancel = useCallback(async (run: KnowledgeDecompositionRun) => {
        setIsBusy(true);
        setError(null);
        try {
            const updated = await knowledgeApi.cancelKnowledgeDecompositionRun(run.id);
            setRuns((current) => current.map((item) => item.id === updated.id ? updated : item));
            toast.success('Запуск отменен');
        } catch (cancelError) {
            const message = cancelError instanceof Error ? cancelError.message : 'Не удалось отменить запуск';
            setError(message);
            toast.error(message);
        } finally {
            setIsBusy(false);
        }
    }, []);

    const handleExport = useCallback(async (runId: string) => {
        setIsBusy(true);
        setError(null);
        try {
            const data = await knowledgeApi.exportKnowledgeDecompositionRun(runId);
            setExportPreview(data);
            saveExport(data);
            toast.success('Экспорт подготовлен');
        } catch (exportError) {
            const message = exportError instanceof Error ? exportError.message : 'Не удалось экспортировать запуск';
            setError(message);
            toast.error(message);
        } finally {
            setIsBusy(false);
        }
    }, []);

    const handleCompare = useCallback(async () => {
        if (!selectedRun?.id || !baselineRun?.id || selectedRun.id === baselineRun.id) {
            setError('Выберите два разных запуска для сравнения');
            return;
        }
        setIsBusy(true);
        setError(null);
        try {
            const result = await knowledgeApi.compareKnowledgeDecompositionRuns(selectedRun.id, baselineRun.id);
            setComparison(result);
            toast.success('Сравнение выполнено');
        } catch (compareError) {
            const message = compareError instanceof Error ? compareError.message : 'Не удалось сравнить запуски';
            setError(message);
            toast.error(message);
        } finally {
            setIsBusy(false);
        }
    }, [baselineRun?.id, selectedRun?.id]);

    return (
        <main className={styles.page}>
            <div className={styles.header}>
                <div>
                    <h1>История декомпозиции</h1>
                    <p>Мониторинг запусков, отмена активных run, экспорт результата и сравнение повторных прогонов.</p>
                </div>
                <div className={styles.toolbar}>
                    <Button variant="secondary" icon={isLoading ? <Loader2 size={16} /> : <RefreshCw size={16} />} onClick={() => void loadRuns()} disabled={isLoading}>
                        Обновить
                    </Button>
                    <Button icon={<GitCompare size={16} />} onClick={() => void handleCompare()} disabled={isBusy || !selectedRun || !baselineRun}>
                        Сравнить
                    </Button>
                </div>
            </div>

            {error && <div className={styles.error}>{error}</div>}

            <div className={styles.layout}>
                <section className={styles.panel}>
                    <h2>Запуски</h2>
                    <div className={styles.list}>
                        {runs.map((run) => (
                            <button
                                key={run.id}
                                type="button"
                                className={`${styles.runButton} ${run.id === selectedRun?.id ? styles.runButtonActive : ''}`}
                                onClick={() => setSelectedRunId(run.id)}
                            >
                                <strong>{run.status} · {run.qualityStatus ?? 'без quality gate'}</strong>
                                <span className={styles.meta}>{run.sourceType} · {run.sourceId}</span>
                                <span className={styles.meta}>
                                    Фрагменты: {run.totalFragments ?? 0} · score {Math.round((run.qualityScore ?? 0) * 100)}% · ${run.llmCostEstimate ?? 0}
                                </span>
                                <span className={styles.meta}>
                                    Категории: {run.categorySnapshotCount ?? 0}{run.categorySnapshotHash ? ` · ${run.categorySnapshotHash}` : ''}
                                </span>
                                <span className={styles.meta}>{run.createdAt}</span>
                            </button>
                        ))}
                    </div>
                </section>

                <section className={styles.panel}>
                    <h2>Управление запуском</h2>
                    {selectedRun ? (
                        <>
                            <div className={styles.metricGrid}>
                                <span className={styles.metric}>Статус: {selectedRun.status}</span>
                                <span className={styles.metric}>Фрагменты: {selectedRun.totalFragments ?? 0}</span>
                                <span className={styles.metric}>Ошибки: {selectedRun.errorCount ?? 0}</span>
                                <span className={styles.metric}>Input tokens: {selectedRun.tokenInput ?? 0}</span>
                                <span className={styles.metric}>Output tokens: {selectedRun.tokenOutput ?? 0}</span>
                                <span className={styles.metric}>Cost: ${selectedRun.llmCostEstimate ?? 0}</span>
                                <span className={styles.metric}>Категории: {selectedRun.categorySnapshotCount ?? 0}</span>
                                <span className={styles.metric}>Snapshot: {selectedRun.categorySnapshotHash ?? 'нет'}</span>
                            </div>
                            {Boolean(selectedRun.categorySnapshot?.length) && (
                                <div className={styles.tagRow}>
                                    {selectedRun.categorySnapshot?.slice(0, 16).map((category) => (
                                        <span key={`${category.key}-${category.specHash ?? ''}`}>
                                            {category.name ?? category.key} · {category.defaultFragmentType ?? 'TYPE'}
                                        </span>
                                    ))}
                                </div>
                            )}
                            <div className={styles.toolbar}>
                                <Button variant="secondary" icon={<Download size={16} />} onClick={() => void handleExport(selectedRun.id)} disabled={isBusy}>
                                    Экспорт JSON
                                </Button>
                                <Button
                                    variant="secondary"
                                    icon={<Square size={16} />}
                                    onClick={() => void handleCancel(selectedRun)}
                                    disabled={isBusy || !isActive(selectedRun)}
                                >
                                    Отменить
                                </Button>
                            </div>
                            <label className={styles.field}>
                                <span>Baseline для сравнения</span>
                                <select className={styles.select} value={baselineRun?.id ?? ''} onChange={(event) => setBaselineRunId(event.target.value || null)}>
                                    {runs.filter((run) => run.id !== selectedRun.id).map((run) => (
                                        <option key={run.id} value={run.id}>
                                            {run.status} · {run.qualityStatus ?? 'без оценки'} · {run.createdAt}
                                        </option>
                                    ))}
                                </select>
                            </label>
                        </>
                    ) : (
                        <span className={styles.meta}>Запуски не найдены</span>
                    )}

                    {comparison && (
                        <>
                            <h3>Сравнение</h3>
                            <div className={styles.metricGrid}>
                                <span className={styles.metric}>Добавлено: {comparison.addedCount}</span>
                                <span className={styles.metric}>Удалено: {comparison.removedCount}</span>
                                <span className={styles.metric}>Изменено: {comparison.changedCount}</span>
                                <span className={styles.metric}>Без изменений: {comparison.unchangedCount}</span>
                                <span className={styles.metric}>Quality delta: {comparison.qualityDelta}</span>
                                <span className={styles.metric}>Фрагменты: {comparison.currentFragmentCount}/{comparison.baselineFragmentCount}</span>
                            </div>
                            <table className={styles.table}>
                                <thead>
                                <tr>
                                    <th>Тип</th>
                                    <th>Фрагмент</th>
                                    <th>Причина</th>
                                </tr>
                                </thead>
                                <tbody>
                                {[...comparison.added.map((item) => ['Добавлен', item] as const),
                                    ...comparison.removed.map((item) => ['Удален', item] as const),
                                    ...comparison.changed.map((item) => ['Изменен', item] as const)].slice(0, 20).map(([kind, item]) => (
                                    <tr key={`${kind}-${item.fragmentId}-${item.title}`}>
                                        <td>{kind}</td>
                                        <td>{item.title ?? item.fragmentId}</td>
                                        <td>{item.changeReason}</td>
                                    </tr>
                                ))}
                                </tbody>
                            </table>
                        </>
                    )}

                    {exportPreview && (
                        <>
                            <h3>Последний экспорт</h3>
                            <pre className={styles.pre}>
                                {JSON.stringify({
                                    runId: exportPreview.run.id,
                                    fragments: exportPreview.fragments.length,
                                    relations: exportPreview.relations.length,
                                    events: exportPreview.events.length,
                                    quality: exportPreview.quality.qualityStatus,
                                }, null, 2)}
                            </pre>
                        </>
                    )}
                </section>
            </div>
        </main>
    );
};

export default KnowledgeDecompositionRunHistoryPage;
