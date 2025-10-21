import React, { FC, ReactNode, useState, useRef } from 'react';
import { createPortal } from 'react-dom';
import styles from './Tooltip.module.css';

/**
 * @interface TooltipProps
 * @description Пропсы для компонента Tooltip.
 */
interface TooltipProps {
  children: ReactNode;
  content: ReactNode;
  position?: 'top' | 'bottom' | 'left' | 'right';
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
            let newPos = { top: 0, left: 0 };
            switch(position) {
                case 'bottom':
                    newPos = { top: rect.bottom + 8, left: rect.left + rect.width / 2 };
                    break;
                case 'left':
                    newPos = { top: rect.top + rect.height / 2, left: rect.left - 8 };
                    break;
                case 'right':
                    newPos = { top: rect.top + rect.height / 2, left: rect.right + 8 };
                    break;
                case 'top':
                default:
                    newPos = { top: rect.top - 8, left: rect.left + rect.width / 2 };
                    break;
            }
            setPos(newPos);
            setIsVisible(true);
        }
    };

    const handleMouseLeave = () => {
        setIsVisible(false);
    };

    let transform = 'translateX(-50%)';
    if (position === 'top') transform = 'translateX(-50%) translateY(-100%)';
    if (position === 'bottom') transform = 'translateX(-50%)';
    if (position === 'left') transform = 'translateX(-100%) translateY(-50%)';
    if (position === 'right') transform = 'translateY(-50%)';
    
    const tooltipStyle: React.CSSProperties = {
        top: `${pos.top}px`,
        left: `${pos.left}px`,
        transform: transform,
    };

    const contentClass = `${styles.tooltipContent} ${isVisible ? styles.visible : ''}`;
    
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
                <div className={contentClass} style={tooltipStyle} role="tooltip">
                    {content}
                </div>,
                tooltipRoot
            )}
        </div>
    );
};
