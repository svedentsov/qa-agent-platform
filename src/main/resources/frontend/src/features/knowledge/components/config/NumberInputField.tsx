import React, { FC } from 'react';
import { Tooltip } from '../../../../components/Tooltip';
import { RUSSIAN_LABELS, TOOLTIP_INFO } from '../../config/config.constants';
import styles from '../KnowledgeConfigPanel.module.css';

interface NumberInputFieldProps {
    settingKey: string;
    value: string;
    error?: string;
    hint: string;
    animationReady: boolean;
    onChange: (value: string) => void;
    onBlur: (value: string) => void;
}

export const NumberInputField: FC<NumberInputFieldProps> = ({
    settingKey,
    value,
    error,
    hint,
    animationReady,
    onChange,
    onBlur
}) => {
    const info = TOOLTIP_INFO[settingKey];
    const russianLabel = RUSSIAN_LABELS[settingKey] || settingKey;

    return (
        <div className={styles.fieldGroup}>
            <Tooltip
                content={
                    <div style={{ maxWidth: '280px' }}>
                        <div style={{ fontWeight: 600, marginBottom: '4px' }}>{info?.name}</div>
                        <div style={{ fontSize: '0.9em', opacity: 0.9 }}>{info?.description}</div>
                    </div>
                }
                position="top"
                disabled={!animationReady}
            >
                <label className={`${styles.label} ${styles.labelWithTooltip} ${!animationReady ? styles.labelTooltipDisabled : ''}`}>
                    {russianLabel} <span className={styles.labelHint}>({hint})</span>
                </label>
            </Tooltip>
            <input
                type="text"
                inputMode="numeric"
                pattern="[0-9]*"
                className={`${styles.input} ${error ? styles.inputError : ''}`}
                value={value}
                onChange={(e) => onChange(e.target.value)}
                onBlur={(e) => onBlur(e.target.value)}
            />
            {error && <p className={styles.errorText}>{error}</p>}
        </div>
    );
};
