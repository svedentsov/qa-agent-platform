import React from 'react';
import { useMutation, useQueryClient } from '@tanstack/react-query';
import toast from 'react-hot-toast';
import { api } from '../../../api';
import styles from './L6MonitorPageToolbar.module.css';

/**
 * Кнопка для генерации тестовых данных.
 * @param {() => void} onClick - Колбэк при нажатии.
 * @param {boolean} isLoading - Флаг, указывающий на процесс генерации.
 * @returns {React.ReactElement}
 */
const SeedDataButton: React.FC<{ onClick: () => void; isLoading: boolean }> = ({ onClick, isLoading }) => {
    return (
        <button onClick={onClick} disabled={isLoading} className={styles.actionButton}>
            {isLoading ? 'Генерация...' : 'Сгенерировать данные'}
        </button>
    );
};

/**
 * Панель инструментов для страницы L6-монитора.
 * Содержит действия, специфичные для этой страницы.
 */
export const L6MonitorPageToolbar: React.FC = () => {
    const queryClient = useQueryClient();

    const seedMutation = useMutation({
        mutationFn: api.seedMonitorData,
        onSuccess: () => {
            toast.success('Тестовые данные успешно сгенерированы!');
            queryClient.invalidateQueries({ queryKey: ['consciousnessLog'] });
            queryClient.invalidateQueries({ queryKey: ['autonomousGoals'] });
            queryClient.invalidateQueries({ queryKey: ['emotionState'] });
            queryClient.invalidateQueries({ queryKey: ['emotionStateHistory'] });
        },
        onError: (error: any) => {
            toast.error(`Ошибка генерации данных: ${error.message}`);
        },
    });

    return (
        <div className={styles.toolbar}>
             <SeedDataButton onClick={() => seedMutation.mutate()} isLoading={seedMutation.isPending} />
        </div>
    );
};
