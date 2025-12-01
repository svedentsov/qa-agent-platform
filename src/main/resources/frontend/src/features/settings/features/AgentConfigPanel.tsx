import React from 'react';
import { useSystemSettings } from '../hooks/useSystemSettings';
import { SettingRow } from '../composites/SettingRow';
import { BufferedInput } from '../composites/BufferedInput';

/**
 * Организм: Панель конфигурации агентов.
 * Управляет настройками анализаторов (Flakiness, Cost Model).
 */
export const AgentConfigPanel = () => {
    const { settings, isLoading, updateSetting } = useSystemSettings();

    if (isLoading || !settings) return <p>Загрузка...</p>;

    return (
        <div style={{ display: 'flex', flexDirection: 'column', gap: '1rem' }}>
            <div style={{ fontWeight: 600, color: 'hsl(var(--foreground))' }}>Анализ нестабильности (Flakiness)</div>

            <SettingRow
                label="Порог нестабильности (%)"
                description="Тесты с % падений выше этого считаются flaky."
                settingKey="app.analysis.flakiness.failure-rate-threshold"
            >
                <BufferedInput
                    type="number"
                    value={settings['app.analysis.flakiness.failure-rate-threshold'] || '5.0'}
                    onCommit={(val) => updateSetting('app.analysis.flakiness.failure-rate-threshold', val)}
                />
            </SettingRow>

            <SettingRow
                label="Мин. кол-во запусков"
                description="Минимальное число прогонов для анализа."
                settingKey="app.analysis.flakiness.min-runs-threshold"
            >
                <BufferedInput
                    type="number"
                    value={settings['app.analysis.flakiness.min-runs-threshold'] || '10'}
                    onCommit={(val) => updateSetting('app.analysis.flakiness.min-runs-threshold', val)}
                />
            </SettingRow>

            <div style={{ fontWeight: 600, marginTop: '1.5rem', color: 'hsl(var(--foreground))' }}>Экономическая модель (ROI)</div>

            <SettingRow
                label="Стоимость часа разработчика ($)"
                settingKey="app.analysis.cost-model.per-dev-hour"
            >
                <BufferedInput
                    type="number"
                    value={settings['app.analysis.cost-model.per-dev-hour'] || '100.0'}
                    onCommit={(val) => updateSetting('app.analysis.cost-model.per-dev-hour', val)}
                />
            </SettingRow>

            <SettingRow
                label="Стоимость тикета поддержки ($)"
                settingKey="app.analysis.cost-model.per-support-ticket"
            >
                <BufferedInput
                    type="number"
                    value={settings['app.analysis.cost-model.per-support-ticket'] || '25.0'}
                    onCommit={(val) => updateSetting('app.analysis.cost-model.per-support-ticket', val)}
                />
            </SettingRow>
        </div>
    );
};
