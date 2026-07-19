import React, { FC, ReactNode } from 'react';
import styles from './SettingRow.module.css';
import primitiveStyles from '../primitives/Primitives.module.css';

interface SettingRowProps {
    label: string;
    description?: string;
    settingKey?: string;
    children: ReactNode;
}

export const SettingRow: FC<SettingRowProps> = ({ label, description, settingKey, children }) => {
    return (
        <div className={styles.container} data-settings-row>
            <div className={styles.info} data-settings-info>
                <label className={primitiveStyles.label} data-settings-label>{label}</label>
                {description && <p className={primitiveStyles.description} data-settings-description>{description}</p>}
                {settingKey && (
                    <div title={settingKey} data-settings-key>
                        <code className={primitiveStyles.codeKey}>{settingKey}</code>
                    </div>
                )}
            </div>
            <div className={styles.control} data-settings-control>
                {children}
            </div>
        </div>
    );
};
