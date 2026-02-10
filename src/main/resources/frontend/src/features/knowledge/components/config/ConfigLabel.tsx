import React, { FC } from 'react';
import { Tooltip } from '../../../../components/Tooltip';
import { RUSSIAN_LABELS, TOOLTIP_INFO } from '../../config/config.constants';
import styles from '../KnowledgeConfigPanel.module.css';

interface ConfigLabelProps {
    settingKey: string;
    animationReady: boolean;
}

export const ConfigLabel: FC<ConfigLabelProps> = ({ settingKey, animationReady }) => {
    const info = TOOLTIP_INFO[settingKey];
    const russianLabel = RUSSIAN_LABELS[settingKey] || settingKey;

    if (!info) {
        return <label className={styles.label}>{russianLabel}</label>;
    }

    return (
        <label className={styles.label}>
            <Tooltip
                content={
                    <div style={{ maxWidth: '280px' }}>
                        <div style={{ fontWeight: 600, marginBottom: '4px' }}>{info.name}</div>
                        <div style={{ fontSize: '0.9em', opacity: 0.9 }}>{info.description}</div>
                    </div>
                }
                position="top"
                disabled={!animationReady}
            >
                <span className={`${styles.labelWithTooltip} ${!animationReady ? styles.labelTooltipDisabled : ''}`}>
                    {russianLabel}
                </span>
            </Tooltip>
        </label>
    );
};
