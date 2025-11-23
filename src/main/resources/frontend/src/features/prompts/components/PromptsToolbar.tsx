import React from 'react';
import { useMutation, useQueryClient } from '@tanstack/react-query';
import { Save, RotateCcw } from 'lucide-react';
import toast from 'react-hot-toast';
import { api } from '../../../api';
import { usePromptStore } from '../usePromptStore';
import styles from './PromptsToolbar.module.css';

export const PromptsToolbar = () => {
    const { selectedPrompt, content, isDirty, setIsDirty } = usePromptStore();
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
        onSuccess: () => {
            toast.success('Промпт сброшен к исходному!');
            queryClient.invalidateQueries({ queryKey: ['prompt', selectedPrompt] });
        },
        onError: (e) => toast.error(`Ошибка сброса: ${e.message}`)
    });

    // Убрана проверка if (!selectedPrompt) return null; чтобы кнопки рендерились всегда

    return (
        <div className={styles.toolbar}>
            <button
                className={`${styles.actionButton} ${styles.resetButton}`}
                onClick={() => resetMutation.mutate()}
                // Добавлено условие !selectedPrompt
                disabled={!selectedPrompt || resetMutation.isPending}
                title="Сбросить к дефолтному состоянию"
            >
                <RotateCcw size={16} />
                <span>Сбросить</span>
            </button>
            <button
                className={`${styles.actionButton} ${styles.saveButton}`}
                onClick={() => saveMutation.mutate()}
                // Добавлено условие !selectedPrompt
                disabled={!selectedPrompt || !isDirty || saveMutation.isPending}
                title="Сохранить изменения"
            >
                <Save size={16} />
                <span>Сохранить</span>
            </button>
        </div>
    );
};
