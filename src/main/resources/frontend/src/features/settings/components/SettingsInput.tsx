import React, { FC, useState, useEffect } from 'react';
import styles from '../SettingsPage.module.css';

interface SettingsInputProps {
    label: string;
    settingKey: string;
    value: string;
    description?: string;
    type?: 'text' | 'number' | 'boolean';
    onUpdate: (key: string, val: string) => void;
}

export const SettingsInput: FC<SettingsInputProps> = ({ label, settingKey, value, description, type = 'text', onUpdate }) => {
    const [localValue, setLocalValue] = useState(value);

    useEffect(() => {
        setLocalValue(value);
    }, [value]);

    const handleBlur = () => {
        if (localValue !== value) {
            onUpdate(settingKey, localValue);
        }
    };

    const handleKeyDown = (e: React.KeyboardEvent) => {
        if (e.key === 'Enter') {
            e.currentTarget.blur();
        }
    };

    const handleChange = (e: React.ChangeEvent<HTMLInputElement | HTMLSelectElement>) => {
        setLocalValue(e.target.value);
        if (type === 'boolean') {
             onUpdate(settingKey, e.target.value);
        }
    };

    return (
        <div className={styles.settingRow}>
            <div className={styles.settingInfo}>
                <label className={styles.settingLabel}>{label}</label>
                {description && <p className={styles.settingDesc}>{description}</p>}
                <code className={styles.settingKey} title={settingKey}>{settingKey}</code>
            </div>
            <div className={styles.settingControl}>
                {type === 'boolean' ? (
                    <select
                        className={styles.select}
                        value={localValue}
                        onChange={handleChange}
                    >
                        <option value="true">Enabled</option>
                        <option value="false">Disabled</option>
                    </select>
                ) : (
                    <input
                        type={type === 'number' ? 'number' : 'text'}
                        className={styles.input}
                        value={localValue}
                        onChange={handleChange}
                        onBlur={handleBlur}
                        onKeyDown={handleKeyDown}
                    />
                )}
            </div>
        </div>
    );
};
