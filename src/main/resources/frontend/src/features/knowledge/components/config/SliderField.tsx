import React, { FC } from 'react';
import { ConfigLabel } from './ConfigLabel';
import styles from '../KnowledgeConfigPanel.module.css';

interface SliderFieldProps {
    settingKey: string;
    value: number;
    min: number;
    max: number;
    step: number;
    leftLabel: string;
    rightLabel: string;
    valueFormatter?: (value: number) => string;
    animationReady: boolean;
    onChange: (value: string) => void;
}

export const SliderField: FC<SliderFieldProps> = ({
    settingKey,
    value,
    min,
    max,
    step,
    leftLabel,
    rightLabel,
    valueFormatter = (v) => v.toString(),
    animationReady,
    onChange
}) => {
    return (
        <div className={styles.fieldGroup}>
            <ConfigLabel settingKey={settingKey} animationReady={animationReady} />
            <div className={styles.sliderRow}>
                <span className={styles.sliderLabel}>{leftLabel}</span>
                <input
                    type="range"
                    min={min}
                    max={max}
                    step={step}
                    value={value}
                    onChange={(e) => onChange(e.target.value)}
                    className={styles.slider}
                />
                <span className={styles.sliderLabel}>{rightLabel}</span>
                <span className={styles.sliderValue}>{valueFormatter(value)}</span>
            </div>
        </div>
    );
};
