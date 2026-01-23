import React, { FC, useState, useEffect } from 'react';
import { Plus, Loader2, X } from 'lucide-react';
import toast from 'react-hot-toast';
import { useQueryClient } from '@tanstack/react-query';
import { SearchInput } from '../../../components/SearchInput';
import { useModelsStore } from '../useModelsStore';
import { api } from '../../../api';
import { Modal } from '../../../components/Modal';
import styles from './ModelsPageToolbar.module.css';

export const ModelsPageToolbar: FC = () => {
    const { searchTerm, setSearchTerm, isPulling, pullProgress, setPullState, activePullTaskId, setActivePullTaskId } = useModelsStore();
    const queryClient = useQueryClient();

    const [isPullModalOpen, setIsPullModalOpen] = useState(false);
    const [pullModelName, setPullModelName] = useState('');

    // Функция завершения процесса: сбрасывает состояние (кеш) и обновляет список
    const finishPull = () => {
        setPullState(false, null);
        setActivePullTaskId(null);
        setPullModelName('');
        queryClient.invalidateQueries({ queryKey: ['models'] });
    }

    const subscribeToProgress = async (taskId: string) => {
        // Устанавливаем начальное состояние, если его нет
        if (!isPulling) {
            setPullState(true, pullProgress || "Подключение к задаче...");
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
                    toast.error(event.message);
                    finishPull();
                    return;
                }
            }
        } catch (e: any) {
            console.error("Stream error:", e);
            // Не сбрасываем состояние при ошибке сети (например, при релоаде страницы),
            // чтобы пользователь видел, что процесс идет (или висел)
        }
    };

    useEffect(() => {
        if (activePullTaskId) {
            subscribeToProgress(activePullTaskId);
        }
        // eslint-disable-next-line react-hooks/exhaustive-deps
    }, []);

    const handlePull = async () => {
        if (!pullModelName) return;

        setIsPullModalOpen(false);
        setPullState(true, "Запуск задачи...");

        try {
            const response = await api.pullModel(pullModelName);
            const taskId = response.taskId;

            setActivePullTaskId(taskId);
            subscribeToProgress(taskId);

        } catch (e: any) {
            toast.error(`Не удалось запустить загрузку: ${e.message}`);
            setPullState(false, null);
        }
    };

    const handleCancelPull = async () => {
        if (!activePullTaskId) return;
        if (!confirm('Остановить скачивание? Частично скачанные данные могут остаться в кэше Ollama.')) return;

        try {
            await api.cancelPullTask(activePullTaskId);
            toast.success('Скачивание отменено');
        } catch (e: any) {
            // Даже если сервер вернул ошибку (например, задача уже завершилась),
            // мы все равно должны очистить UI
            console.error("Cancel task error:", e);
        } finally {
            // Очищаем кеш состояния в любом случае
            finishPull();
        }
    };

    const onKeyDown = (e: React.KeyboardEvent) => {
        if (e.key === 'Enter') {
            e.preventDefault();
            handlePull();
        }
    };

    return (
        <>
            <div className={styles.toolbar}>
                {isPulling && (
                    <div className={styles.pullStatusContainer} title={pullProgress || 'Загрузка...'}>
                        <div className={styles.pullContent}>
                            <Loader2 className="animate-spin" size={14} />
                            <span>{pullProgress}</span>
                        </div>
                        <button
                            className={styles.cancelPullBtn}
                            onClick={handleCancelPull}
                            title="Отменить скачивание"
                        >
                            <X size={14} />
                        </button>
                    </div>
                )}

                <div className={styles.searchWrapper}>
                    <SearchInput
                        value={searchTerm}
                        onChange={setSearchTerm}
                        placeholder="Поиск моделей..."
                        isAlwaysHighlighted={!!searchTerm}
                    />
                </div>

                <div className={styles.actions}>
                    <button
                        className={styles.primaryButton}
                        onClick={() => setIsPullModalOpen(true)}
                        disabled={isPulling}
                    >
                        <Plus size={16} />
                        <span>Скачать модель</span>
                    </button>
                </div>
            </div>

            <Modal isOpen={isPullModalOpen} onClose={() => setIsPullModalOpen(false)} title="Скачать модель">
                <div className={styles.pullForm}>
                    <p className={styles.pullHint}>
                        Имя модели из <a href="https://ollama.com/library" target="_blank" rel="noreferrer">Ollama Library</a> (напр. <code>llama3</code>)
                    </p>
                    <input
                        className={styles.pullInput}
                        value={pullModelName}
                        onChange={e => setPullModelName(e.target.value)}
                        placeholder="Имя модели..."
                        autoFocus
                        onKeyDown={onKeyDown}
                    />
                    <div className={styles.pullActions}>
                        <button
                            className={styles.submitBtn}
                            onClick={handlePull}
                            disabled={!pullModelName}
                            type="button"
                        >
                            Скачать
                        </button>
                    </div>
                </div>
            </Modal>
        </>
    );
};
