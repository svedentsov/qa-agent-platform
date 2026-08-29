import React, { ReactNode, useId, useRef } from 'react';
import { createPortal } from 'react-dom';
import { X } from 'lucide-react';
import { useDialogFocusTrap } from '../hooks/useDialogFocusTrap';
import { cspClassName } from '../security/cspDynamicStyles';
import styles from './ModalOverlay.module.css';

export interface ModalOverlayProps {
  isOpen: boolean;
  onClose: () => void;
  title?: string;
  ariaLabel?: string;
  headerActions?: ReactNode;
  hideClose?: boolean;
  children: ReactNode;
  maxWidth?: string;
  className?: string;
}

/**
 * ModalOverlay - простая обертка для модальных окон
 * 
 * Отличия от Modal:
 * - Без анимаций и backdrop-blur
 * - Меньше z-index (1000 vs 50)
 * - title опциональный
 * - Более компактный дизайн
 * 
 * Использует CSS переменные:
 * - --card, --foreground, --border, --primary, --primary-foreground
 * - --muted-foreground, --accent
 */
export const ModalOverlay: React.FC<ModalOverlayProps> = ({
  isOpen,
  onClose,
  title,
  ariaLabel = 'Диалоговое окно',
  headerActions,
  hideClose = false,
  children,
  maxWidth = '480px',
  className = '',
}) => {
  const modalRef = useRef<HTMLDivElement>(null);
  const reactId = useId();
  const titleId = `modal-overlay-title-${reactId}`;

  useDialogFocusTrap({ isOpen, onClose, containerRef: modalRef });

  if (!isOpen) {
    return null;
  }

  if (typeof document === 'undefined') {
    return null;
  }

  const overlay = (
    <div 
      className={`${styles.overlay} ${className}`}
      onClick={onClose}
    >
      <div
        ref={modalRef}
        className={cspClassName({ maxWidth }, styles.modal)}
        onClick={(event) => event.stopPropagation()}
        role="dialog"
        aria-modal="true"
        aria-labelledby={title ? titleId : undefined}
        aria-label={title ? undefined : ariaLabel}
        tabIndex={-1}
      >
        {title && (
          <div className={styles.header}>
            <h2 id={titleId} className={styles.title}>{title}</h2>
            {headerActions ? (
              <div className={styles.headerActions}>{headerActions}</div>
            ) : !hideClose ? (
              <button 
                type="button"
                className={styles.closeButton} 
                onClick={onClose}
                aria-label="Закрыть окно"
              >
                <X aria-hidden="true" size={16} />
              </button>
            ) : null}
          </div>
        )}
        <div className={styles.content}>
          {children}
        </div>
      </div>
    </div>
  );

  return createPortal(overlay, document.body);
};

export default ModalOverlay;

