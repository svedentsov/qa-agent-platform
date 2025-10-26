import React from 'react';
import { useMutation, useQueryClient } from '@tanstack/react-query';
import toast from 'react-hot-toast';
import { api } from '../api';
import { EmotionStateWidget } from '../features/monitor/EmotionStateWidget';
import { AutonomousGoalsWidget } from '../features/monitor/AutonomousGoalsWidget';
import { ConsciousnessLogWidget } from '../features/monitor/ConsciousnessLogWidget';
import styles from './L6MonitorPage.module.css';

/**
 * Страница-дашборд для мониторинга L6-состояния "Ядра Сознания".
 * Отображает ключевые мета-когнитивные метрики системы в реальном времени.
 * В этой версии компонент отвечает только за рендеринг виджетов,
 * вся логика заголовка и действий вынесена на уровень выше.
 */
export const L6MonitorPage: React.FC = () => {
    return (
        <div className={`${styles.mainGrid} customScrollbar`}>
            <div className={styles.widgetLarge}>
                <EmotionStateWidget />
            </div>
            <div className={styles.widgetMedium}>
                 <ConsciousnessLogWidget />
            </div>
            <div className={styles.widgetMedium}>
                <AutonomousGoalsWidget />
            </div>
        </div>
    );
};
