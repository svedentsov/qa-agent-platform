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
    const getFieldKey = (field: IntegrationFieldDef & { key?: string }) => field.key ?? field.id;

    return (
        <div className={styles.formContainer}>
            {fields.map((field) => (
                // eslint-disable-next-line @typescript-eslint/no-explicit-any
                <React.Fragment key={getFieldKey(field)}>
                <SettingRow
                    label={field.label}
                    description={field.description}
                    settingKey={getFieldKey(field)}
                >
                    <BufferedInput
                        type={field.type || 'text'}
                        placeholder={field.placeholder}
                        // eslint-disable-next-line @typescript-eslint/no-explicit-any
                        value={settings[getFieldKey(field) as any] || ''}
                        onCommit={(val) => updateSetting(getFieldKey(field), val)}
                    />
                </SettingRow>
                </React.Fragment>
            ))}
        </div>
    );
};
