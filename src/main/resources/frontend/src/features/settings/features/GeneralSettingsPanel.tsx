import React from 'react';
import { useSystemSettings } from '../hooks/useSystemSettings';
import { SettingRow } from '../composites/SettingRow';
import { BufferedInput } from '../composites/BufferedInput';
import { SettingSelect } from '../primitives/Inputs';

/**
 * Организм: Панель общих настроек.
 * Управляет квотами, планировщиками и глобальными параметрами.
 */
export const GeneralSettingsPanel = () => {
    const { settings, isLoading, updateSetting } = useSystemSettings();

    if (isLoading || !settings) return <p>Загрузка...</p>;

    return (
        <div style={{ display: 'flex', flexDirection: 'column', gap: '1rem' }}>
            <div style={{ fontWeight: 600, color: 'hsl(var(--foreground))' }}>FinOps и Квоты</div>

            <SettingRow
                label="Включить квоты"
                description="Ограничивать количество токенов для пользователей."
                settingKey="app.finops.quotas.enabled"
            >
                <SettingSelect
                    value={settings['app.finops.quotas.enabled'] || 'true'}
                    onChange={(e) => updateSetting('app.finops.quotas.enabled', e.target.value)}
                >
                    <option value="true">Enabled</option>
                    <option value="false">Disabled</option>
                </SettingSelect>
            </SettingRow>

            <SettingRow
                label="Default Tier"
                description="Уровень доступа по умолчанию для новых пользователей."
                settingKey="app.finops.quotas.default-tier"
            >
                <BufferedInput
                    value={settings['app.finops.quotas.default-tier'] || 'free'}
                    onCommit={(val) => updateSetting('app.finops.quotas.default-tier', val)}
                />
            </SettingRow>

            <div style={{ fontWeight: 600, marginTop: '1.5rem', color: 'hsl(var(--foreground))' }}>Расписания (Cron)</div>

            <SettingRow
                label="Очистка устаревших данных"
                settingKey="app.tasks.stale-cleanup.cron"
            >
                <BufferedInput
                    value={settings['app.tasks.stale-cleanup.cron'] || '0 3/15 * * * *'}
                    onCommit={(val) => updateSetting('app.tasks.stale-cleanup.cron', val)}
                />
            </SettingRow>

            <SettingRow
                label="Оптимизация индекса"
                settingKey="app.optimization.index.cron"
            >
                <BufferedInput
                    value={settings['app.optimization.index.cron'] || '0 0 4 * * ?'}
                    onCommit={(val) => updateSetting('app.optimization.index.cron', val)}
                />
            </SettingRow>
        </div>
    );
};
