import React, { useState, useRef, useEffect, useCallback } from 'react';
import { createPortal } from 'react-dom';
import { IssuePriority, IssueStatus, IssueType } from '../../types';
import { StatusBadge } from '../StatusBadge';
import styles from '../../../../components/table/styles/InlineEditableSelect.module.css';
import tableStyles from '../../../../components/table/styles/Table.module.css';

const CheckIcon = () => (
  <svg
    width="14"
    height="14"
    viewBox="0 0 24 24"
    fill="none"
    stroke="currentColor"
    strokeWidth="2.5"
    strokeLinecap="round"
    strokeLinejoin="round"
  >
    <polyline points="20 6 9 17 4 12" />
  </svg>
);

type FieldType = 'type' | 'priority' | 'status';

interface Option {
  value: string;
  label: string;
}

const TYPE_LABELS: Record<string, string> = {
  [IssueType.BUG]: 'Ошибка',
  [IssueType.FEATURE]: 'Фича',
  [IssueType.ISSUE]: 'Задача',
  [IssueType.IMPROVEMENT]: 'Улучшение',
  [IssueType.EPIC]: 'Эпик',
  [IssueType.AGENT_ISSUE]: 'Задача агента',
  [IssueType.SUB_TASK]: 'Подзадача',
};

const PRIORITY_LABELS: Record<string, string> = {
  [IssuePriority.CRITICAL]: 'Критический',
  [IssuePriority.HIGH]: 'Высокий',
  [IssuePriority.MEDIUM]: 'Средний',
  [IssuePriority.LOW]: 'Низкий',
};

const STATUS_LABELS: Record<string, string> = {
  [IssueStatus.OPEN]: 'Открыто',
  [IssueStatus.IN_PROGRESS]: 'В работе',
  [IssueStatus.IN_REVIEW]: 'На проверке',
  [IssueStatus.RESOLVED]: 'Решено',
  [IssueStatus.CLOSED]: 'Закрыто',
  [IssueStatus.REJECTED]: 'Отклонено',
  [IssueStatus.BLOCKED]: 'Заблокировано',
};

const TYPE_OPTIONS: Option[] = Object.values(IssueType).map((value) => ({
  value,
  label: TYPE_LABELS[value] || value,
}));

const PRIORITY_OPTIONS: Option[] = Object.values(IssuePriority).map((value) => ({
  value,
  label: PRIORITY_LABELS[value] || value,
}));

const STATUS_OPTIONS: Option[] = Object.values(IssueStatus).map((value) => ({
  value,
  label: STATUS_LABELS[value] || value,
}));

const OPTIONS_BY_FIELD: Record<FieldType, Option[]> = {
  type: TYPE_OPTIONS,
  priority: PRIORITY_OPTIONS,
  status: STATUS_OPTIONS,
};

interface InlineEditableIssueFieldProps {
  issueId: string;
  field: FieldType;
  value: string;
  onUpdate: (issueId: string, field: FieldType, value: string) => Promise<void>;
  disabled?: boolean;
}

export const InlineEditableIssueField: React.FC<InlineEditableIssueFieldProps> = ({
  issueId,
  field,
  value,
  onUpdate,
  disabled = false,
}) => {
  const [isOpen, setIsOpen] = useState(false);
  const [isLoading, setIsLoading] = useState(false);
  const [currentValue, setCurrentValue] = useState(value);
  const [dropdownPosition, setDropdownPosition] = useState({ top: 0, left: 0 });
  const dropdownRef = useRef<HTMLDivElement>(null);
  const triggerRef = useRef<HTMLDivElement>(null);

  useEffect(() => {
    setCurrentValue(value);
  }, [value]);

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
    e?.stopPropagation();
    e?.preventDefault();

    if (disabled || isLoading) {
      return;
    }

    if (triggerRef.current) {
      const rect = triggerRef.current.getBoundingClientRect();
      setDropdownPosition({
        top: rect.bottom + 4,
        left: rect.left,
      });
    }

    setIsOpen((prev) => !prev);
  }, [disabled, isLoading]);

  const handleSelect = useCallback(async (option: Option) => {
    if (option.value === currentValue) {
      setIsOpen(false);
      return;
    }

    setIsLoading(true);
    try {
      await onUpdate(issueId, field, option.value);
      setCurrentValue(option.value);
      setIsOpen(false);
    } catch (error) {
      console.error('Failed to update issue field:', error);
    } finally {
      setIsLoading(false);
    }
  }, [currentValue, field, issueId, onUpdate]);

  const handleKeyDown = useCallback((e: React.KeyboardEvent) => {
    if (e.key === 'Enter' || e.key === ' ') {
      e.preventDefault();
      handleToggle();
    } else if (e.key === 'Escape' && isOpen) {
      setIsOpen(false);
    }
  }, [handleToggle, isOpen]);

  const handleContainerClick = useCallback((e: React.MouseEvent) => {
    e.stopPropagation();
    e.preventDefault();
  }, []);

  const options = OPTIONS_BY_FIELD[field];

  const renderValue = () => {
    if (field === 'status') {
      return <StatusBadge status={currentValue as IssueStatus} size="sm" className={tableStyles.statusBadge} />;
    }

    if (field === 'type') {
      return <span className={tableStyles.tableText}>{TYPE_LABELS[currentValue] || currentValue}</span>;
    }

    return <span className={tableStyles.tableText}>{PRIORITY_LABELS[currentValue] || currentValue}</span>;
  };

  const isPillField = field === 'status';

  return (
    <div className={styles.container} onClick={handleContainerClick}>
      <div
        ref={triggerRef}
        className={`${styles.trigger} ${isPillField ? styles.pillTrigger : ''} ${isOpen ? styles.open : ''} ${disabled ? styles.disabled : ''} ${isLoading ? styles.loading : ''}`}
        onClick={handleToggle}
        onKeyDown={handleKeyDown}
        tabIndex={disabled ? -1 : 0}
        role="button"
        aria-haspopup="listbox"
        aria-expanded={isOpen}
      >
        {renderValue()}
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
          onMouseDown={(e) => e.stopPropagation()}
          onMouseUp={(e) => e.stopPropagation()}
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
                <span className={styles.optionText}>{option.label}</span>
                {isSelected && (
                  <span className={styles.checkmark}>
                    <CheckIcon />
                  </span>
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
