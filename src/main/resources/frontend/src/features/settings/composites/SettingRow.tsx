import React, { FC, ReactNode } from 'react';
import styles from './SettingRow.module.css';
import primitiveStyles from '../primitives/Primitives.module.css';

interface SettingRowProps {
    label: string;
    description?: string;
    settingKey?: string;
    /** Элемент управления (Input, Select, Toggle и т.д.) */
    children: ReactNode;
}

/**
 * Композитный компонент для отображения одной настройки.
 * Разделяет визуальную часть (описание слева) и функциональную (контрол справа).
 */
export const SettingRow: FC<SettingRowProps> = ({ label, description, settingKey, children }) => {
    return (
        <div className={styles.container}>
            <div className={styles.info}>
                <label className={primitiveStyles.label}>{label}</label>
                {description && <p className={primitiveStyles.description}>{description}</p>}
                {settingKey && (
                    <div title={settingKey}>
                        <code className={primitiveStyles.codeKey}>{settingKey}</code>
                    </div>
                )}
            </div>
            <div className={styles.control}>
                {children}
            </div>
        </div>
    );
};
