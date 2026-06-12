import React, { useState, useRef, useEffect, useCallback } from 'react';
import { createPortal } from 'react-dom';
import {
  RequirementPriority,
  RequirementStatus,
  RequirementWorkflowStatuses,
  RequirementType,
  getRequirementPriorityLabel,
  getRequirementStatusLabel,
  getRequirementTypeLabel,
} from '../../api/requirementsApi';
import { RequirementStatusBadge } from './RequirementStatusBadge';
import traceabilityStyles from './styles/Traceability.module.css';
import styles from '../../../../components/table/styles/InlineEditableSelect.module.css';
import tableStyles from '../../../../components/table/styles/Table.module.css';

type FieldType = 'type' | 'priority' | 'status';

interface Option {
  value: string;
  label: string;
}

const TYPE_OPTIONS: Option[] = (
  ['FUNCTIONAL', 'NON_FUNCTIONAL', 'BUSINESS_RULE', 'CONSTRAINT', 'SECURITY', 'PERFORMANCE', 'USABILITY'] as RequirementType[]
).map((value) => ({
  value,
  label: getRequirementTypeLabel(value),
}));

const PRIORITY_OPTIONS: Option[] = (
  ['CRITICAL', 'HIGH', 'MEDIUM', 'LOW', 'OPTIONAL'] as RequirementPriority[]
).map((value) => ({
  value,
  label: getRequirementPriorityLabel(value),
}));

const STATUS_OPTIONS: Option[] = (
  RequirementWorkflowStatuses as readonly RequirementStatus[]
).map((value) => ({
  value,
  label: getRequirementStatusLabel(value),
}));

const OPTIONS_BY_FIELD: Record<FieldType, Option[]> = {
  type: TYPE_OPTIONS,
  priority: PRIORITY_OPTIONS,
  status: STATUS_OPTIONS,
};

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

interface InlineEditableRequirementFieldProps {
  requirementId: string;
  field: FieldType;
  value: string;
  onUpdate: (requirementId: string, field: FieldType, value: string) => Promise<void>;
  plain?: boolean;
  hidePillBorder?: boolean;
}

export const InlineEditableRequirementField: React.FC<InlineEditableRequirementFieldProps> = ({
  requirementId,
  field,
  value,
  onUpdate,
  plain = false,
  hidePillBorder = false,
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

    if (isLoading) {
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
  }, [isLoading]);

  const handleSelect = useCallback(async (option: Option) => {
    if (option.value === currentValue) {
      setIsOpen(false);
      return;
    }

    setIsLoading(true);
    try {
      await onUpdate(requirementId, field, option.value);
      setCurrentValue(option.value);
      setIsOpen(false);
    } catch (error) {
      console.error('Failed to update requirement field:', error);
    } finally {
      setIsLoading(false);
    }
  }, [currentValue, field, onUpdate, requirementId]);

  const handleContainerClick = useCallback((e: React.MouseEvent) => {
    e.stopPropagation();
    e.preventDefault();
  }, []);

  const options = OPTIONS_BY_FIELD[field];

  const renderValue = () => {
    if (field === 'status') {
      return <RequirementStatusBadge status={currentValue as RequirementStatus} size="small" className={tableStyles.statusBadge} />;
    }
    const plainPillClassName = `${tableStyles.tableText} ${tableStyles.statusBadge} ${hidePillBorder ? tableStyles.borderlessPill : ''}`;
    if (field === 'type') {
      if (plain) {
        return (
          <span className={plainPillClassName}>
            {getRequirementTypeLabel(currentValue as RequirementType)}
          </span>
        );
      }
      return (
        <span className={`${tableStyles.tablePill} ${traceabilityStyles.typeBadge} ${traceabilityStyles[(currentValue || 'FUNCTIONAL').toLowerCase()]}`}>
          {getRequirementTypeLabel(currentValue as RequirementType)}
        </span>
      );
    }
    if (plain) {
      return (
        <span className={plainPillClassName}>
          {getRequirementPriorityLabel(currentValue as RequirementPriority)}
        </span>
      );
    }
    return (
      <span className={`${tableStyles.priorityBadge} ${traceabilityStyles.priorityBadge} ${traceabilityStyles[(currentValue || 'MEDIUM').toLowerCase()]}`}>
        {getRequirementPriorityLabel(currentValue as RequirementPriority)}
      </span>
    );
  };

  const isPillField = field === 'status' || field === 'type' || field === 'priority';

  return (
    <div className={styles.container} onClick={handleContainerClick}>
      <div
        ref={triggerRef}
        className={`${styles.trigger} ${isPillField ? styles.pillTrigger : ''} ${isLoading ? styles.loading : ''}`}
        onClick={handleToggle}
        tabIndex={0}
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
