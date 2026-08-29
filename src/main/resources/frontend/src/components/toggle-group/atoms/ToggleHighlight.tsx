import React, { CSSProperties } from 'react';
import { cspClassName } from '../../../security/cspDynamicStyles';
import styles from '../styles/ToggleGroup.module.css';

export interface ToggleHighlightProps {
    /** Стили для позиционирования подсветки */
    style?: CSSProperties;
    /** Дополнительный className */
    className?: string;
}

/**
 * Атом: Анимированная подложка для активной кнопки
 * 
 * Используется внутри ToggleGroup для визуального выделения
 * активного элемента. Позиционирование управляется через style prop.
 * 
 * @example
 * <ToggleHighlight style={{ transform: 'translateX(100px)', width: '80px' }} />
 */
export const ToggleHighlight: React.FC<ToggleHighlightProps> = ({
    style,
    className,
}) => {
    return (
        <div
            className={cspClassName(
                style,
                `${styles.toggleHighlight} ${className || ''}`,
            )}
            aria-hidden="true"
        />
    );
};

export default ToggleHighlight;
