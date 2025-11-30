import React from 'react';
import { useSystemSettings } from '../hooks/useSystemSettings';
import { SettingsInput } from './SettingsInput';
import styles from '../SettingsPage.module.css';

export const DatabaseSettings = () => {
    const { settings, isLoading, updateSetting } = useSystemSettings();

    if (isLoading || !settings) return <div className={styles.loading}>Загрузка настроек...</div>;

    return (
        <div className={styles.panel}>
            <h2 className={styles.panelTitle}>PostgreSQL & Vector Store</h2>
            <p className={styles.panelDescription}>
                Управление подключением к основной базе данных и параметрами векторного индекса HNSW (pgvector).
                Эти настройки влияют на производительность и потребление памяти при поиске.
            </p>

            <div className={styles.sectionHeader}>Подключение (R2DBC)</div>
            {/* ... содержимое ... */}
             <div className={styles.panelContent}>
                <SettingsInput
                    label="Connection URL"
                    description="Строка подключения к БД (r2dbc:postgresql://...)"
                    settingKey="spring.r2dbc.url"
                    value={settings['spring.r2dbc.url'] || ''}
                    onUpdate={updateSetting}
                />
                <SettingsInput
                    label="Username"
                    settingKey="spring.r2dbc.username"
                    value={settings['spring.r2dbc.username'] || 'user'}
                    onUpdate={updateSetting}
                />
                <SettingsInput
                    label="Max Pool Size"
                    description="Максимальное количество соединений в пуле."
                    settingKey="spring.r2dbc.pool.max-size"
                    value={settings['spring.r2dbc.pool.max-size'] || '20'}
                    type="number"
                    onUpdate={updateSetting}
                />
            </div>

            <br />

            <div className={styles.sectionHeader}>Индекс HNSW (pgvector)</div>
            <div className={styles.panelContent}>
                <SettingsInput
                    label="M (Connections)"
                    description="Максимальное количество связей на элемент (влияет на потребление памяти)."
                    settingKey="app.vector-store.index.m"
                    value={settings['app.vector-store.index.m'] || '32'}
                    type="number"
                    onUpdate={updateSetting}
                />
                <SettingsInput
                    label="EF Construction"
                    description="Размер динамического списка кандидатов при построении индекса."
                    settingKey="app.vector-store.index.ef-construction"
                    value={settings['app.vector-store.index.ef-construction'] || '128'}
                    type="number"
                    onUpdate={updateSetting}
                />
                <SettingsInput
                    label="EF Search"
                    description="Размер динамического списка кандидатов при поиске (влияет на точность/скорость)."
                    settingKey="app.vector-store.index.ef-search"
                    value={settings['app.vector-store.index.ef-search'] || '64'}
                    type="number"
                    onUpdate={updateSetting}
                />
            </div>
        </div>
    );
};
