import React, { useState, useRef, useEffect, ReactNode } from 'react';
import { Settings2, X, Eye, EyeOff, ChevronUp, ChevronDown, RotateCcw } from 'lucide-react';
import { createPortal } from 'react-dom';
import { ColumnConfig } from './types';
import styles from './TestCasesTable.module.css';

interface ColumnSettingsProps {
  columns: ColumnConfig[];
  onToggleVisibility: (key: string) => void;
  onMoveColumn: (key: string, direction: 'up' | 'down') => void;
  onReset: () => void;
  trigger?: ReactNode;
}

export const ColumnSettings: React.FC<ColumnSettingsProps> = ({
  columns,
  onToggleVisibility,
  onMoveColumn,
  onReset,
  trigger,
}) => {
  const [isOpen, setIsOpen] = useState(false);
  const [popoverPosition, setPopoverPosition] = useState<{ top: number; right: number } | null>(null);
  const popoverRef = useRef<HTMLDivElement>(null);
  const triggerRef = useRef<HTMLDivElement>(null);
  const rafRef = useRef<number | null>(null);

  // Close popover when clicking outside
  useEffect(() => {
    const handleClickOutside = (event: MouseEvent) => {
      if (
        popoverRef.current &&
        !popoverRef.current.contains(event.target as Node) &&
        !triggerRef.current?.contains(event.target as Node)
      ) {
        setIsOpen(false);
      }
    };

    if (isOpen) {
      document.addEventListener('mousedown', handleClickOutside);
    }

    return () => {
      document.removeEventListener('mousedown', handleClickOutside);
    };
  }, [isOpen]);

  // Get all columns sorted by order (excluding checkbox)
  const sortedColumns = [...columns]
    .filter(col => col.key !== 'checkbox')
    .sort((a, b) => a.order - b.order);

  const handleTriggerClick = (e: React.MouseEvent) => {
    e.stopPropagation();
    if (!isOpen && triggerRef.current) {
      // Calculate position before opening to avoid jitter
      const rect = triggerRef.current.getBoundingClientRect();
      const newPosition = {
        top: rect.bottom + 4,
        right: window.innerWidth - rect.right,
      };
      setPopoverPosition(newPosition);
      // Use requestAnimationFrame to ensure position is set before opening
      if (rafRef.current) {
        cancelAnimationFrame(rafRef.current);
      }
      rafRef.current = requestAnimationFrame(() => {
        setIsOpen(true);
      });
    } else {
      setIsOpen(false);
    }
  };

  // Cleanup RAF on unmount
  useEffect(() => {
    return () => {
      if (rafRef.current) {
        cancelAnimationFrame(rafRef.current);
      }
    };
  }, []);

  return (
    <div className={styles.columnSettings}>
      <div
        ref={triggerRef}
        onClick={handleTriggerClick}
        className={styles.triggerWrapper}
      >
        {trigger || (
          <button
            className={`${styles.settingsBtn} ${isOpen ? styles.active : ''}`}
            title="Настройка колонок"
          >
            <Settings2 size={16} />
            Колонки
          </button>
        )}
      </div>

      {isOpen && createPortal(
        <div 
          ref={popoverRef} 
          className={styles.popover}
          style={{
            position: 'fixed',
            top: popoverPosition?.top,
            right: popoverPosition?.right,
          }}
        >
          <div className={styles.popoverHeader}>
            <h4>Настройка колонок</h4>
            <div className={styles.headerActions}>
              <button
                className={styles.iconBtn}
                onClick={onReset}
                title="Сбросить настройки"
              >
                <RotateCcw size={18} />
              </button>
              <button
                className={styles.iconBtn}
                onClick={() => setIsOpen(false)}
                title="Закрыть"
              >
                <X size={20} />
              </button>
            </div>
          </div>

          <div className={styles.popoverContent}>
            {sortedColumns.map((col, index) => (
              <div 
                key={col.key} 
                className={`${styles.columnItem} ${!col.visible ? styles.hidden : ''}`}
              >
                <button
                  className={styles.visibilityBtn}
                  onClick={() => onToggleVisibility(col.key)}
                  title={col.visible ? 'Скрыть' : 'Показать'}
                >
                  {col.visible ? <Eye size={16} /> : <EyeOff size={16} />}
                </button>
                <span className={styles.columnName}>{col.label}</span>
                {col.visible && (
                  <div className={styles.moveButtons}>
                    <button
                      className={styles.moveBtn}
                      onClick={() => onMoveColumn(col.key, 'up')}
                      disabled={index === 0}
                      title="Вверх"
                    >
                      <ChevronUp size={16} />
                    </button>
                    <button
                      className={styles.moveBtn}
                      onClick={() => onMoveColumn(col.key, 'down')}
                      disabled={index === sortedColumns.filter(c => c.visible).length - 1}
                      title="Вниз"
                    >
                      <ChevronDown size={16} />
                    </button>
                  </div>
                )}
              </div>
            ))}
          </div>
        </div>,
        document.body
      )}
    </div>
  );
};
