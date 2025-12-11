import React, { FC } from 'react';
import { IntegrationFieldDef } from '../IntegrationsConfig';
import { useSystemSettings } from '../../settings/hooks/useSystemSettings';
import { SettingRow } from '../../settings/composites/SettingRow';
import { BufferedInput } from '../../settings/composites/BufferedInput';
import styles from './IntegrationConfigForm.module.css';

interface IntegrationConfigFormProps {
    fields: IntegrationFieldDef[];
}

export const IntegrationConfigForm: FC<IntegrationConfigFormProps> = ({ fields }) => {
    const { settings, updateSetting } = useSystemSettings();

    if (!settings) return null;

    return (
        <div className={styles.formContainer}>
            {fields.map((field) => (
                <SettingRow
                    key={field.key}
                    label={field.label}
                    description={field.description}
                    settingKey={field.key}
                >
                    <BufferedInput
                        type={field.type || 'text'}
                        placeholder={field.placeholder}
                        value={settings[field.key] || ''}
                        onCommit={(val) => updateSetting(field.key, val)}
                    />
                </SettingRow>
            ))}
        </div>
    );
};
