import React, { FC, ReactNode, useState, useRef } from 'react';
import { createPortal } from 'react-dom';
import styles from './Tooltip.module.css';

/**
 * @interface TooltipProps
 * @description Пропсы для компонента Tooltip.
 */
interface TooltipProps {
  /** @param {ReactNode} children - Элемент-триггер, при наведении на который появится тултип. */
  children: ReactNode;
  /** @param {ReactNode} content - Содержимое, которое будет отображаться внутри тултипа. */
  content: ReactNode;
  /** @param {'top' | 'bottom'} [position='top'] - Позиция тултипа относительно триггера. */
  position?: 'top' | 'bottom';
}

/**
 * Переиспользуемый компонент для отображения всплывающих подсказок (тултипов) при наведении.
 * Использует React Portal для надежного отображения поверх всех элементов.
 * @param {TooltipProps} props - Пропсы компонента.
 * @returns {React.ReactElement}
 */
export const Tooltip: FC<TooltipProps> = ({ children, content, position = 'top' }) => {
    const [isVisible, setIsVisible] = useState(false);
    const [pos, setPos] = useState({ top: 0, left: 0 });
    const triggerRef = useRef<HTMLDivElement>(null);
    const tooltipRoot = document.getElementById('tooltip-root');

    const handleMouseEnter = () => {
        if (triggerRef.current) {
            const rect = triggerRef.current.getBoundingClientRect();
            const newPos = {
                top: position === 'top' ? rect.top - 8 : rect.bottom + 8,
                left: rect.left + rect.width / 2,
            };
            setPos(newPos);
            setIsVisible(true);
        }
    };

    const handleMouseLeave = () => {
        setIsVisible(false);
    };

    const tooltipStyle: React.CSSProperties = {
        top: `${pos.top}px`,
        left: `${pos.left}px`,
        transform: position === 'top' 
            ? 'translateX(-50%) translateY(-100%)' 
            : 'translateX(-50%)',
    };

    const contentClass = `${styles.tooltipContent} ${isVisible ? styles.visible : ''}`;
    const arrowClass = position === 'top' ? styles.arrowTop : styles.arrowBottom;

    if (!tooltipRoot) return <>{children}</>;

    return (
        <div
            ref={triggerRef}
            className={styles.tooltipContainer}
            onMouseEnter={handleMouseEnter}
            onMouseLeave={handleMouseLeave}
        >
            {children}
            {isVisible && createPortal(
                <div
                    className={contentClass}
                    style={tooltipStyle}
                    role="tooltip"
                >
                    {content}
                    <div className={`${styles.tooltipArrow} ${arrowClass}`} />
                </div>,
                tooltipRoot
            )}
        </div>
    );
};
