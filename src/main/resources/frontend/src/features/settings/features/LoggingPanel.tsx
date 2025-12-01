import React from 'react';
import { useSystemSettings } from '../hooks/useSystemSettings';
import { SettingRow } from '../composites/SettingRow';
import { SettingSelect } from '../primitives/Inputs';

const LOG_LEVELS = ['TRACE', 'DEBUG', 'INFO', 'WARN', 'ERROR'];

export const LoggingPanel = () => {
    const { settings, isLoading, updateSetting } = useSystemSettings();
    if (isLoading || !settings) return <p>Загрузка...</p>;

    const renderLevelSelect = (label: string, key: string) => (
        <SettingRow label={label} settingKey={key}>
            <SettingSelect
                value={settings[key] || 'INFO'}
                onChange={(e) => updateSetting(key, e.target.value)}
            >
                {LOG_LEVELS.map(l => <option key={l} value={l}>{l}</option>)}
            </SettingSelect>
        </SettingRow>
    );

    return (
        <div style={{ display: 'flex', flexDirection: 'column', gap: '1rem' }}>
            {renderLevelSelect('Root Level', 'logging.level.root')}
            {renderLevelSelect('App Level (com.example)', 'logging.level.com.example.ragollama')}
            {renderLevelSelect('Spring Web', 'logging.level.org.springframework.web')}
            {renderLevelSelect('R2DBC', 'logging.level.org.springframework.r2dbc')}

            <SettingRow label="Include Stacktrace" description="В API ответах." settingKey="server.error.include-stacktrace">
                 <SettingSelect
                    value={settings['server.error.include-stacktrace'] || 'never'}
                    onChange={(e) => updateSetting('server.error.include-stacktrace', e.target.value)}
                >
                    <option value="never">Never</option>
                    <option value="always">Always</option>
                    <option value="on_param">On Param</option>
                </SettingSelect>
            </SettingRow>
        </div>
    );
};
