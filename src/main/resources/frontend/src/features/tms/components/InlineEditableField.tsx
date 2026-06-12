import React, { useState, useRef, useEffect, useCallback } from 'react';
import { createPortal } from 'react-dom';
import { StatusBadge } from './StatusBadge';
import {
  TestCaseType,
  Priority,
  TestCaseStatus,
  TestCaseTypeType,
  PriorityType,
  TestCaseStatusType,
  TestTypeLabels,
  PriorityLabels,
  TestCaseStatusLabels,
} from '../types';
import styles from '../../../components/table/styles/InlineEditableSelect.module.css';
import tableStyles from '../../../components/table/styles/Table.module.css';

// Цвета для статуса (из StatusBadge)
const STATUS_COLORS: Record<TestCaseStatusType, string> = {
  [TestCaseStatus.DRAFT]: 'hsl(220, 9%, 85%)',
  [TestCaseStatus.DETAILING]: 'hsl(221, 83%, 90%)',
  [TestCaseStatus.EDITING]: 'hsl(25, 95%, 88%)',
  [TestCaseStatus.PENDING_APPROVAL]: 'hsl(38, 92%, 88%)',
  [TestCaseStatus.APPROVED]: 'hsl(142, 71%, 88%)',
  [TestCaseStatus.ACTIVE]: 'hsl(142, 71%, 88%)',
  [TestCaseStatus.ARCHIVED]: 'hsl(220, 9%, 80%)',
};

// Иконка галочки
const CheckIcon = () => (
  <svg width="14" height="14" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2.5" strokeLinecap="round" strokeLinejoin="round">
    <polyline points="20 6 9 17 4 12" />
  </svg>
);

type FieldType = 'type' | 'priority' | 'status';

interface Option {
  value: string;
  label: string;
}

const TYPE_OPTIONS: Option[] = Object.values(TestCaseType).map((value) => ({
  value,
  label: TestTypeLabels[value as TestCaseTypeType],
}));

const PRIORITY_OPTIONS: Option[] = Object.values(Priority).map((value) => ({
  value,
  label: PriorityLabels[value as PriorityType],
}));

const STATUS_OPTIONS: Option[] = Object.values(TestCaseStatus).map((value) => ({
  value,
  label: TestCaseStatusLabels[value as TestCaseStatusType],
}));

const OPTIONS_BY_FIELD: Record<FieldType, Option[]> = {
  type: TYPE_OPTIONS,
  priority: PRIORITY_OPTIONS,
  status: STATUS_OPTIONS,
};

interface InlineEditableFieldProps {
  testCaseId: string;
  field: FieldType;
  value: string;
  onUpdate: (testCaseId: string, field: FieldType, value: string) => Promise<void>;
  onSuccess?: () => void;
  disabled?: boolean;
  hidePillBorder?: boolean;
  plain?: boolean; // Если true, отображает просто текст без цветного выделения (для type и priority)
}

