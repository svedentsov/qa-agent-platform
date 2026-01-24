import React, { FC, useState, useEffect, useCallback } from 'react';
import { Plus, Loader2, X } from 'lucide-react';
import toast from 'react-hot-toast';
import { useQueryClient } from '@tanstack/react-query';
import { SearchInput } from '../../../components/SearchInput';
import { useModelsStore } from '../useModelsStore';
import { api } from '../../../api';
import { Modal } from '../../../components/Modal';
import styles from './ModelsPageToolbar.module.css';

export const ModelsPageToolbar: FC = () => {
    const {
        searchTerm, setSearchTerm,
        isPulling, pullProgress, setPullState,
        activePullTaskId, setActivePullTaskId
    } = useModelsStore();

    const queryClient = useQueryClient();
    const [isPullModalOpen, setIsPullModalOpen] = useState(false);
    const [pullModelName, setPullModelName] = useState('');

    const finishPull = useCallback((success: boolean = true) => {
        setPullState(false, null);
        setActivePullTaskId(null);
        setPullModelName('');
        queryClient.invalidateQueries({ queryKey: ['models'] });
    }, [queryClient, setPullState, setActivePullTaskId]);

    const subscribeToProgress = useCallback(async (taskId: string) => {
        setPullState(true, pullProgress || "Инициализация...");

        try {
            for await (const event of api.trackTaskStream(taskId)) {
                if (event.type === 'status_update') {
                    // Здесь получаем от бэкенда строку: "name | speed | %"
                    setPullState(true, event.text);
                } else if (event.type === 'done') {
                    toast.success(event.message);
                    finishPull(true);
                    return;
                } else if (event.type === 'error') {
                    // Если ошибка "задача не найдена", значит она завершилась пока мы были оффлайн
                    if (event.message.includes("не найдена")) {
                        finishPull(false);
                    } else {
                        toast.error(event.message);
                        finishPull(false);
                    }
                    return;
                }
            }
        } catch (e: any) {
            // Ошибка сети или разрыв стрима. Стор сохранит ID задачи,
            // и при следующем рендере useEffect попытается переподключиться.
            console.error("SSE Stream connection lost:", e);
        }
    }, [finishPull, pullProgress, setPullState]);

    useEffect(() => {
        if (activePullTaskId && !isPulling) {
            log.info("Обнаружена активная задача загрузки. Восстановление подписки...");
            subscribeToProgress(activePullTaskId);
        }
    }, [activePullTaskId, isPulling, subscribeToProgress]);

    const handlePull = async () => {
        if (!pullModelName) return;
        setIsPullModalOpen(false);

        try {
            const response = await api.pullModel(pullModelName);
            setActivePullTaskId(response.taskId);
            subscribeToProgress(response.taskId);
        } catch (e: any) {
            toast.error(`Ошибка запуска: ${e.message}`);
            finishPull(false);
        }
    };

    const handleCancelPull = async () => {
        if (!activePullTaskId) return;
        if (!confirm('Прервать загрузку модели?')) return;

        try {
            await api.cancelPullTask(activePullTaskId);
            toast.success('Загрузка отменена');
        } finally {
            finishPull(false);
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
                    <button
                        className={styles.primaryButton}
                        onClick={() => setIsPullModalOpen(true)}
                        disabled={isPulling}
                    >
                        <Plus size={18} />
                        <span>Скачать модель</span>
                    </button>
                </div>
            </div>

            <Modal isOpen={isPullModalOpen} onClose={() => setIsPullModalOpen(false)} title="Скачать новую модель">
                <div className={styles.pullForm}>
                    <p className={styles.pullHint}>
                        Введите название из библиотеки <a href="https://ollama.com/library" target="_blank" rel="noreferrer">Ollama</a>
                    </p>
                    <input
                        className={styles.pullInput}
                        value={pullModelName}
                        onChange={e => setPullModelName(e.target.value)}
                        placeholder="например: codellama:7b"
                        autoFocus
                        onKeyDown={(e) => e.key === 'Enter' && handlePull()}
                    />
                    <div className={styles.pullActions}>
                        <button
                            className={styles.submitBtn}
                            onClick={handlePull}
                            disabled={!pullModelName}
                        >
                            Начать загрузку
                        </button>
                    </div>
                </div>
            </Modal>
        </>
    );
};
