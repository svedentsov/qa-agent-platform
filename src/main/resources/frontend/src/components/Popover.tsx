import React, { FC, ReactNode, useState, useRef, useLayoutEffect, useCallback, useEffect } from 'react';
import { createPortal } from 'react-dom';
import { useClickOutside } from '../hooks/useClickOutside';
import styles from './Popover.module.css';

/**
 * @interface PopoverProps
 * @description Пропсы для универсального компонента Popover.
 */
interface PopoverProps {
  /** @param trigger - Элемент-триггер, по клику на который открывается Popover. */
  trigger: ReactNode;
  /** @param children - Содержимое, которое будет отображаться внутри Popover. */
  children: ReactNode;
  /** @param isOpen - Флаг, управляющий видимостью Popover. */
  isOpen: boolean;
  /** @param onClose - Колбэк, вызываемый при запросе на закрытие. */
  onClose: () => void;
  /** @param triggerRef - Ref-объект триггера для позиционирования. */
  triggerRef: React.RefObject<HTMLDivElement>;
  /** @param [position='bottom'] - Желаемая позиция Popover относительно триггера. */
  position?: 'top' | 'bottom' | 'left' | 'right';
}

/**
 * Переиспользуемый, управляемый извне компонент для отображения выпадающего контента.
 * Динамически отслеживает положение триггера для корректного позиционирования,
 * закрывается по клику снаружи и по нажатию Escape.
 * @param {PopoverProps} props - Пропсы компонента.
 * @returns {React.ReactElement | null}
 */
export const Popover: FC<PopoverProps> = ({ trigger, children, isOpen, onClose, triggerRef, position = 'bottom' }) => {
  const [pos, setPos] = useState({ top: 0, left: 0 });
  const contentRef = useRef<HTMLDivElement>(null);
  const tooltipRoot = document.getElementById('tooltip-root');

  useClickOutside(contentRef, () => {
    if (isOpen) onClose();
  });

  useEffect(() => {
    const handleKeyDown = (e: KeyboardEvent) => {
      if (e.key === 'Escape') onClose();
    };
    if (isOpen) {
      document.addEventListener('keydown', handleKeyDown);
    }
    return () => document.removeEventListener('keydown', handleKeyDown);
  }, [isOpen, onClose]);

  const recalculatePosition = useCallback(() => {
    if (!triggerRef.current || !contentRef.current) return;

    const triggerRect = triggerRef.current.getBoundingClientRect();
    const contentRect = contentRef.current.getBoundingClientRect();
    const space = 8;
    let newPos = { top: 0, left: 0 };

    switch (position) {
      case 'top':
        newPos.top = triggerRect.top - contentRect.height - space;
        newPos.left = triggerRect.left + triggerRect.width / 2 - contentRect.width / 2;
        break;
      case 'right':
        newPos.top = triggerRect.top + triggerRect.height / 2 - contentRect.height / 2;
        newPos.left = triggerRect.right + space;
        break;
      case 'left':
        newPos.top = triggerRect.top + triggerRect.height / 2 - contentRect.height / 2;
        newPos.left = triggerRect.left - contentRect.width - space;
        break;
      default: // bottom
        newPos.top = triggerRect.bottom + space;
        newPos.left = triggerRect.right - contentRect.width;
        break;
    }

    if (newPos.left < space) newPos.left = space;
    if (newPos.left + contentRect.width > window.innerWidth - space) {
      newPos.left = window.innerWidth - contentRect.width - space;
    }
    if (newPos.top < space) newPos.top = triggerRect.bottom + space;
    if (newPos.top + contentRect.height > window.innerHeight - space) {
      newPos.top = triggerRect.top - contentRect.height - space;
    }

    setPos(newPos);
  }, [position, triggerRef]);

  useLayoutEffect(() => {
    if (isOpen) {
      recalculatePosition(); // Вызываем один раз при открытии для начального позиционирования
      const triggerEl = triggerRef.current;
      const observer = new ResizeObserver(recalculatePosition);
      if (triggerEl) observer.observe(triggerEl);

      window.addEventListener('resize', recalculatePosition);
      window.addEventListener('scroll', recalculatePosition, true);

      return () => {
        if (triggerEl) observer.unobserve(triggerEl);
        window.removeEventListener('resize', recalculatePosition);
        window.removeEventListener('scroll', recalculatePosition, true);
      };
    }
  }, [isOpen, recalculatePosition, triggerRef]);

  if (!tooltipRoot) return <>{trigger}</>;

  return (
    <>
      {trigger}
      {isOpen && createPortal(
        <div ref={contentRef} className={styles.popoverContent} style={{ top: `${pos.top}px`, left: `${pos.left}px` }} role="dialog" aria-modal="true">
          <div className={styles.popoverInner}>
            {children}
          </div>
        </div>,
        tooltipRoot
      )}
    </>
  );
};
