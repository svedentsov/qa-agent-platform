import React, { FC, ReactNode, useEffect } from 'react';
import { X } from 'lucide-react';
import styles from './Modal.module.css';

interface ModalProps {
  isOpen: boolean;
  onClose: () => void;
  title: string;
  children: ReactNode;
  maxWidth?: string;
  /** Убирает внутренние отступы и скролл у тела модалки. Полезно для полноразмерных макетов (split-view). */
  noPadding?: boolean;
}

export const Modal: FC<ModalProps> = ({ isOpen, onClose, title, children, maxWidth, noPadding = false }) => {

  useEffect(() => {
    const handleKeyDown = (e: KeyboardEvent) => {
      if (e.key === 'Escape') {
        onClose();
      }
    };

    if (isOpen) {
      document.addEventListener('keydown', handleKeyDown);
      document.body.style.overflow = 'hidden';
    }

    return () => {
      document.removeEventListener('keydown', handleKeyDown);
      document.body.style.overflow = 'auto';
    };
  }, [isOpen, onClose]);

  if (!isOpen) {
    return null;
  }

  const bodyClasses = `${styles.modalBody} ${noPadding ? styles.noPadding : ''}`;
  return (
    <div className={styles.overlay} onClick={onClose} role="dialog" aria-modal="true" aria-labelledby="modal-title">
      <div
          className={styles.modalContent}
          onClick={(e) => e.stopPropagation()}
          style={maxWidth ? { maxWidth } : undefined}
      >
        <div className={styles.modalHeader}>
          <h2 id="modal-title" className={styles.modalTitle}>{title}</h2>
          <button className={styles.closeButton} onClick={onClose} aria-label="Закрыть окно">
            <X size={20} />
          </button>
        </div>
        <div className={bodyClasses}>
          {children}
        </div>
      </div>
    </div>
  );
};
