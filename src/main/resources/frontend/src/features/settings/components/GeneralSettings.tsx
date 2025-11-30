import React from 'react';
import { useSystemSettings } from '../hooks/useSystemSettings';
import { SettingsInput } from './SettingsInput';
import styles from '../SettingsPage.module.css';

export const GeneralSettings = () => {
    const { settings, isLoading, updateSetting } = useSystemSettings();

    if (isLoading || !settings) return <div className={styles.loading}>Загрузка настроек...</div>;

    return (
        <div className={styles.panel}>
            <h2 className={styles.panelTitle}>Общие настройки</h2>
             <p className={styles.panelDescription}>
                Глобальные параметры системы, включая управление квотами ресурсов (FinOps) и расписания фоновых задач.
            </p>

            <div className={styles.sectionHeader}>FinOps и Квоты</div>
             <div className={styles.panelContent}>
                <SettingsInput
                    label="Включить квоты"
                    description="Ограничивать количество токенов для пользователей."
                    settingKey="app.finops.quotas.enabled"
                    value={settings['app.finops.quotas.enabled'] || 'true'}
                    type="boolean"
                    onUpdate={updateSetting}
                />
                 <SettingsInput
                    label="Default Tier"
                    description="Уровень доступа по умолчанию для новых пользователей."
                    settingKey="app.finops.quotas.default-tier"
                    value={settings['app.finops.quotas.default-tier'] || 'free'}
                    onUpdate={updateSetting}
                />
            </div>

            <br />

            <div className={styles.sectionHeader}>Расписания (Cron)</div>
            <div className={styles.panelContent}>
                <SettingsInput
                    label="Очистка устаревших данных"
                    settingKey="app.tasks.stale-cleanup.cron"
                    value={settings['app.tasks.stale-cleanup.cron'] || '0 3/15 * * * *'}
                    onUpdate={updateSetting}
                />
                <SettingsInput
                    label="Оптимизация индекса"
                    settingKey="app.optimization.index.cron"
                    value={settings['app.optimization.index.cron'] || '0 0 4 * * ?'}
                    onUpdate={updateSetting}
                />
            </div>
        </div>
    );
};
