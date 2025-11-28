import React from 'react';
import { useMutation, useQueryClient } from '@tanstack/react-query';
import toast from 'react-hot-toast';
import { api } from '../../../api';
import { usePromptStore } from '../usePromptStore';
import styles from './PromptsToolbar.module.css';

export const PromptsToolbar = () => {
    const { selectedPrompt, content, isDirty, setIsDirty, setContent } = usePromptStore();
    const queryClient = useQueryClient();

    const saveMutation = useMutation({
        mutationFn: () => api.savePrompt(selectedPrompt!, content),
        onSuccess: () => {
            toast.success('Промпт сохранен!');
            setIsDirty(false);
            queryClient.invalidateQueries({ queryKey: ['prompt', selectedPrompt] });
        },
        onError: (e) => toast.error(`Ошибка сохранения: ${e.message}`)
    });

    const resetMutation = useMutation({
        mutationFn: () => api.resetPrompt(selectedPrompt!),
        onSuccess: async () => {
            toast.success('Промпт сброшен к исходному!');

            // 1. Инвалидируем кэш, чтобы получить дефолтное значение с сервера
            await queryClient.invalidateQueries({ queryKey: ['prompt', selectedPrompt] });

            // 2. Принудительно запрашиваем свежие данные (дефолтные)
            const defaultContent = await queryClient.fetchQuery({
                queryKey: ['prompt', selectedPrompt],
                queryFn: () => api.getPromptContent(selectedPrompt!),
                staleTime: 0
            });

            // 3. Обновляем состояние редактора
            setContent(defaultContent);
            setIsDirty(false);
        },
        onError: (e) => toast.error(`Ошибка сброса: ${e.message}`)
    });

    return (
        <div className={styles.toolbar}>
            <button
                className={`${styles.actionButton} ${styles.resetButton}`}
                onClick={() => {
                    if (window.confirm('Вы уверены? Это действие сбросит промпт к заводским настройкам и удалит вашу версию.')) {
                        resetMutation.mutate();
                    }
                }}
                disabled={!selectedPrompt || resetMutation.isPending}
                title="Сбросить к дефолтному состоянию"
            >
                <span>Сбросить</span>
            </button>
            <button
                className={`${styles.actionButton} ${styles.saveButton}`}
                onClick={() => saveMutation.mutate()}
                disabled={!selectedPrompt || !isDirty || saveMutation.isPending}
                title="Сохранить изменения"
            >
                <span>Сохранить</span>
            </button>
        </div>
    );
};
