import React, { useEffect, useState, useCallback } from 'react';
import { api } from '../api';
import { SystemMetricsResponse } from '../types';
import styles from './SystemMetricsWidget.module.css';

const INTERVAL_OPTIONS = [
    { value: 1000, label: '1 сек.' },
    { value: 5000, label: '5 сек.' },
    { value: 10000, label: '10 сек.' },
];

export const SystemMetricsWidget: React.FC = () => {
    const [metrics, setMetrics] = useState<SystemMetricsResponse | null>(null);
    const [error, setError] = useState<boolean>(false);
    const [intervalMs, setIntervalMs] = useState<number>(1000);
    const [showIntervalMenu, setShowIntervalMenu] = useState<boolean>(false);

    const fetchMetrics = useCallback(async () => {
        try {
            const data = await api.getSystemMetrics();
            setMetrics(data);
            setError(false);
        } catch (e) {
            console.error('Failed to fetch system metrics:', e);
            setError(true);
        }
    }, []);

    useEffect(() => {
        fetchMetrics();
        const interval = setInterval(fetchMetrics, intervalMs);
        return () => clearInterval(interval);
    }, [fetchMetrics, intervalMs]);

    const getUsageClass = (percent: number): string => {
        if (percent < 60) return styles.low;
        if (percent < 80) return styles.medium;
        return styles.high;
    };

    const formatMemory = (usedMb: number, totalMb: number): string => {
        if (totalMb >= 1024) {
            return `${(usedMb / 1024).toFixed(1)}/${(totalMb / 1024).toFixed(1)} GB`;
        }
        return `${usedMb}/${totalMb} MB`;
    };

    if (error && !metrics) {
        return (
            <div className={styles.widget}>
                <div className={styles.error}>Нет данных</div>
            </div>
        );
    }

    if (!metrics) {
        return (
            <div className={styles.widget}>
                <div className={styles.loading}>Загрузка...</div>
            </div>
        );
    }

    const handleIntervalChange = (value: number) => {
        setIntervalMs(value);
        setShowIntervalMenu(false);
    };

    const currentIntervalLabel = INTERVAL_OPTIONS.find(o => o.value === intervalMs)?.label || '1s';

    return (
        <div className={styles.widget}>
            <div className={styles.titleRow}>
                <span className={styles.title}>Система</span>
                <div className={styles.intervalSelector}>
                    <button 
                        className={styles.intervalButton}
                        onClick={() => setShowIntervalMenu(!showIntervalMenu)}
                        title="Интервал обновления"
                    >
                        {currentIntervalLabel}
                    </button>
                    {showIntervalMenu && (
                        <div className={styles.intervalMenu}>
                            {INTERVAL_OPTIONS.map(option => (
                                <button
                                    key={option.value}
                                    className={`${styles.intervalOption} ${intervalMs === option.value ? styles.active : ''}`}
                                    onClick={() => handleIntervalChange(option.value)}
                                >
                                    {option.label}
                                </button>
                            ))}
                        </div>
                    )}
                </div>
            </div>
            
            <div className={styles.metricRow}>
                <div className={styles.metricContent}>
                    <div className={styles.metricHeader}>
                        <span className={styles.metricLabel}>CPU</span>
                        <span className={styles.metricValue}>{metrics.cpuUsage.toFixed(1)}%</span>
                    </div>
                    <div className={styles.progressBar}>
                        <div 
                            className={`${styles.progressFill} ${getUsageClass(metrics.cpuUsage)}`}
                            style={{ width: `${Math.min(metrics.cpuUsage, 100)}%` }}
                        />
                    </div>
                </div>
            </div>

            <div className={styles.metricRow}>
                <div className={styles.metricContent}>
                    <div className={styles.metricHeader}>
                        <span className={styles.metricLabel}>RAM</span>
                        <span className={styles.metricValue}>
                            {formatMemory(metrics.memory.usedMb, metrics.memory.totalMb)}
                        </span>
                    </div>
                    <div className={styles.progressBar}>
                        <div 
                            className={`${styles.progressFill} ${getUsageClass(metrics.memory.usagePercent)}`}
                            style={{ width: `${Math.min(metrics.memory.usagePercent, 100)}%` }}
                        />
                    </div>
                </div>
            </div>

            {metrics.gpu && (
                <div className={styles.metricRow}>
                    <div className={styles.metricContent}>
                        <div className={styles.metricHeader}>
                            <span className={styles.metricLabel} title={metrics.gpu.name}>GPU</span>
                            <span className={styles.metricValue}>
                                {metrics.gpu.usagePercent.toFixed(0)}% · {metrics.gpu.temperature.toFixed(0)}°C
                            </span>
                        </div>
                        <div className={styles.progressBar}>
                            <div 
                                className={`${styles.progressFill} ${getUsageClass(metrics.gpu.usagePercent)}`}
                                style={{ width: `${Math.min(metrics.gpu.usagePercent, 100)}%` }}
                            />
                        </div>
                        <div className={styles.gpuMemory}>
                            <span>{formatMemory(metrics.gpu.usedMb, metrics.gpu.totalMb)}</span>
                            <span className={styles.gpuName}>{metrics.gpu.name}</span>
                        </div>
                    </div>
                </div>
            )}
        </div>
    );
};
