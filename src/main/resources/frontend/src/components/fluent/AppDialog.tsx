import { useEffect, useRef, type CSSProperties, type ReactNode } from 'react';
import {
  Dialog,
  DialogActions,
  DialogBody,
  DialogContent,
  DialogSurface,
  DialogTitle,
} from '@fluentui/react-components';
import styles from './AppFluent.module.css';
import { cspClassName } from '../../security/cspDynamicStyles';

interface AppDialogProps {
  open: boolean;
  onOpenChange: (open: boolean) => void;
  title: ReactNode;
  children: ReactNode;
  actions?: ReactNode;
  width?: number | string;
  modalType?: 'modal' | 'non-modal' | 'alert';
  ariaLabel?: string;
}

export const AppDialog = ({
  open,
  onOpenChange,
  title,
  children,
  actions,
  width = 640,
  modalType = 'modal',
  ariaLabel,
}: AppDialogProps) => {
  const surfaceRef = useRef<HTMLDivElement>(null);
  const previouslyFocusedRef = useRef<HTMLElement | null>(null);
  const wasOpenRef = useRef(false);

  if (open && !wasOpenRef.current) {
    const activeElement = document.activeElement instanceof HTMLElement
      ? document.activeElement
      : null;
    // The migration is intentionally route-scoped. Preserve legacy behaviour
    // outside the scoped pages while restoring focus for the migrated flows.
    previouslyFocusedRef.current = activeElement?.closest('.fluent-migration-scope')
      ? activeElement
      : null;
  }
  wasOpenRef.current = open;

  useEffect(() => {
    if (!open) return undefined;
    const timer = window.setTimeout(() => {
      const focusTarget = surfaceRef.current?.querySelector<HTMLElement>(
        'input:not([disabled]), textarea:not([disabled]), select:not([disabled]), button:not([disabled]), a[href], [tabindex]:not([tabindex="-1"])',
      );
      (focusTarget ?? surfaceRef.current)?.focus();
    }, 0);
    return () => {
      window.clearTimeout(timer);
      const focusTarget = previouslyFocusedRef.current;
      previouslyFocusedRef.current = null;
      window.setTimeout(() => {
        if (focusTarget?.isConnected) focusTarget.focus({ preventScroll: true });
      }, 0);
    };
  }, [open]);

  if (!open) {
    return null;
  }

  const dialogStyle = {
    '--app-dialog-width': typeof width === 'number' ? `${width}px` : width,
  } as CSSProperties;

  return (
    <Dialog
      open={open}
      modalType={modalType}
      onOpenChange={(_, data) => onOpenChange(data.open)}
    >
      <DialogSurface
        ref={surfaceRef}
        aria-label={ariaLabel}
        className={cspClassName(dialogStyle, styles.dialogSurface)}
      >
        <DialogBody>
          <DialogTitle>{title}</DialogTitle>
          <DialogContent>{children}</DialogContent>
          {actions && <DialogActions className={styles.dialogActions}>{actions}</DialogActions>}
        </DialogBody>
      </DialogSurface>
    </Dialog>
  );
};
