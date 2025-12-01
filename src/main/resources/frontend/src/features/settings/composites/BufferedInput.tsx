import React, { useState, useEffect, InputHTMLAttributes } from 'react';
import { SettingInput } from '../primitives/Inputs';

interface BufferedInputProps extends Omit<InputHTMLAttributes<HTMLInputElement>, 'onChange'> {
    value: string;
    onCommit: (val: string) => void;
}

/**
 * Композит: Поле ввода с буферизацией.
 * Обновляет внешнее состояние только при потере фокуса (blur) или нажатии Enter.
 * Позволяет свободно печатать без триггера API-запросов.
 */
export const BufferedInput: React.FC<BufferedInputProps> = ({ value, onCommit, ...props }) => {
    const [localValue, setLocalValue] = useState(value);

    useEffect(() => {
        setLocalValue(value);
    }, [value]);

    const handleBlur = () => {
        if (localValue !== value) {
            onCommit(localValue);
        }
    };

    const handleKeyDown = (e: React.KeyboardEvent<HTMLInputElement>) => {
        if (e.key === 'Enter') {
            e.currentTarget.blur();
        }
    };

    return (
        <SettingInput
            {...props}
            value={localValue}
            onChange={(e) => setLocalValue(e.target.value)}
            onBlur={handleBlur}
            onKeyDown={handleKeyDown}
        />
    );
};
