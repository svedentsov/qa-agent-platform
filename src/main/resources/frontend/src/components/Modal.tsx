import { useId, useRef } from 'react';
import type { FC, ReactNode } from 'react';
import { createPortal } from 'react-dom';
import { X } from 'lucide-react';
import { useDialogFocusTrap } from '../hooks/useDialogFocusTrap';
import { useDialogDismissGuard, type DialogBeforeClose } from '../hooks/useDialogDismissGuard';
import { cspClassName } from '../security/cspDynamicStyles';
import styles from './Modal.module.css';

export interface ModalProps {
  isOpen: boolean;
  onClose: () => void;
  title: string;
  children: ReactNode;
  maxWidth?: string;
  noPadding?: boolean;
  footer?: ReactNode;
  /** Return false to keep a dirty form open for Escape/backdrop/close-button dismissals. */
  beforeClose?: DialogBeforeClose;
}

export const Modal: FC<ModalProps> = ({ 
  isOpen, 
  onClose, 
  title, 
  children, 
  maxWidth, 
  noPadding = false,
  footer,
  beforeClose,
}) => {
  const modalContentRef = useRef<HTMLDivElement>(null);
  const reactId = useId();
  const titleId = `modal-title-${reactId}`;

  const requestClose = useDialogDismissGuard({ onClose, beforeClose });

  useDialogFocusTrap({
    isOpen,
    onClose: () => requestClose('escape'),
    containerRef: modalContentRef,
  });

  if (!isOpen) {
    return null;
  }

  if (typeof document === 'undefined') {
    return null;
  }

  const modal = (
    <div className={styles.overlay} onClick={() => requestClose('backdrop')}>
      <div
        ref={modalContentRef}
        className={cspClassName(maxWidth ? { maxWidth } : undefined, styles.modalContent)}
        onClick={(event) => event.stopPropagation()}
        tabIndex={-1}
        role="dialog"
        aria-modal="true"
        aria-labelledby={titleId}
      >
        <div className={styles.modalHeader}>
          <h2 id={titleId} className={styles.modalTitle}>{title}</h2>
          <button type="button" className={styles.closeButton} onClick={() => requestClose('close-button')} aria-label="Закрыть окно">
            <X size={16} />
          </button>
        </div>
        <div className={`${styles.modalBody} ${noPadding ? styles.noPadding : ''}`}>
          {children}
        </div>
        {footer && (
          <div className={styles.modalFooter}>
            {footer}
          </div>
        )}
      </div>
    </div>
  );

  return createPortal(modal, document.body);
};
