import React from 'react';
import { useSystemSettings } from '../hooks/useSystemSettings';
import { SettingRow } from '../composites/SettingRow';
import { BufferedInput } from '../composites/BufferedInput';

export const IntegrationsPanel = () => {
    const { settings, isLoading, updateSetting } = useSystemSettings();
    if (isLoading || !settings) return <p>Загрузка...</p>;

    return (
        <div style={{ display: 'flex', flexDirection: 'column', gap: '1rem' }}>
             <SettingRow label="Jira URL" settingKey="app.integrations.jira.base-url">
                <BufferedInput
                    value={settings['app.integrations.jira.base-url'] || ''}
                    onCommit={(val) => updateSetting('app.integrations.jira.base-url', val)}
                />
            </SettingRow>
             <SettingRow label="Confluence URL" settingKey="app.integrations.confluence.base-url">
                <BufferedInput
                    value={settings['app.integrations.confluence.base-url'] || ''}
                    onCommit={(val) => updateSetting('app.integrations.confluence.base-url', val)}
                />
            </SettingRow>
             <SettingRow label="Git Repo URL" settingKey="app.integrations.git.repository-url">
                <BufferedInput
                    value={settings['app.integrations.git.repository-url'] || ''}
                    onCommit={(val) => updateSetting('app.integrations.git.repository-url', val)}
                />
            </SettingRow>
        </div>
    );
};
