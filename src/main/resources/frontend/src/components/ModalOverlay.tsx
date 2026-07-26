import React, { ReactNode, useEffect } from 'react';
import { createPortal } from 'react-dom';
import { acquireBodyClass } from '../security/cspBodyClasses';
import styles from './ModalOverlay.module.css';

interface ModalOverlayProps {
  isOpen: boolean;
  onClose: () => void;
  title?: string;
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
  headerActions,
  hideClose = false,
  children,
  maxWidth = '480px',
  className = '',
}) => {
  useEffect(() => {
    const handleKeyDown = (e: KeyboardEvent) => {
      if (e.key === 'Escape') {
        onClose();
      }
    };

    if (!isOpen) return undefined;

    document.addEventListener('keydown', handleKeyDown);
    const releaseScrollLock = acquireBodyClass('qa-body-scroll-locked');

    return () => {
      document.removeEventListener('keydown', handleKeyDown);
      releaseScrollLock();
    };
  }, [isOpen, onClose]);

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
      role="dialog"
      aria-modal="true"
      aria-labelledby={title ? 'modal-overlay-title' : undefined}
    >
      <div
        className={styles.modal}
        onClick={(e) => e.stopPropagation()}
        style={{ maxWidth }}
      >
        {title && (
          <div className={styles.header}>
            <h2 id="modal-overlay-title" className={styles.title}>{title}</h2>
            {headerActions ? (
              <div className={styles.headerActions}>{headerActions}</div>
            ) : !hideClose ? (
              <button 
                className={styles.closeButton} 
                onClick={onClose}
                aria-label="Закрыть окно"
              >
                <svg 
                  width="20" 
                  height="20" 
                  viewBox="0 0 24 24" 
                  fill="none" 
                  stroke="currentColor" 
                  strokeWidth="2" 
                  strokeLinecap="round" 
                  strokeLinejoin="round"
                >
                  <line x1="18" y1="6" x2="6" y2="18" />
                  <line x1="6" y1="6" x2="18" y2="18" />
                </svg>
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