export const InlineEditableField: React.FC<InlineEditableFieldProps> = ({
  testCaseId,
  field,
  value,
  onUpdate,
  onSuccess,
  disabled = false,
  hidePillBorder = false,
  plain = false,
}) => {
  const [isOpen, setIsOpen] = useState(false);
  const [isLoading, setIsLoading] = useState(false);
  const [currentValue, setCurrentValue] = useState(value);
  const [dropdownPosition, setDropdownPosition] = useState({ top: 0, left: 0 });
  const dropdownRef = useRef<HTMLDivElement>(null);
  const triggerRef = useRef<HTMLDivElement>(null);

  // Синхронизируем значение с пропсами
  useEffect(() => {
    setCurrentValue(value);
  }, [value]);

  // Закрытие при клике вне
  useEffect(() => {
    const handleClickOutside = (event: MouseEvent) => {
      if (
        dropdownRef.current &&
        !dropdownRef.current.contains(event.target as Node) &&
        triggerRef.current &&
        !triggerRef.current.contains(event.target as Node)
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

  const handleToggle = useCallback((e?: React.MouseEvent) => {
    if (e?.shiftKey || e?.ctrlKey || e?.metaKey) {
      return;
    }

    e?.stopPropagation();
    e?.preventDefault();
    if (!disabled && !isLoading) {
      // Вычисляем позицию ДО открытия dropdown, чтобы избежать мелькания в левом верхнем углу
      if (triggerRef.current) {
        const rect = triggerRef.current.getBoundingClientRect();
        setDropdownPosition({
          top: rect.bottom + 4,
          left: rect.left,
        });
      }
      setIsOpen((prev) => !prev);
    }
  }, [disabled, isLoading]);

  const handleSelect = useCallback(
    async (option: Option) => {
      if (option.value === currentValue) {
        setIsOpen(false);
        return;
      }

      setIsLoading(true);
      try {
        await onUpdate(testCaseId, field, option.value);
        setCurrentValue(option.value);
        setIsOpen(false);
        onSuccess?.();
      } catch (error) {
        console.error('Failed to update field:', error);
        // Восстанавливаем старое значение при ошибке
      } finally {
        setIsLoading(false);
      }
    },
    [testCaseId, field, currentValue, onUpdate, onSuccess]
  );

  const handleKeyDown = useCallback(
    (e: React.KeyboardEvent) => {
      if (e.key === 'Enter' || e.key === ' ') {
        e.preventDefault();
        handleToggle();
      } else if (e.key === 'Escape' && isOpen) {
        setIsOpen(false);
      }
    },
    [handleToggle, isOpen]
  );

  const options = OPTIONS_BY_FIELD[field];

  const handleContainerClick = useCallback((e: React.MouseEvent) => {
    if (e.shiftKey || e.ctrlKey || e.metaKey) {
      return;
    }

    e.stopPropagation();
    e.preventDefault();
  }, []);

  // Останавливаем всплытие mousedown/mouseup чтобы не триггерить drag selection на таблице
  const handleDropdownMouseDown = useCallback((e: React.MouseEvent) => {
    e.stopPropagation();
  }, []);

  const handleDropdownMouseUp = useCallback((e: React.MouseEvent) => {
    e.stopPropagation();
  }, []);

  const auxiliaryPillClassName = `${tableStyles.statusBadge} ${hidePillBorder ? tableStyles.borderlessPill : ''}`;

  return (
    <div className={styles.container} onClick={handleContainerClick}>
      <div
        ref={triggerRef}
        className={`${styles.trigger} ${field === 'status' ? styles.statusTrigger : ''} ${isOpen ? styles.open : ''} ${disabled ? styles.disabled : ''} ${isLoading ? styles.loading : ''}`}
        onClick={handleToggle}
        onKeyDown={handleKeyDown}
        tabIndex={disabled ? -1 : 0}
        role="button"
        aria-haspopup="listbox"
        aria-expanded={isOpen}
      >
        {field === 'status' ? (
          <StatusBadge status={currentValue as TestCaseStatusType} type="status" className={tableStyles.statusBadge} />
        ) : field === 'type' ? (
          <StatusBadge status={currentValue as TestCaseTypeType} type="type" plain={plain} className={auxiliaryPillClassName} />
        ) : (
          <StatusBadge status={currentValue as PriorityType} type="priority" plain={plain} className={auxiliaryPillClassName} />
        )}
      </div>

      {isOpen && createPortal(
        <div
          ref={dropdownRef}
          className={styles.dropdown}
          role="listbox"
          style={{
            position: 'fixed',
            top: dropdownPosition.top,
            left: dropdownPosition.left,
            zIndex: 9999,
          }}
          onMouseDown={handleDropdownMouseDown}
          onMouseUp={handleDropdownMouseUp}
        >
          {options.map((option) => {
            const isSelected = option.value === currentValue;
            
            return (
              <div
                key={option.value}
                className={`${styles.option} ${isSelected ? styles.selected : ''}`}
                onClick={() => handleSelect(option)}
                role="option"
                aria-selected={isSelected}
              >
                {field === 'status' ? (
                  // Для статуса - цветной индикатор + текст
                  <>
                    <span 
                      className={styles.colorIndicator} 
                      style={{ backgroundColor: STATUS_COLORS[option.value as TestCaseStatusType] }}
                    />
                    <span className={styles.optionLabel}>{option.label}</span>
                    {isSelected && (
                      <span className={styles.checkmark}>
                        <CheckIcon />
                      </span>
                    )}
                  </>
                ) : (
                  // Для типа и приоритета - просто текст + галочка
                  <>
                    <span className={styles.optionText}>{option.label}</span>
                    {isSelected && (
                      <span className={styles.checkmark}>
                        <CheckIcon />
                      </span>
                    )}
                  </>
                )}
              </div>
            );
          })}
        </div>,
        document.body
      )}
    </div>
  );
};

export default InlineEditableField;
