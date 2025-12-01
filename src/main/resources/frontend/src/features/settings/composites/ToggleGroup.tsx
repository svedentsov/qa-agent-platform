import React, { ReactNode } from 'react';
import styles from './ToggleGroup.module.css';

export interface ToggleOption<T> {
    value: T;
    label: string;
    icon?: ReactNode;
}

interface ToggleGroupProps<T> {
    options: ToggleOption<T>[];
    value: T;
    onChange: (value: T) => void;
}

/**
 * Композит: Группа кнопок-переключателей.
 * Используется для выбора режима (Light/Dark) или макета.
 */
export function ToggleGroup<T extends string | number>({ options, value, onChange }: ToggleGroupProps<T>) {
    return (
        <div className={styles.group}>
            {options.map((option) => (
                <button
                    key={String(option.value)}
                    className={`${styles.button} ${value === option.value ? styles.active : ''}`}
                    onClick={() => onChange(option.value)}
                    type="button"
                >
                    {option.icon}
                    {option.label}
                </button>
            ))}
        </div>
    );
}
