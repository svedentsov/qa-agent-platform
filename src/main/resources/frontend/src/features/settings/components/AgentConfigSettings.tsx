import React from 'react';
import { useSystemSettings } from '../hooks/useSystemSettings';
import { SettingsInput } from './SettingsInput';
import styles from '../SettingsPage.module.css';

export const AgentConfigSettings = () => {
    const { settings, isLoading, updateSetting } = useSystemSettings();

    if (isLoading || !settings) return <div className={styles.loading}>Загрузка настроек...</div>;

    return (
        <div className={styles.panel}>
            <h2 className={styles.panelTitle}>Конфигурация Агентов</h2>
            <p className={styles.panelDescription}>
                Настройка порогов и параметров для аналитических агентов (Flakiness Tracker, Cost Modeler).
            </p>

            <div className={styles.sectionHeader}>Анализ нестабильности (Flakiness)</div>
             <div className={styles.panelContent}>
                <SettingsInput
                    label="Порог нестабильности (%)"
                    description="Тесты с % падений выше этого считаются flaky."
                    settingKey="app.analysis.flakiness.failure-rate-threshold"
                    value={settings['app.analysis.flakiness.failure-rate-threshold'] || '5.0'}
                    type="number"
                    onUpdate={updateSetting}
                />
                <SettingsInput
                    label="Мин. кол-во запусков"
                    description="Минимальное число прогонов для анализа."
                    settingKey="app.analysis.flakiness.min-runs-threshold"
                    value={settings['app.analysis.flakiness.min-runs-threshold'] || '10'}
                    type="number"
                    onUpdate={updateSetting}
                />
            </div>

            <br />

            <div className={styles.sectionHeader}>Экономическая модель (ROI)</div>
            <div className={styles.panelContent}>
                <SettingsInput
                    label="Стоимость часа разработчика ($)"
                    settingKey="app.analysis.cost-model.per-dev-hour"
                    value={settings['app.analysis.cost-model.per-dev-hour'] || '100.0'}
                    type="number"
                    onUpdate={updateSetting}
                />
                 <SettingsInput
                    label="Стоимость тикета поддержки ($)"
                    settingKey="app.analysis.cost-model.per-support-ticket"
                    value={settings['app.analysis.cost-model.per-support-ticket'] || '25.0'}
                    type="number"
                    onUpdate={updateSetting}
                />
            </div>
        </div>
    );
};
