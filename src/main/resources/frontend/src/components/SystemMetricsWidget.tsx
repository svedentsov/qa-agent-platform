import React, { useEffect, useState, useCallback } from 'react';
import { api } from '../api';
import { SystemMetricsResponse } from '../types';
import styles from './SystemMetricsWidget.module.css';

const REFRESH_INTERVAL_MS = 1000;
const STORAGE_KEY = 'systemMetricsWidget_collapsed';

const SystemMetricsWidgetComponent: React.FC = () => {
    const [metrics, setMetrics] = useState<SystemMetricsResponse | null>(null);
    const [error, setError] = useState<boolean>(false);
    const [isCollapsed, setIsCollapsed] = useState<boolean>(() => {
        const saved = localStorage.getItem(STORAGE_KEY);
        return saved === 'true';
    });

    const fetchMetrics = useCallback(async () => {
        try {
            const data = await api.getSystemMetrics();
            setMetrics(data);
            setError(false);
        } catch {
            setError(true);
        }
    }, []);

    useEffect(() => {
        if (isCollapsed) {
            return;
        }
        
        fetchMetrics();
        const interval = setInterval(fetchMetrics, REFRESH_INTERVAL_MS);
        return () => clearInterval(interval);
    }, [fetchMetrics, isCollapsed]);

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

    const formatCpuValue = (usagePercent: number, temperature?: number | null): string => {
        const formattedUsage = `${usagePercent.toFixed(1)}%`;
        if (typeof temperature !== 'number' || !Number.isFinite(temperature)) {
            return formattedUsage;
        }
        return `${formattedUsage} ${temperature.toFixed(0)}°C`;
    };

    const toggleCollapse = useCallback(() => {
        setIsCollapsed(prev => {
            const newValue = !prev;
            localStorage.setItem(STORAGE_KEY, String(newValue));
            return newValue;
        });
    }, []);

    const renderCollapseButton = (hasError: boolean = false) => (
        <div className={styles.collapseButtonContainer}>
            <button 
                className={`${styles.collapseButton} ${hasError ? styles.connectionError : ''}`}
                data-button-height="auto"
                onClick={toggleCollapse}
                title={hasError ? "Нет связи с сервером" : isCollapsed ? "Развернуть" : "Свернуть"}
                aria-controls="system-metrics-panel"
                aria-expanded={!isCollapsed}
            >
                <svg width="20" height="12" viewBox="0 0 20 12" fill="currentColor">
                    <circle cx="4" cy="6" r="2" className={hasError ? styles.dot1 : ''} />
                    <circle cx="10" cy="6" r="2" className={hasError ? styles.dot2 : ''} />
                    <circle cx="16" cy="6" r="2" className={hasError ? styles.dot3 : ''} />
                </svg>
            </button>
        </div>
    );

    if (error && !metrics) {
        return (
            <div className={styles.metricsWidgetRoot}>
                <div id="system-metrics-panel" className={`${styles.widget} ${isCollapsed ? styles.widgetHidden : ''}`} aria-hidden={isCollapsed}>
                    <div className={styles.error}>Нет данных</div>
                </div>
                {renderCollapseButton(true)}
            </div>
        );
    }

    if (!metrics) {
        return (
            <div className={styles.metricsWidgetRoot}>
                <div id="system-metrics-panel" className={`${styles.widget} ${isCollapsed ? styles.widgetHidden : ''}`} aria-hidden={isCollapsed}>
                    <div className={styles.loading}>Загрузка...</div>
                </div>
                {renderCollapseButton(false)}
            </div>
        );
    }

    return (
        <div className={styles.metricsWidgetRoot}>
            <div id="system-metrics-panel" className={`${styles.widget} ${isCollapsed ? styles.widgetHidden : ''}`} aria-hidden={isCollapsed}>
                <div className={styles.metricRow}>
                    <div className={styles.metricContent}>
                        <div className={styles.metricHeader}>
                            <span className={styles.metricLabel}>CPU</span>
                            <span className={styles.metricValue}>
                                {formatCpuValue(metrics.cpuUsage, metrics.cpuTemperature)}
                            </span>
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
                                    {metrics.gpu.usagePercent.toFixed(0)}% {metrics.gpu.temperature.toFixed(0)}°C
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
            {renderCollapseButton(error)}
        </div>
    );
};

export const SystemMetricsWidget = React.memo(SystemMetricsWidgetComponent);
