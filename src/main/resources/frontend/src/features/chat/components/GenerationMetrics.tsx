import React, { FC } from 'react';
import { Box, Hash, Clock, Zap } from 'lucide-react';
import { GenerationStats } from '../../../types';
import styles from './GenerationMetrics.module.css';

interface GenerationMetricsProps {
    stats: GenerationStats;
}

export const GenerationMetrics: FC<GenerationMetricsProps> = ({ stats }) => {
    const durationSeconds = (stats.durationMs / 1000).toFixed(2);
    const speed = stats.tokensPerSecond ? stats.tokensPerSecond.toFixed(2) : '0.00';
    return (
        <div className={styles.container} aria-label="Метрики генерации">
            <div className={styles.badge} title="Используемая модель">
                <Box className={styles.icon} />
                <span>{stats.model}</span>
            </div>

            <div className={styles.badge} title="Количество токенов">
                <Hash className={styles.icon} />
                <span>{stats.totalTokens} tokens</span>
            </div>

            <div className={styles.badge} title="Время генерации">
                <Clock className={styles.icon} />
                <span>{durationSeconds}s</span>
            </div>

            <div className={styles.badge} title="Скорость генерации">
                <Zap className={styles.icon} />
                <span>{speed} t/s</span>
            </div>
        </div>
    );
};
