import React from 'react';
import { useSystemSettings } from '../hooks/useSystemSettings';
import { SettingsInput } from './SettingsInput';
import styles from '../SettingsPage.module.css';

export const LoggingSettings = () => {
    const { settings, isLoading, updateSetting } = useSystemSettings();

    if (isLoading || !settings) return <div className={styles.loading}>Загрузка настроек...</div>;

     // Вспомогательный компонент для выбора уровня логов
    const LogLevelSelect = ({ label, settingKey }: { label: string, settingKey: string }) => (
        <div className={styles.settingRow}>
            <div className={styles.settingInfo}>
                <label className={styles.settingLabel}>{label}</label>
                <code className={styles.settingKey}>{settingKey}</code>
            </div>
            <div className={styles.settingControl}>
                <select
                    className={styles.select}
                    value={settings[settingKey] || 'INFO'}
                    onChange={(e) => updateSetting(settingKey, e.target.value)}
                >
                    <option value="TRACE">TRACE</option>
                    <option value="DEBUG">DEBUG</option>
                    <option value="INFO">INFO</option>
                    <option value="WARN">WARN</option>
                    <option value="ERROR">ERROR</option>
                </select>
            </div>
        </div>
    );


    return (
        <div className={styles.panel}>
            <h2 className={styles.panelTitle}>Конфигурация Логирования</h2>
            <p className={styles.panelDescription}>
                Управление уровнями детализации логов для различных компонентов системы.
                Позволяет включить отладку (DEBUG) для диагностики проблем без перезагрузки приложения.
            </p>
            <div className={styles.panelContent}>
                {/* ... содержимое ... */}
                 <LogLevelSelect
                    label="Root Level"
                    settingKey="logging.level.root"
                />
                <LogLevelSelect
                    label="Application Level (com.example)"
                    settingKey="logging.level.com.example.ragollama"
                />
                <LogLevelSelect
                    label="Spring Web"
                    settingKey="logging.level.org.springframework.web"
                />
                 <LogLevelSelect
                    label="Hibernate / R2DBC"
                    settingKey="logging.level.org.springframework.r2dbc"
                />

                <SettingsInput
                    label="Include Stacktrace"
                    description="Включать ли полные стектрейсы ошибок в HTTP-ответы."
                    settingKey="server.error.include-stacktrace"
                    value={settings['server.error.include-stacktrace'] || 'never'}
                    onUpdate={updateSetting}
                />
            </div>
        </div>
    );
};
