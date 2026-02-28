import React, { useState, useRef, useEffect, useCallback } from 'react';
import { createPortal } from 'react-dom';
import { TableColumnSettingsProps, ColumnDef } from '../types';
import { Eye, EyeOff, ChevronUp, ChevronDown, RotateCcw } from 'lucide-react';
import styles from '../styles/Table.module.css';

export const TableColumnSettings: React.FC<TableColumnSettingsProps> = ({
  columns,
  onToggleVisibility,
  onMoveColumn,
  onReset,
  trigger,
}) => {
  const [isOpen, setIsOpen] = useState(false);
  const [position, setPosition] = useState({ top: 0, left: 0 });
  const triggerRef = useRef<HTMLDivElement>(null);
  const popoverRef = useRef<HTMLDivElement>(null);

  const handleTriggerClick = useCallback(() => {
    if (triggerRef.current) {
      const rect = triggerRef.current.getBoundingClientRect();
      setPosition({
        top: rect.bottom + 4,
        left: Math.min(rect.left, window.innerWidth - 300),
      });
    }
    setIsOpen(prev => !prev);
  }, []);

  useEffect(() => {
    if (!isOpen) return;

    const handleClickOutside = (e: MouseEvent) => {
      if (
        popoverRef.current &&
        !popoverRef.current.contains(e.target as Node) &&
        triggerRef.current &&
        !triggerRef.current.contains(e.target as Node)
      ) {
        setIsOpen(false);
      }
    };

    const handleEscape = (e: KeyboardEvent) => {
      if (e.key === 'Escape') {
        setIsOpen(false);
      }
    };

    document.addEventListener('mousedown', handleClickOutside);
    document.addEventListener('keydown', handleEscape);

    return () => {
      document.removeEventListener('mousedown', handleClickOutside);
      document.removeEventListener('keydown', handleEscape);
    };
  }, [isOpen]);

  const sortedColumns = [...columns].sort((a, b) => a.order - b.order);

  const popoverContent = isOpen && (
    <div
      ref={popoverRef}
      className={styles.popover}
      style={{ top: position.top, left: position.left }}
    >
      <div className={styles.popoverHeader}>
        <h4>Настройка колонок</h4>
        <div className={styles.headerActions}>
          <button
            className={styles.iconBtn}
            onClick={() => {
              onReset();
              setIsOpen(false);
            }}
            title="Сбросить настройки"
          >
            <RotateCcw size={14} />
          </button>
        </div>
      </div>
      <div className={styles.popoverContent}>
        {sortedColumns.map((col, index) => {
          if (col.key === 'checkbox' || col.key === 'actions') return null;

          return (
            <div
              key={col.key}
              className={`${styles.columnItem} ${!col.visible ? styles.hidden : ''}`}
            >
              <button
                className={styles.visibilityBtn}
                onClick={() => onToggleVisibility(col.key)}
                title={col.visible ? 'Скрыть' : 'Показать'}
              >
                {col.visible ? <Eye size={14} /> : <EyeOff size={14} />}
              </button>
              <span className={styles.columnName}>{col.label}</span>
              <div className={styles.moveButtons}>
                <button
                  className={styles.moveBtn}
                  onClick={() => onMoveColumn(col.key, 'up')}
                  disabled={index === 0}
                  title="Переместить вверх"
                >
                  <ChevronUp size={14} />
                </button>
                <button
                  className={styles.moveBtn}
                  onClick={() => onMoveColumn(col.key, 'down')}
                  disabled={index === sortedColumns.length - 1}
                  title="Переместить вниз"
                >
                  <ChevronDown size={14} />
                </button>
              </div>
            </div>
          );
        })}
      </div>
    </div>
  );

  return (
    <>
      <div ref={triggerRef} className={styles.triggerWrapper} onClick={handleTriggerClick}>
        {trigger}
      </div>
      {popoverContent && createPortal(popoverContent, document.body)}
    </>
  );
};

export default TableColumnSettings;