import React from 'react';
import { useSystemSettings } from '../hooks/useSystemSettings';
import { SettingRow } from '../composites/SettingRow';
import { BufferedInput } from '../composites/BufferedInput';
import { SettingSelect } from '../primitives/Inputs';

export const SecurityPanel = () => {
    const { settings, isLoading, updateSetting } = useSystemSettings();
    if (isLoading || !settings) return <p>Загрузка...</p>;

    return (
        <div style={{ display: 'flex', flexDirection: 'column', gap: '1rem' }}>
             <SettingRow label="PII Redaction" description="Маскирование чувствительных данных." settingKey="app.security.pii-redaction.enabled">
                <SettingSelect
                    value={settings['app.security.pii-redaction.enabled'] || 'true'}
                    onChange={(e) => updateSetting('app.security.pii-redaction.enabled', e.target.value)}
                >
                    <option value="true">Enabled</option>
                    <option value="false">Disabled</option>
                </SettingSelect>
            </SettingRow>
            <SettingRow label="Max Upload Size (MB)" settingKey="app.file-storage.max-file-size-mb">
                <BufferedInput
                    type="number"
                    value={settings['app.file-storage.max-file-size-mb'] || '10'}
                    onCommit={(val) => updateSetting('app.file-storage.max-file-size-mb', val)}
                />
            </SettingRow>
        </div>
    );
};
