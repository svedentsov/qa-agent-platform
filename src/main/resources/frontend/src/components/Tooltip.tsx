import React, { FC, ReactNode, useState, useRef, useLayoutEffect } from 'react';
import { createPortal } from 'react-dom';
import { useSuperellipse } from '../hooks/useSuperellipse';
import containerStyles from './SuperellipseContainer.module.css';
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
 * Переиспользуемый, адаптивный компонент для отображения всплывающих подсказок.
 * Динамически корректирует свою позицию, чтобы не выходить за пределы экрана.
 * Форма скругления управляется хуком `useSuperellipse`.
 * @param {TooltipProps} props - Пропсы компонента.
 * @returns {React.ReactElement}
 */
export const Tooltip: FC<TooltipProps> = ({ children, content, position = 'top' }) => {
    const [isVisible, setIsVisible] = useState(false);
    const [pos, setPos] = useState({ top: 0, left: 0 });
    const triggerRef = useRef<HTMLDivElement>(null);
    const tooltipRef = useRef<HTMLDivElement>(null);
    useSuperellipse(tooltipRef);
    const tooltipRoot = document.getElementById('tooltip-root');

    const handleMouseEnter = () => {
        setIsVisible(true);
    };

    const handleMouseLeave = () => {
        setIsVisible(false);
    };

    useLayoutEffect(() => {
        if (isVisible && triggerRef.current && tooltipRef.current) {
            const triggerRect = triggerRef.current.getBoundingClientRect();
            const tooltipRect = tooltipRef.current.getBoundingClientRect();
            const space = 8; // Отступ от элемента

            let newPos = { top: 0, left: 0 };

            switch (position) {
                case 'bottom':
                    newPos = {
                        top: triggerRect.bottom + space,
                        left: triggerRect.left + triggerRect.width / 2 - tooltipRect.width / 2,
                    };
                    break;
                case 'left':
                    newPos = {
                        top: triggerRect.top + triggerRect.height / 2 - tooltipRect.height / 2,
                        left: triggerRect.left - tooltipRect.width - space,
                    };
                    break;
                case 'right':
                    newPos = {
                        top: triggerRect.top + triggerRect.height / 2 - tooltipRect.height / 2,
                        left: triggerRect.right + space,
                    };
                    break;
                case 'top':
                default:
                    newPos = {
                        top: triggerRect.top - tooltipRect.height - space,
                        left: triggerRect.left + triggerRect.width / 2 - tooltipRect.width / 2,
                    };
                    break;
            }

            // Коррекция, чтобы не выходить за левый/правый край экрана
            if (newPos.left < space) newPos.left = space;
            if (newPos.left + tooltipRect.width > window.innerWidth - space) {
                newPos.left = window.innerWidth - tooltipRect.width - space;
            }

            setPos(newPos);
        }
    }, [isVisible, position]);

    if (!tooltipRoot) return <>{children}</>;

    return (
        <div
            ref={triggerRef}
            className={styles.tooltipContainer}
            onMouseEnter={handleMouseEnter}
            onMouseLeave={handleMouseLeave}
        >
            {children}
            {createPortal(
                <div
                    ref={tooltipRef}
                    className={`${styles.tooltipContent} ${containerStyles.container} ${isVisible ? styles.visible : ''}`}
                    style={{ top: `${pos.top}px`, left: `${pos.left}px` }}
                    role="tooltip"
                >
                    {content}
                </div>,
                tooltipRoot
            )}
        </div>
    );
};
