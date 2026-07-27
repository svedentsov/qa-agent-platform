import { useEffect, useId, useRef } from 'react';
import { createPortal } from 'react-dom';
import { CircleHelp, TriangleAlert } from 'lucide-react';
import { acquireBodyClass } from '@/security/cspBodyClasses';
import { Button } from '../elements';
import { useConfirmationStore } from './confirmAction';
import styles from './ConfirmationDialog.module.css';

const FOCUSABLE_SELECTOR = [
  'button:not([disabled])',
  '[href]',
  'input:not([disabled])',
  'select:not([disabled])',
  'textarea:not([disabled])',
  '[tabindex]:not([tabindex="-1"])',
].join(',');

export const ConfirmationDialogHost = () => {
  const request = useConfirmationStore((state) => state.current);
  const settle = useConfirmationStore((state) => state.settle);
  const surfaceRef = useRef<HTMLDivElement>(null);
  const previouslyFocusedRef = useRef<HTMLElement | null>(null);
  const titleId = useId();
  const messageId = useId();

  useEffect(() => {
    if (!request) return;

    previouslyFocusedRef.current = document.activeElement instanceof HTMLElement
      ? document.activeElement
      : null;
    const releaseScrollLock = acquireBodyClass('qa-body-scroll-locked');
    const focusTimer = window.setTimeout(() => {
      surfaceRef.current?.querySelector<HTMLButtonElement>('button')?.focus();
    }, 0);

    const handleKeyDown = (event: KeyboardEvent) => {
      if (event.key === 'Escape') {
        event.preventDefault();
        event.stopImmediatePropagation();
        settle(false);
        return;
      }

      if (event.key !== 'Tab' || !surfaceRef.current) return;
      event.stopImmediatePropagation();
      const focusableElements = Array.from(
        surfaceRef.current.querySelectorAll<HTMLElement>(FOCUSABLE_SELECTOR),
      );
      if (focusableElements.length === 0) {
        event.preventDefault();
        surfaceRef.current.focus();
        return;
      }

      const firstElement = focusableElements[0];
      const lastElement = focusableElements[focusableElements.length - 1];
      if (event.shiftKey && document.activeElement === firstElement) {
        event.preventDefault();
        lastElement.focus();
      } else if (!event.shiftKey && document.activeElement === lastElement) {
        event.preventDefault();
        firstElement.focus();
      }
    };

    document.addEventListener('keydown', handleKeyDown, true);
    return () => {
      window.clearTimeout(focusTimer);
      document.removeEventListener('keydown', handleKeyDown, true);
      releaseScrollLock();
      previouslyFocusedRef.current?.focus();
      previouslyFocusedRef.current = null;
    };
  }, [request?.id, settle]);

  if (!request || typeof document === 'undefined') return null;

  const { options } = request;
  const isDanger = options.tone === 'danger';

  return createPortal(
    <div
      className={styles.overlay}
      onMouseDown={(event) => {
        if (event.target === event.currentTarget) settle(false);
      }}
    >
      <div
        ref={surfaceRef}
        className={styles.surface}
        role="alertdialog"
        aria-modal="true"
        aria-labelledby={titleId}
        aria-describedby={messageId}
        tabIndex={-1}
      >
        <div className={styles.content}>
          <div
            className={`${styles.iconFrame} ${isDanger ? styles.iconDanger : styles.iconWarning}`}
            aria-hidden="true"
          >
            {isDanger ? <TriangleAlert size={24} /> : <CircleHelp size={24} />}
          </div>
          <div className={styles.copy}>
            <p className={styles.eyebrow}>Требуется подтверждение</p>
            <h2 id={titleId} className={styles.title}>{options.title}</h2>
            <p id={messageId} className={styles.message}>{options.message}</p>
          </div>
        </div>

        <div className={styles.actions}>
          <Button
            type="button"
            variant="secondary"
            onClick={() => settle(false)}
          >
            {options.cancelLabel}
          </Button>
          <Button
            type="button"
            variant={isDanger ? 'danger' : 'primary'}
            onClick={() => settle(true)}
          >
            {options.confirmLabel}
          </Button>
        </div>
      </div>
    </div>,
    document.body,
  );
};
