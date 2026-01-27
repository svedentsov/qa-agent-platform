import React, { FC } from 'react';
import { Box, Hash, Clock, Zap } from 'lucide-react';
import toast from 'react-hot-toast';
import { GenerationStats } from '../../../types';
import styles from './GenerationMetrics.module.css';

interface GenerationMetricsProps {
    stats: GenerationStats;
}

export const GenerationMetrics: FC<GenerationMetricsProps> = ({ stats }) => {
    const durationSeconds = (stats.durationMs / 1000).toFixed(2);
    const speed = stats.tokensPerSecond ? stats.tokensPerSecond.toFixed(2) : '0.00';

    /**
     * Копирует переданный текст в буфер обмена и показывает уведомление.
     */
    const handleCopy = (label: string, value: string | number) => {
        navigator.clipboard.writeText(String(value));
        toast.success(`${label} скопировано`, {
            id: `copy-${label}`, // Предотвращает дублирование тостов
            duration: 2000,
            style: {
                fontSize: '0.8rem',
                padding: '0.5rem',
            }
        });
    };

    return (
        <div className={styles.container} aria-label="Метрики генерации">
            {/* 1. Название модели */}
            <div
                className={styles.badge}
                title="Нажмите, чтобы скопировать название модели"
                onClick={() => handleCopy('Название модели', stats.model)}
            >
                <Box className={styles.icon} />
                <span>{stats.model}</span>
            </div>

            {/* 2. Скорость (tok/sec) */}
            <div
                className={styles.badge}
                title="Нажмите, чтобы скопировать скорость (t/s)"
                onClick={() => handleCopy('Скорость', speed)}
            >
                <Zap className={styles.icon} />
                <span>{speed} t/s</span>
            </div>

            {/* 3. Общее количество токенов */}
            <div
                className={styles.badge}
                title="Нажмите, чтобы скопировать кол-во токенов"
                onClick={() => handleCopy('Токены', stats.totalTokens)}
            >
                <Hash className={styles.icon} />
                <span>{stats.totalTokens} tokens</span>
            </div>

            {/* 4. Время генерации */}
            <div
                className={styles.badge}
                title="Нажмите, чтобы скопировать время (сек)"
                onClick={() => handleCopy('Время', durationSeconds)}
            >
                <Clock className={styles.icon} />
                <span>{durationSeconds}s</span>
            </div>
        </div>
    );
};
