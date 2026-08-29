import { useId, useRef, type FC, type ReactNode } from 'react';
import { createPortal } from 'react-dom';
import { X } from 'lucide-react';
import { useDialogFocusTrap } from '../hooks/useDialogFocusTrap';
import { useDialogDismissGuard, type DialogBeforeClose } from '../hooks/useDialogDismissGuard';
import { cspClassName } from '../security/cspDynamicStyles';
import styles from './Drawer.module.css';

export interface DrawerProps {
  isOpen: boolean;
  onClose: () => void;
  title?: ReactNode;
  ariaLabel?: string;
  children: ReactNode;
  footer?: ReactNode;
  width?: string | number;
  side?: 'left' | 'right';
  closeOnBackdrop?: boolean;
  className?: string;
  /** Return false to keep a dirty form open for Escape/backdrop/close-button dismissals. */
  beforeClose?: DialogBeforeClose;
}

/**
 * Canonical platform modal drawer.
 * It portals above the app shell, traps focus, and remains full-width on mobile.
 */
export const Drawer: FC<DrawerProps> = ({
  isOpen,
  onClose,
  title,
  ariaLabel,
  children,
  footer,
  width = '560px',
  side = 'right',
  closeOnBackdrop = true,
  className,
  beforeClose,
}) => {
  const surfaceRef = useRef<HTMLDivElement>(null);
  const reactId = useId();
  const titleId = `drawer-title-${reactId}`;

  const requestClose = useDialogDismissGuard({ onClose, beforeClose });

  useDialogFocusTrap({
    isOpen,
    onClose: () => requestClose('escape'),
    containerRef: surfaceRef,
  });

  if (!isOpen || typeof document === 'undefined') return null;

  return createPortal(
    <div
      className={styles.overlay}
      data-side={side}
      onClick={closeOnBackdrop ? () => requestClose('backdrop') : undefined}
    >
      <div
        ref={surfaceRef}
        className={cspClassName({ width }, [styles.surface, className].filter(Boolean).join(' '))}
        role="dialog"
        aria-modal="true"
        aria-labelledby={title && !ariaLabel ? titleId : undefined}
        aria-label={ariaLabel ?? (title ? undefined : 'Панель деталей')}
        tabIndex={-1}
        onClick={(event) => event.stopPropagation()}
      >
        <header className={styles.header}>
          <div id={title ? titleId : undefined} className={styles.title}>
            {title}
          </div>
          <button type="button" className={styles.closeButton} onClick={() => requestClose('close-button')} aria-label="Закрыть панель">
            <X aria-hidden="true" size={16} />
          </button>
        </header>
        <div className={styles.content}>{children}</div>
        {footer ? <footer className={styles.footer}>{footer}</footer> : null}
      </div>
    </div>,
    document.body,
  );
};

export default Drawer;
