import React, { FC, useState, useEffect, useCallback } from 'react';
import { Plus, Loader2, X } from 'lucide-react';
import toast from 'react-hot-toast';
import { useQueryClient } from '@tanstack/react-query';
import { SearchInput } from '../../../components/SearchInput';
import { useModelsStore } from '../useModelsStore';
import { api } from '../../../api';
import { PullModelPanel } from './PullModelPanel';
import styles from './ModelsPageToolbar.module.css';

/**
 * Панель инструментов для управления моделями.
 *
 * ИЗМЕНЕНИЕ: Убедились, что кнопка использует className={styles.primaryButton},
 * который теперь полностью определен в локальном CSS модуле.
 */
export const ModelsPageToolbar: FC = () => {
    const {
        searchTerm, setSearchTerm,
        isPulling, pullProgress, setPullState,
        activePullTaskId, setActivePullTaskId
    } = useModelsStore();

    const queryClient = useQueryClient();
    const [isPanelOpen, setIsPanelOpen] = useState(false);

    const finishPull = useCallback(() => {
        setPullState(false, null);
        setActivePullTaskId(null);
        queryClient.invalidateQueries({ queryKey: ['models'] });
    }, [queryClient, setPullState, setActivePullTaskId]);

    const subscribeToProgress = useCallback(async (taskId: string) => {
        if (!pullProgress) {
            setPullState(true, "Инициализация...");
        }

        try {
            for await (const event of api.trackTaskStream(taskId)) {
                if (event.type === 'status_update') {
                    setPullState(true, event.text);
                } else if (event.type === 'done') {
                    toast.success(event.message);
                    finishPull();
                    return;
                } else if (event.type === 'error') {
                    if (event.message.includes("не найдена")) {
                        finishPull();
                    } else {
                        toast.error(event.message);
                        finishPull();
                    }
                    return;
                }
            }
        } catch (e: any) {
            console.error("SSE Stream connection lost:", e);
        }
    }, [finishPull, pullProgress, setPullState]);

    useEffect(() => {
        if (activePullTaskId && !isPulling) {
            subscribeToProgress(activePullTaskId);
        }
    }, [activePullTaskId, isPulling, subscribeToProgress]);

    const handlePullStarted = (taskId: string, modelName: string) => {
        setActivePullTaskId(taskId);
        setPullState(true, `Загрузка ${modelName}...`);
        subscribeToProgress(taskId);
    };

    const handleCancelPull = async () => {
        if (!activePullTaskId) return;
        if (!confirm('Прервать загрузку модели?')) return;

        try {
            await api.cancelPullTask(activePullTaskId);
            toast.success('Загрузка отменена');
        } finally {
            finishPull();
        }
    };

    return (
        <>
            <div className={styles.toolbar}>
                {isPulling && (
                    <div className={styles.pullStatusContainer}>
                        <div className={styles.pullContent} title={pullProgress || ''}>
                            <Loader2 className={styles.spinnerIcon} size={16} />
                            <span>{pullProgress}</span>
                        </div>
                        <button
                            className={styles.cancelPullBtn}
                            onClick={handleCancelPull}
                            title="Отменить загрузку"
                        >
                            <X size={16} />
                        </button>
                    </div>
                )}

                <div className={styles.searchWrapper}>
                    <SearchInput
                        value={searchTerm}
                        onChange={setSearchTerm}
                        placeholder="Найти модель..."
                        isAlwaysHighlighted={!!searchTerm}
                    />
                </div>

                <div className={styles.actions}>
                    {/* Кнопка с восстановленной версткой */}
                    <button
                        className={styles.primaryButton}
                        onClick={() => setIsPanelOpen(true)}
                        disabled={isPulling}
                    >
                        <Plus size={18} />
                        <span>Скачать модель</span>
                    </button>
                </div>
            </div>

            <PullModelPanel
                isOpen={isPanelOpen}
                onClose={() => setIsPanelOpen(false)}
                onPullStarted={handlePullStarted}
            />
        </>
    );
};
