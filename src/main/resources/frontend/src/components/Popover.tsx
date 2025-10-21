import React, { FC, ReactNode, useState, useRef, useEffect } from 'react';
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
}

/**
 * Переиспользуемый, доступный (a11y) компонент для отображения выпадающего контента.
 * Управляет своим состоянием, позиционируется относительно триггера и закрывается
 * по клику вне области или по нажатию 'Escape'.
 * @param {PopoverProps} props - Пропсы компонента.
 * @returns {React.ReactElement}
 */
export const Popover: FC<PopoverProps> = ({ trigger, children }) => {
    const [isOpen, setIsOpen] = useState(false);
    const [pos, setPos] = useState({ top: 0, right: 0 });
    const triggerRef = useRef<HTMLDivElement>(null);
    const contentRef = useRef<HTMLDivElement>(null);

    useClickOutside(contentRef, () => {
        if (isOpen) setIsOpen(false);
    });

    useEffect(() => {
        const handleKeyDown = (e: KeyboardEvent) => {
            if (e.key === 'Escape') setIsOpen(false);
        };
        document.addEventListener('keydown', handleKeyDown);
        return () => document.removeEventListener('keydown', handleKeyDown);
    }, []);

    const togglePopover = () => {
        if (triggerRef.current) {
            const rect = triggerRef.current.getBoundingClientRect();
            const newPos = {
                top: rect.bottom + 8,
                right: window.innerWidth - rect.right,
            };
            setPos(newPos);
        }
        setIsOpen(prev => !prev);
    };

    const popoverStyle: React.CSSProperties = {
        top: `${pos.top}px`,
        right: `${pos.right}px`,
    };

    return (
        <div className={styles.popoverContainer}>
            <div ref={triggerRef} onClick={togglePopover}>
                {trigger}
            </div>
            {isOpen && createPortal(
                <div ref={contentRef} className={styles.popoverContent} style={popoverStyle} role="dialog" aria-modal="true">
                    {children}
                </div>,
                document.body
            )}
        </div>
    );
};
