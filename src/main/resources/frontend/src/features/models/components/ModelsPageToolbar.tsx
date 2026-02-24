import React, { FC, useState, useEffect, useCallback } from 'react';
import { Plus, Loader2, X } from 'lucide-react';
import toast from 'react-hot-toast';
import { useQueryClient } from '@tanstack/react-query';
import { useModelsStore } from '../useModelsStore';
import * as modelsApi from '../api/modelsApi';
import { PullModelPanel } from './PullModelPanel';
import { Button } from '../../../components';
import styles from './ModelsPageToolbar.module.css';

export const ModelsPageToolbar: FC = () => {
    const {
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
            for await (const event of modelsApi.trackTaskStream(taskId)) {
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
            await modelsApi.cancelPullTask(activePullTaskId);
            toast.success('Загрузка отменена');
        } finally {
            finishPull();
        }
    };

    return (
        <>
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

            <Button
                variant="primary"
                icon={<Plus size={18} />}
                onClick={() => setIsPanelOpen(true)}
                disabled={isPulling}
            >
                Скачать модель
            </Button>

            <PullModelPanel
                isOpen={isPanelOpen}
                onClose={() => setIsPanelOpen(false)}
                onPullStarted={handlePullStarted}
            />
        </>
    );
};
