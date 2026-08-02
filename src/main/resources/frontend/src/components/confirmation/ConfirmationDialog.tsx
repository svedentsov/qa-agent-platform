import { useEffect, useId, useRef, useState } from 'react';
import { createPortal } from 'react-dom';
import { CircleHelp, Info, TriangleAlert } from 'lucide-react';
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
  const [promptValue, setPromptValue] = useState('');
  const titleId = useId();
  const messageId = useId();
  const inputId = useId();

  useEffect(() => {
    if (!request) return undefined;

    setPromptValue(request.kind === 'prompt' ? request.options.defaultValue : '');
    previouslyFocusedRef.current = document.activeElement instanceof HTMLElement
      ? document.activeElement
      : null;
    const releaseScrollLock = acquireBodyClass('qa-body-scroll-locked');
    const focusTimer = window.setTimeout(() => {
      const preferredTarget = surfaceRef.current?.querySelector<HTMLElement>(
        '[data-dialog-primary-focus="true"]',
      );
      (preferredTarget
        ?? surfaceRef.current?.querySelector<HTMLElement>(FOCUSABLE_SELECTOR)
        ?? surfaceRef.current)?.focus();
    }, 0);

    const dismiss = () => {
      if (request.kind === 'prompt') {
        settle(null);
      } else if (request.kind === 'confirm') {
        settle(false);
      } else {
        settle(true);
      }
    };

    const handleKeyDown = (event: KeyboardEvent) => {
      if (event.key === 'Escape') {
        event.preventDefault();
        event.stopImmediatePropagation();
        dismiss();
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

  const isDanger = request.options.tone === 'danger';
  const isAlert = request.kind === 'alert';
  const message = request.options.message;
  const dismiss = () => {
    if (request.kind === 'prompt') {
      settle(null);
    } else if (request.kind === 'confirm') {
      settle(false);
    } else {
      settle(true);
    }
  };
  const submit = () => {
    if (request.kind === 'prompt') {
      settle(promptValue);
    } else {
      settle(true);
    }
  };

  return createPortal(
    <div
      className={styles.overlay}
      onMouseDown={(event) => {
        if (event.target === event.currentTarget) dismiss();
      }}
    >
      <div
        ref={surfaceRef}
        className={styles.surface}
        role={request.kind === 'prompt' ? 'dialog' : 'alertdialog'}
        aria-modal="true"
        aria-labelledby={titleId}
        aria-describedby={message ? messageId : undefined}
        tabIndex={-1}
      >
        <form
          onSubmit={(event) => {
            event.preventDefault();
            submit();
          }}
        >
          <div className={styles.content}>
            <div
              className={`${styles.iconFrame} ${isDanger ? styles.iconDanger : styles.iconWarning}`}
              aria-hidden="true"
            >
              {isDanger
                ? <TriangleAlert size={24} />
                : isAlert
                  ? <Info size={24} />
                  : <CircleHelp size={24} />}
            </div>
            <div className={styles.copy}>
              <p className={styles.eyebrow}>
                {request.kind === 'prompt'
                  ? 'Требуется ввод'
                  : isAlert
                    ? 'Сообщение'
                    : 'Требуется подтверждение'}
              </p>
              <h2 id={titleId} className={styles.title}>
                {request.options.title}
              </h2>
              {message && (
                <p id={messageId} className={styles.message}>{message}</p>
              )}
              {request.kind === 'prompt' && (
                <label className={styles.promptField} htmlFor={inputId}>
                  <span>{request.options.inputLabel}</span>
                  {request.options.multiline ? (
                    <textarea
                      id={inputId}
                      data-dialog-primary-focus="true"
                      value={promptValue}
                      placeholder={request.options.placeholder}
                      rows={4}
                      onChange={(event) => setPromptValue(event.target.value)}
                    />
                  ) : (
                    <input
                      id={inputId}
                      data-dialog-primary-focus="true"
                      type="text"
                      value={promptValue}
                      placeholder={request.options.placeholder}
                      onChange={(event) => setPromptValue(event.target.value)}
                    />
                  )}
                </label>
              )}
            </div>
          </div>

          <div className={styles.actions}>
            {request.kind === 'alert' ? (
              <Button type="submit" variant="primary">
                {request.options.closeLabel}
              </Button>
            ) : (
              <>
                <Button
                  type="button"
                  variant="secondary"
                  onClick={dismiss}
                >
                  {request.options.cancelLabel}
                </Button>
                <Button
                  type="submit"
                  variant={isDanger ? 'danger' : 'primary'}
                >
                  {request.options.confirmLabel}
                </Button>
              </>
            )}
          </div>
        </form>
      </div>
    </div>,
    document.body,
  );
};
