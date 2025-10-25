import React from 'react';
import { useQuery } from '@tanstack/react-query';
import { api } from '../../api';
import styles from './EmotionStateWidget.module.css';

// Простой компонент для визуализации одного параметра
const Meter = ({ label, value, color }: { label: string, value: number, color: string }) => (
    <div className={styles.meter}>
        <div className={styles.meterLabel}>{label}</div>
        <div className={styles.meterBarContainer}>
            <div
                className={styles.meterBar}
                style={{ width: `${value * 100}%`, backgroundColor: color }}
            />
        </div>
        <div className={styles.meterValue}>{(value * 100).toFixed(0)}%</div>
    </div>
);

/**
 * Виджет для отображения текущего "эмоционального" состояния AI.
 */
export const EmotionStateWidget: React.FC = () => {
    const { data: state, isLoading, error } = useQuery({
        queryKey: ['emotionState'],
        queryFn: api.getEmotionState,
        refetchInterval: 5000, // Обновляем каждые 5 секунд
    });

    if (isLoading) return <div className={styles.widgetContainer}>Loading state...</div>;
    if (error) return <div className={styles.widgetContainer}>Error: {error.message}</div>;
    if (!state) return null;

    return (
        <div className={styles.widgetContainer}>
            <h2 className={styles.widgetTitle}>Core Emotion State</h2>
            <div className={styles.metersGrid}>
                <Meter label="Confidence" value={state.confidence} color="var(--color-green)" />
                <Meter label="Satisfaction" value={state.satisfaction} color="var(--color-blue)" />
                <Meter label="Curiosity" value={state.curiosity} color="var(--color-yellow)" />
                <Meter label="Fatigue" value={state.fatigue} color="var(--color-orange)" />
                <Meter label="Boredom" value={state.boredom} color="var(--color-gray)" />
                <Meter label="Growth" value={state.growth} color="var(--color-purple)" />
            </div>
            <small className={styles.lastUpdated}>Last updated: {new Date(state.updatedAt).toLocaleTimeString()}</small>
        </div>
    );
};
