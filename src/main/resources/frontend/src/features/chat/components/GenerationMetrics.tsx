import React, { FC } from 'react';
import { Box, Hash, Clock, Zap } from 'lucide-react';
import toast from 'react-hot-toast';
import { GenerationStats } from '../../../types';
import {
    formatGenerationDuration,
    formatTokenSpeed,
    formatTokenTotal,
    normalizeGenerationStats,
} from '../utils/generationStats';
import styles from './GenerationMetrics.module.css';

interface GenerationMetricsProps {
    stats: GenerationStats;
}

export const GenerationMetrics: FC<GenerationMetricsProps> = ({ stats }) => {
    const normalizedStats = normalizeGenerationStats(stats);
    const model = normalizedStats?.model ?? null;
    const durationLabel = formatGenerationDuration(normalizedStats?.durationMs);
    const tokenLabel = formatTokenTotal(normalizedStats?.totalTokens);
    const speedLabel = formatTokenSpeed(normalizedStats?.tokensPerSecond);

    if (!model && !durationLabel && !tokenLabel && !speedLabel) {
        return null;
    }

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
        <div className={styles.container} aria-label="РњРµС‚СЂРёРєРё РіРµРЅРµСЂР°С†РёРё">
            {model && (
                <div
                    className={styles.badge}
                    title="Нажмите, чтобы скопировать название модели"
                    onClick={() => handleCopy('Название модели', model)}
                >
                    <Box className={styles.icon} />
                    <span>{model}</span>
                </div>
            )}

            {speedLabel && (
                <div
                    className={styles.badge}
                    title="Нажмите, чтобы скопировать скорость"
                    onClick={() => handleCopy('Скорость', speedLabel)}
                >
                    <Zap className={styles.icon} />
                    <span>{speedLabel}</span>
                </div>
            )}

            {tokenLabel && (
                <div
                    className={styles.badge}
                    title="Нажмите, чтобы скопировать количество токенов"
                    onClick={() => handleCopy('Токены', tokenLabel)}
                >
                    <Hash className={styles.icon} />
                    <span>{tokenLabel}</span>
                </div>
            )}

            {durationLabel && (
                <div
                    className={styles.badge}
                    title="Нажмите, чтобы скопировать время"
                    onClick={() => handleCopy('Время', durationLabel)}
                >
                    <Clock className={styles.icon} />
                    <span>{durationLabel}</span>
                </div>
            )}
        </div>
    );
};
