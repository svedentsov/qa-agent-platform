import React from 'react';
import { useSystemSettings } from '../hooks/useSystemSettings';
import { SettingsInput } from './SettingsInput';
import styles from '../SettingsPage.module.css';

export const IntegrationsSettings = () => {
    const { settings, isLoading, updateSetting } = useSystemSettings();

    if (isLoading || !settings) return <div className={styles.loading}>Загрузка настроек...</div>;

    return (
        <div className={styles.panel}>
            <h2 className={styles.panelTitle}>Внешние Интеграции</h2>
            <p className={styles.panelDescription}>
                Конфигурация подключений к внешним системам. Убедитесь, что API-токены и URL-адреса указаны корректно.
            </p>

            <div className={styles.sectionHeader}>Jira</div>
            <div className={styles.panelContent}>
                <SettingsInput
                    label="Base URL"
                    settingKey="app.integrations.jira.base-url"
                    value={settings['app.integrations.jira.base-url'] || ''}
                    onUpdate={updateSetting}
                />
                <SettingsInput
                    label="API User (Email)"
                    settingKey="app.integrations.jira.api-user"
                    value={settings['app.integrations.jira.api-user'] || ''}
                    onUpdate={updateSetting}
                />
            </div>

            <br />

            <div className={styles.sectionHeader}>Confluence</div>
            <div className={styles.panelContent}>
                <SettingsInput
                    label="Base URL"
                    settingKey="app.integrations.confluence.base-url"
                    value={settings['app.integrations.confluence.base-url'] || ''}
                    onUpdate={updateSetting}
                />
            </div>

            <br />

            <div className={styles.sectionHeader}>GitHub</div>
            <div className={styles.panelContent}>
                <SettingsInput
                    label="Repository URL"
                    settingKey="app.integrations.git.repository-url"
                    value={settings['app.integrations.git.repository-url'] || ''}
                    onUpdate={updateSetting}
                />
            </div>
        </div>
    );
};
