import React, { FC } from 'react';
import { Box, Hash, Clock, Zap } from 'lucide-react';
import toast from 'react-hot-toast';
import { GenerationStats } from '../../../types';
import styles from './GenerationMetrics.module.css';

interface GenerationMetricsProps {
    stats: GenerationStats;
}

export const GenerationMetrics: FC<GenerationMetricsProps> = ({ stats }) => {
    const durationSeconds = (stats.durationMs / 1000).toLocaleString('ru-RU', {
        minimumFractionDigits: 2,
        maximumFractionDigits: 2,
    });
    const speed = (stats.tokensPerSecond || 0).toLocaleString('ru-RU', {
        minimumFractionDigits: 2,
        maximumFractionDigits: 2,
    });

    const handleCopy = (label: string, value: string | number) => {
        navigator.clipboard.writeText(String(value));
        toast.success(`${label} скопировано`, {
            id: `copy-${label}`,
            duration: 2000,
            style: {
                fontSize: '0.8rem',
                padding: '0.5rem',
            }
        });
    };

    return (
        <div className={styles.container} aria-label="Метрики генерации">
            <div
                className={styles.badge}
                title="Нажмите, чтобы скопировать название модели"
                onClick={() => handleCopy('Название модели', stats.model)}
            >
                <Box className={styles.icon} />
                <span>{stats.model}</span>
            </div>

            <div
                className={styles.badge}
                title="Нажмите, чтобы скопировать скорость (ток/с)"
                onClick={() => handleCopy('Скорость', speed)}
            >
                <Zap className={styles.icon} />
                <span>{speed} ток/с</span>
            </div>

            <div
                className={styles.badge}
                title="Нажмите, чтобы скопировать кол-во токенов"
                onClick={() => handleCopy('Токены', stats.totalTokens)}
            >
                <Hash className={styles.icon} />
                <span>{stats.totalTokens.toLocaleString('ru-RU')} токенов</span>
            </div>

            <div
                className={styles.badge}
                title="Нажмите, чтобы скопировать время (сек)"
                onClick={() => handleCopy('Время', durationSeconds)}
            >
                <Clock className={styles.icon} />
                <span>{durationSeconds} с</span>
            </div>
        </div>
    );
};
