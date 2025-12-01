import React from 'react';
import { useSystemSettings } from '../hooks/useSystemSettings';
import { SettingRow } from '../composites/SettingRow';
import { BufferedInput } from '../composites/BufferedInput';

export const DatabasePanel = () => {
    const { settings, isLoading, updateSetting } = useSystemSettings();
    if (isLoading || !settings) return <p>Загрузка...</p>;

    return (
        <div style={{ display: 'flex', flexDirection: 'column', gap: '1rem' }}>
            <SettingRow label="Connection URL" description="R2DBC строка подключения." settingKey="spring.r2dbc.url">
                <BufferedInput
                    value={settings['spring.r2dbc.url'] || ''}
                    onCommit={(val) => updateSetting('spring.r2dbc.url', val)}
                />
            </SettingRow>
            <SettingRow label="Username" settingKey="spring.r2dbc.username">
                <BufferedInput
                    value={settings['spring.r2dbc.username'] || 'user'}
                    onCommit={(val) => updateSetting('spring.r2dbc.username', val)}
                />
            </SettingRow>

            {/* Секция Векторного Индекса */}
            <div style={{ marginTop: '1.5rem', marginBottom: '0.5rem', fontWeight: 600 }}>HNSW Index Params</div>

            <SettingRow label="M (Connections)" description="Max connections per element." settingKey="app.vector-store.index.m">
                <BufferedInput
                    type="number"
                    value={settings['app.vector-store.index.m'] || '32'}
                    onCommit={(val) => updateSetting('app.vector-store.index.m', val)}
                />
            </SettingRow>
            <SettingRow label="EF Construction" settingKey="app.vector-store.index.ef-construction">
                <BufferedInput
                    type="number"
                    value={settings['app.vector-store.index.ef-construction'] || '128'}
                    onCommit={(val) => updateSetting('app.vector-store.index.ef-construction', val)}
                />
            </SettingRow>
        </div>
    );
};
