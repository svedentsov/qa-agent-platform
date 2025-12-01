import React from 'react';
import { useSystemSettings } from '../hooks/useSystemSettings';
import { SettingRow } from '../composites/SettingRow';
import { BufferedInput } from '../composites/BufferedInput';
import { SettingSelect } from '../primitives/Inputs';

export const RagSettingsPanel = () => {
    const { settings, isLoading, updateSetting } = useSystemSettings();
    if (isLoading || !settings) return <p>Загрузка...</p>;

    const alphaValue = parseFloat(settings['app.rag.retrieval.hybrid.alpha'] || '0.7');

    return (
        <div style={{ display: 'flex', flexDirection: 'column', gap: '1rem' }}>
            <SettingRow label="Top K" description="Кол-во извлекаемых документов." settingKey="app.rag.retrieval.hybrid.vector-search.top-k">
                <BufferedInput
                    type="number"
                    value={settings['app.rag.retrieval.hybrid.vector-search.top-k'] || '5'}
                    onCommit={(val) => updateSetting('app.rag.retrieval.hybrid.vector-search.top-k', val)}
                />
            </SettingRow>

            <SettingRow label="Similarity Threshold" description="Порог отсечения (0.0 - 1.0)." settingKey="app.rag.retrieval.hybrid.vector-search.similarity-threshold">
                <BufferedInput
                    type="number"
                    step="0.05"
                    value={settings['app.rag.retrieval.hybrid.vector-search.similarity-threshold'] || '0.7'}
                    onCommit={(val) => updateSetting('app.rag.retrieval.hybrid.vector-search.similarity-threshold', val)}
                />
            </SettingRow>

            <SettingRow
                label="Hybrid Search Weight (Alpha)"
                description="Баланс: 0 (Только ключевые слова) <-> 1 (Только вектора)."
                settingKey="app.rag.retrieval.hybrid.alpha"
            >
                <div style={{ display: 'flex', alignItems: 'center', gap: '1rem', width: '100%', maxWidth: '240px' }}>
                    <span style={{ fontSize: '0.75rem', color: 'hsl(var(--muted-foreground))' }}>FTS</span>
                    <input
                        type="range"
                        min="0" max="1" step="0.1"
                        value={alphaValue}
                        onChange={(e) => updateSetting('app.rag.retrieval.hybrid.alpha', e.target.value)}
                        style={{ flexGrow: 1, cursor: 'pointer', accentColor: 'hsl(var(--primary))' }}
                    />
                    <span style={{ fontSize: '0.75rem', color: 'hsl(var(--muted-foreground))' }}>Vec</span>
                    <span style={{ fontWeight: 600, minWidth: '30px', textAlign: 'right', fontSize: '0.9rem' }}>
                        {alphaValue}
                    </span>
                </div>
            </SettingRow>

            <SettingRow label="Reranking" description="Включить второй этап ранжирования." settingKey="app.reranking.enabled">
                <SettingSelect
                    value={settings['app.reranking.enabled'] || 'true'}
                    onChange={(e) => updateSetting('app.reranking.enabled', e.target.value)}
                >
                    <option value="true">Enabled</option>
                    <option value="false">Disabled</option>
                </SettingSelect>
            </SettingRow>
        </div>
    );
};
