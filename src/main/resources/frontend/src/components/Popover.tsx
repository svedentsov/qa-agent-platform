import React, { FC, ReactNode, useState, useRef, useLayoutEffect } from 'react';
import { createPortal } from 'react-dom';
import { useClickOutside } from '../hooks/useClickOutside';
import styles from './Popover.module.css';

/**
 * @interface PopoverProps
 * @description Пропсы для универсального компонента Popover.
 */
interface PopoverProps {
  /** @param {ReactNode} trigger - Элемент-триггер, по клику на который открывается Popover. */
  trigger: ReactNode;
  /** @param {ReactNode} children - Содержимое, которое будет отображаться внутри Popover. */
  children: ReactNode;
  /** @param {'top' | 'bottom'} [position='bottom'] - Желаемая позиция Popover относительно триггера. */
  position?: 'top' | 'bottom';
}

/**
 * Переиспользуемый, доступный (a11y) компонент для отображения выпадающего контента.
 * Управляет своим состоянием, позиционируется относительно триггера и закрывается
 * по клику вне области или по нажатию 'Escape'.
 * @param {PopoverProps} props - Пропсы компонента.
 * @returns {React.ReactElement}
 */
export const Popover: FC<PopoverProps> = ({ trigger, children, position = 'bottom' }) => {
    const [isOpen, setIsOpen] = useState(false);
    const [pos, setPos] = useState({ top: 0, left: 0 });
    const triggerRef = useRef<HTMLDivElement>(null);
    const contentRef = useRef<HTMLDivElement>(null);

    useClickOutside(contentRef, () => {
        if (isOpen) setIsOpen(false);
    });

    useLayoutEffect(() => {
        const handleKeyDown = (e: KeyboardEvent) => {
            if (e.key === 'Escape') setIsOpen(false);
        };
        document.addEventListener('keydown', handleKeyDown);
        return () => document.removeEventListener('keydown', handleKeyDown);
    }, []);

    useLayoutEffect(() => {
        if (isOpen && triggerRef.current && contentRef.current) {
            const triggerRect = triggerRef.current.getBoundingClientRect();
            const contentRect = contentRef.current.getBoundingClientRect();
            const space = 8;
            
            let newPos = { top: 0, left: 0 };

            if (position === 'top') {
                newPos.top = triggerRect.top - contentRect.height - space;
            } else { // 'bottom'
                newPos.top = triggerRect.bottom + space;
            }
            
            // Выравниваем по левому краю триггера
            newPos.left = triggerRect.left;

            // Коррекция, чтобы не выходить за левый/правый край экрана
            if (newPos.left < space) {
                newPos.left = space;
            }
            if (newPos.left + contentRect.width > window.innerWidth - space) {
                newPos.left = window.innerWidth - contentRect.width - space;
            }
            
            setPos(newPos);
        }
    }, [isOpen, position]);

    const togglePopover = () => {
        setIsOpen(prev => !prev);
    };

    return (
        <div className={styles.popoverContainer}>
            <div ref={triggerRef} onClick={togglePopover}>
                {trigger}
            </div>
            {isOpen && createPortal(
                <div ref={contentRef} className={styles.popoverContent} style={{ top: `${pos.top}px`, left: `${pos.left}px` }} role="dialog" aria-modal="true">
                    {children}
                </div>,
                document.body
            )}
        </div>
    );
};
