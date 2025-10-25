import React from 'react';
import { EmotionStateWidget } from '../features/monitor/EmotionStateWidget';
import { ConsciousnessLogWidget } from '../features/monitor/ConsciousnessLogWidget';
import styles from './L6MonitorPage.module.css';

/**
 * Страница-дашборд для мониторинга L6-состояния.
 */
export const L6MonitorPage: React.FC = () => {
    return (
        <div className={styles.pageWrapper}>
            <header className={styles.header}>
                <h1>L6 Core Consciousness Monitor</h1>
                <p>Real-time observation of the system's meta-cognitive state.</p>
            </header>
            <main className={styles.mainGrid}>
                <div className={styles.widgetLarge}>
                    <EmotionStateWidget />
                </div>
                <div className={styles.widgetMedium}>
                     <ConsciousnessLogWidget />
                </div>
                {/* <div className={styles.widgetMedium}>
                    <AutonomousGoalsWidget />
                </div> */}
            </main>
        </div>
    );
};
