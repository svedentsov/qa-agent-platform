import React, { useEffect, useState, useCallback, useRef } from 'react';
import { MoreVertical } from 'lucide-react';
import { api } from '../api';
import type { SystemMetricsResponse } from '../features/settings/settingsApiTypes';
import styles from './SystemMetricsWidget.module.css';

const REFRESH_INTERVAL_MS = 1000;
const STORAGE_KEY = 'systemMetricsWidget_collapsed';

const isPrimaryMousePointer = (event: React.PointerEvent<HTMLElement>) => (
    (!event.pointerType || event.pointerType === 'mouse') && (event.button === 0 || event.button === undefined)
);

interface SystemMetricsWidgetProps {
    inline?: boolean;
    footerAction?: boolean;
    collapsed?: boolean;
    floatingPanelPosition?: { top: number; left: number } | null;
    onCollapsedChange?: (isCollapsed: boolean) => void;
}

const SystemMetricsWidgetComponent: React.FC<SystemMetricsWidgetProps> = ({
    inline = false,
    footerAction = false,
    collapsed,
    floatingPanelPosition = null,
    onCollapsedChange,
}) => {
    const [metrics, setMetrics] = useState<SystemMetricsResponse | null>(null);
    const [error, setError] = useState<boolean>(false);
    const [internalIsCollapsed, setInternalIsCollapsed] = useState<boolean>(() => {
        const saved = localStorage.getItem(STORAGE_KEY);
        return saved === null ? true : saved === 'true';
    });
    const isCollapsed = collapsed ?? internalIsCollapsed;
    const suppressNextCollapseClickRef = useRef(false);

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

        void fetchMetrics();
        const interval = setInterval(fetchMetrics, REFRESH_INTERVAL_MS);
        return () => clearInterval(interval);
    }, [fetchMetrics, isCollapsed]);

    useEffect(() => {
        onCollapsedChange?.(isCollapsed);
    }, [isCollapsed, onCollapsedChange]);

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


    const toggleCollapse = useCallback(() => {
        const newValue = !isCollapsed;

        if (collapsed === undefined) {
            setInternalIsCollapsed(newValue);
        }

        localStorage.setItem(STORAGE_KEY, String(newValue));
        onCollapsedChange?.(newValue);
    }, [collapsed, isCollapsed, onCollapsedChange]);

    const stopFooterClickPropagation = useCallback((event: React.MouseEvent<HTMLElement>) => {
        event.stopPropagation();
    }, []);

    const stopFooterPointerDownPropagation = useCallback((event: React.PointerEvent<HTMLElement>) => {
        event.stopPropagation();
    }, []);

    const handleCollapseButtonPointerDown = useCallback((event: React.PointerEvent<HTMLButtonElement>) => {
        if (footerAction) {
            event.stopPropagation();
        }

        if (!isPrimaryMousePointer(event)) {
            return;
        }

        suppressNextCollapseClickRef.current = true;
        toggleCollapse();
    }, [footerAction, toggleCollapse]);

    const clearSuppressedCollapseClick = useCallback((event: React.PointerEvent<HTMLButtonElement>) => {
        if (footerAction) {
            event.stopPropagation();
        }

        window.setTimeout(() => {
            suppressNextCollapseClickRef.current = false;
        }, 0);
    }, [footerAction]);

    const handleCollapseButtonClick = useCallback((event: React.MouseEvent<HTMLButtonElement>) => {
        if (footerAction) {
            event.stopPropagation();
        }

        if (suppressNextCollapseClickRef.current) {
            event.preventDefault();
            suppressNextCollapseClickRef.current = false;
            return;
        }

        toggleCollapse();
    }, [footerAction, toggleCollapse]);

    const renderCollapseButton = (hasError: boolean = false) => (
        <div className={styles.collapseButtonContainer}>
            <button 
                className={`${styles.collapseButton} ${hasError ? styles.connectionError : ''}`}
                data-button-height="auto"
                data-sidebar-footer-action="metrics-toggle"
                onPointerDown={handleCollapseButtonPointerDown}
                onPointerUp={clearSuppressedCollapseClick}
                onPointerCancel={clearSuppressedCollapseClick}
                onClick={handleCollapseButtonClick}
                title={hasError ? "Нет связи с сервером" : isCollapsed ? "Развернуть" : "Свернуть"}
                aria-controls="system-metrics-panel"
                aria-expanded={!isCollapsed}
            >
                <MoreVertical size={16} />
            </button>
        </div>
    );

    const rootClassName = `${styles.metricsWidgetRoot} ${inline ? styles.inlineRoot : ''} ${footerAction ? styles.footerActionRoot : ''}`;
    const widgetClassName = `${styles.widget} ${isCollapsed ? styles.widgetHidden : ''} ${inline && footerAction ? styles.floatingWidget : ''}`;
    const widgetStyle = floatingPanelPosition ? {
        top: floatingPanelPosition.top,
        left: floatingPanelPosition.left,
    } : undefined;

    if (error && !metrics) {
        return (
            <div className={rootClassName}>
                <div
                    id="system-metrics-panel"
                    className={widgetClassName}
                    data-system-metrics-panel="true"
                    style={widgetStyle}
                    aria-hidden={isCollapsed}
                    onPointerDown={footerAction ? stopFooterPointerDownPropagation : undefined}
                    onClick={footerAction ? stopFooterClickPropagation : undefined}
                >
                    <div className={styles.error}>Нет данных</div>
                </div>
                {renderCollapseButton(true)}
            </div>
        );
    }

    if (!metrics) {
        return (
            <div className={rootClassName}>
                <div
                    id="system-metrics-panel"
                    className={`${widgetClassName} ${styles.widgetHidden}`}
                    data-system-metrics-panel="true"
                    style={widgetStyle}
                    aria-hidden="true"
                    onPointerDown={footerAction ? stopFooterPointerDownPropagation : undefined}
                    onClick={footerAction ? stopFooterClickPropagation : undefined}
                >
                    <div className={styles.loading}>Загрузка...</div>
                </div>
                {renderCollapseButton(false)}
            </div>
        );
    }

    return (
        <div className={rootClassName}>
            <div
                id="system-metrics-panel"
                className={widgetClassName}
                data-system-metrics-panel="true"
                style={widgetStyle}
                aria-hidden={isCollapsed}
                onPointerDown={footerAction ? stopFooterPointerDownPropagation : undefined}
                onClick={footerAction ? stopFooterClickPropagation : undefined}
            >
                <div className={styles.metricRow}>
                    <div className={styles.metricContent}>
                        <div className={styles.metricHeader}>
                            <span className={styles.metricLabel}>CPU</span>
                            <span className={styles.metricValue}>
                                {metrics.cpuUsage.toFixed(1)}%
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
