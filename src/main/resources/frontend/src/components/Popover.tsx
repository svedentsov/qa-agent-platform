import React, {
  FC,
  ReactNode,
  useState,
  useRef,
  useLayoutEffect,
  useCallback,
  useEffect,
  useId,
  type AriaRole,
} from 'react';
import { createPortal } from 'react-dom';
import { useClickOutside } from '../hooks/useClickOutside';
import { cspClassName } from '../security/cspDynamicStyles';
import styles from './Popover.module.css';

export interface PopoverProps {
  trigger: ReactNode;
  children: ReactNode;
  isOpen: boolean;
  onClose: () => void;
  triggerRef: React.RefObject<
    HTMLAnchorElement | HTMLButtonElement | HTMLDivElement
  >;
  position?:
    | 'top'
    | 'bottom'
    | 'bottom-start'
    | 'left'
    | 'right'
    | 'right-end';
  role?: AriaRole;
  ariaLabel?: string;
  ariaLabelledBy?: string;
  autoFocus?: boolean;
}

const FOCUSABLE_SELECTOR = [
  'button:not([disabled])',
  '[href]',
  'input:not([disabled])',
  'select:not([disabled])',
  'textarea:not([disabled])',
  '[tabindex]:not([tabindex="-1"])',
].join(',');

export const Popover: FC<PopoverProps> = ({
  trigger,
  children,
  isOpen,
  onClose,
  triggerRef,
  position = 'bottom',
  role = 'dialog',
  ariaLabel = 'Всплывающее окно',
  ariaLabelledBy,
  autoFocus = true,
}) => {
  const [pos, setPos] = useState({ top: 0, left: 0 });
  const contentRef = useRef<HTMLDivElement>(null);
  const previousFocusRef = useRef<HTMLElement | null>(null);
  const onCloseRef = useRef(onClose);
  onCloseRef.current = onClose;
  const reactId = useId();
  const contentId = `popover-${reactId}`;
  const tooltipRoot = typeof document === 'undefined' ? null : document.getElementById('tooltip-root');

  useClickOutside(contentRef, () => {
    if (isOpen) onCloseRef.current();
  });

  useEffect(() => {
    const handleKeyDown = (e: KeyboardEvent) => {
      if (e.key === 'Escape') {
        e.preventDefault();
        onCloseRef.current();
      }
    };
    if (isOpen) {
      previousFocusRef.current = document.activeElement instanceof HTMLElement
        ? document.activeElement
        : null;
      document.addEventListener('keydown', handleKeyDown);
      const focusFrame = window.requestAnimationFrame(() => {
        if (!autoFocus) return;
        const firstFocusable = contentRef.current?.querySelector<HTMLElement>(FOCUSABLE_SELECTOR);
        (firstFocusable ?? contentRef.current)?.focus();
      });
      return () => {
        window.cancelAnimationFrame(focusFrame);
        document.removeEventListener('keydown', handleKeyDown);
        if (previousFocusRef.current?.isConnected) previousFocusRef.current.focus();
        previousFocusRef.current = null;
      };
    }
    return undefined;
  }, [autoFocus, isOpen]);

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
      case 'right-end':
        newPos.top = triggerRect.bottom - contentRect.height;
        newPos.left = triggerRect.right + space;
        break;
      case 'left':
        newPos.top = triggerRect.top + triggerRect.height / 2 - contentRect.height / 2;
        newPos.left = triggerRect.left - contentRect.width - space;
        break;
      case 'bottom-start':
        newPos.top = triggerRect.bottom + space;
        newPos.left = triggerRect.left;
        break;
      default:
        newPos.top = triggerRect.bottom + space;
        newPos.left = triggerRect.right - contentRect.width;
        break;
    }

    const maxLeft = Math.max(space, window.innerWidth - contentRect.width - space);
    const maxTop = Math.max(space, window.innerHeight - contentRect.height - space);
    newPos.left = Math.min(Math.max(space, newPos.left), maxLeft);
    newPos.top = Math.min(Math.max(space, newPos.top), maxTop);

    setPos(newPos);
  }, [position, triggerRef]);

  useLayoutEffect(() => {
    if (isOpen) {
      recalculatePosition();
      const triggerEl = triggerRef.current;
      const contentEl = contentRef.current;
      const observer = new ResizeObserver(recalculatePosition);
      if (triggerEl) observer.observe(triggerEl);
      if (contentEl) observer.observe(contentEl);

      window.addEventListener('resize', recalculatePosition);
      window.addEventListener('scroll', recalculatePosition, true);

      return () => {
        observer.disconnect();
        window.removeEventListener('resize', recalculatePosition);
        window.removeEventListener('scroll', recalculatePosition, true);
      };
    }
  }, [isOpen, recalculatePosition, triggerRef]);

  if (!tooltipRoot) return <>{trigger}</>;

  const accessibleTrigger = React.isValidElement(trigger)
    ? React.cloneElement(trigger as React.ReactElement<Record<string, unknown>>, {
        'aria-controls': isOpen ? contentId : undefined,
        'aria-expanded': isOpen,
        'aria-haspopup': role === 'menu' || role === 'listbox' ? role : 'dialog',
      })
    : trigger;

  return (
    <>
      {accessibleTrigger}
      {isOpen && createPortal(
        <div
          id={contentId}
          ref={contentRef}
          className={cspClassName({ top: pos.top, left: pos.left }, styles.popoverContent)}
          role={role}
          aria-label={ariaLabelledBy ? undefined : ariaLabel}
          aria-labelledby={ariaLabelledBy}
          tabIndex={-1}
        >
          <div className={styles.popoverInner}>
            {children}
          </div>
        </div>,
        tooltipRoot
      )}
    </>
  );
};
