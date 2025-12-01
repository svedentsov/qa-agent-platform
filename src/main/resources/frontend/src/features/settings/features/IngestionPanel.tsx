import React from 'react';
import { useSystemSettings } from '../hooks/useSystemSettings';
import { SettingRow } from '../composites/SettingRow';
import { BufferedInput } from '../composites/BufferedInput';
import { SettingSelect } from '../primitives/Inputs';

export const IngestionPanel = () => {
    const { settings, isLoading, updateSetting } = useSystemSettings();
    if (isLoading || !settings) return <p>Загрузка...</p>;

    return (
        <div style={{ display: 'flex', flexDirection: 'column', gap: '1rem' }}>
            <div style={{ fontWeight: 600 }}>Chunking</div>
            <SettingRow label="Chunk Size" settingKey="app.ingestion.chunking.default-chunk-size">
                <BufferedInput
                    type="number"
                    value={settings['app.ingestion.chunking.default-chunk-size'] || '512'}
                    onCommit={(val) => updateSetting('app.ingestion.chunking.default-chunk-size', val)}
                />
            </SettingRow>
            <SettingRow label="Overlap" settingKey="app.ingestion.chunking.chunk-overlap">
                <BufferedInput
                    type="number"
                    value={settings['app.ingestion.chunking.chunk-overlap'] || '64'}
                    onCommit={(val) => updateSetting('app.ingestion.chunking.chunk-overlap', val)}
                />
            </SettingRow>

            <div style={{ fontWeight: 600, marginTop: '1rem' }}>Context Strategy</div>
            <SettingRow label="Arrangement" settingKey="app.rag.arrangement-strategy">
                <SettingSelect
                    value={settings['app.rag.arrangement-strategy'] || 'sandwich'}
                    onChange={(e) => updateSetting('app.rag.arrangement-strategy', e.target.value)}
                >
                    <option value="sandwich">Sandwich (Best at ends)</option>
                    <option value="recency">Recency (Newest first)</option>
                    <option value="passthrough">Passthrough (As is)</option>
                </SettingSelect>
            </SettingRow>
        </div>
    );
};
