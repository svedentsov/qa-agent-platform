import React from 'react';
import { useSystemSettings } from '../hooks/useSystemSettings';
import { SettingsInput } from './SettingsInput';
import styles from '../SettingsPage.module.css';

export const SecuritySettings = () => {
    const { settings, isLoading, updateSetting } = useSystemSettings();

    if (isLoading || !settings) return <div className={styles.loading}>Загрузка настроек...</div>;

    return (
        <div className={styles.panel}>
            <h2 className={styles.panelTitle}>Безопасность и Комплаенс</h2>
             <p className={styles.panelDescription}>
                Настройки защиты данных, включая автоматическое маскирование PII и ограничения загрузки файлов.
            </p>

            <div className={styles.sectionHeader}>PII Redaction (Маскирование данных)</div>
            <div className={styles.panelContent}>
                <SettingsInput
                    label="Включить фильтрацию PII"
                    description="Автоматически скрывать emails, телефоны и ключи в логах и ответах."
                    settingKey="app.security.pii-redaction.enabled"
                    value={settings['app.security.pii-redaction.enabled'] || 'true'}
                    type="boolean"
                    onUpdate={updateSetting}
                />
            </div>

            <br />

            <div className={styles.sectionHeader}>Файловая безопасность</div>
            <div className={styles.panelContent}>
                 <SettingsInput
                    label="Max Upload Size (MB)"
                    description="Максимальный размер файла для загрузки."
                    settingKey="app.file-storage.max-file-size-mb"
                    value={settings['app.file-storage.max-file-size-mb'] || '10'}
                    type="number"
                    onUpdate={updateSetting}
                />
            </div>
        </div>
    );
};
