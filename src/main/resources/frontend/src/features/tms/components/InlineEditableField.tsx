import React, { useCallback } from 'react';
import { InlineEditableSelect, InlineEditableSelectOption } from '../../../components/table';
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
import tableStyles from '../../../components/table/styles/Table.module.css';

const STATUS_COLORS: Record<TestCaseStatusType, string> = {
  [TestCaseStatus.DRAFT]: 'hsl(220, 9%, 85%)',
  [TestCaseStatus.DETAILING]: 'hsl(221, 83%, 90%)',
  [TestCaseStatus.EDITING]: 'hsl(25, 95%, 88%)',
  [TestCaseStatus.PENDING_APPROVAL]: 'hsl(38, 92%, 88%)',
  [TestCaseStatus.APPROVED]: 'hsl(142, 71%, 88%)',
  [TestCaseStatus.ACTIVE]: 'hsl(142, 71%, 88%)',
  [TestCaseStatus.ARCHIVED]: 'hsl(220, 9%, 80%)',
};

type FieldType = 'type' | 'priority' | 'status';

const TYPE_OPTIONS: InlineEditableSelectOption[] = Object.values(TestCaseType).map((value) => ({
  value,
  label: TestTypeLabels[value as TestCaseTypeType],
}));

const PRIORITY_OPTIONS: InlineEditableSelectOption[] = Object.values(Priority).map((value) => ({
  value,
  label: PriorityLabels[value as PriorityType],
}));

const STATUS_OPTIONS: InlineEditableSelectOption[] = Object.values(TestCaseStatus).map((value) => ({
  value,
  label: TestCaseStatusLabels[value as TestCaseStatusType],
  indicatorColor: STATUS_COLORS[value as TestCaseStatusType],
}));

const OPTIONS_BY_FIELD: Record<FieldType, InlineEditableSelectOption[]> = {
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
  plain?: boolean;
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
  const handleChange = useCallback(async (option: InlineEditableSelectOption) => {
    try {
      await onUpdate(testCaseId, field, option.value);
      onSuccess?.();
    } catch (error) {
      console.error('Не удалось обновить поле:', error);
      throw error;
    }
  }, [field, onSuccess, onUpdate, testCaseId]);

  const renderValue = useCallback((currentValue: string) => {
    const auxiliaryPillClassName = `${tableStyles.statusBadge} ${hidePillBorder ? tableStyles.borderlessPill : ''}`;

    if (field === 'status') {
      return <StatusBadge status={currentValue as TestCaseStatusType} type="status" className={tableStyles.statusBadge} />;
    }

    if (plain) {
      const label = field === 'type'
        ? (TestTypeLabels[currentValue as TestCaseTypeType] || currentValue)
        : (PriorityLabels[currentValue as PriorityType] || currentValue);

      return <span className={tableStyles.tableText}>{label}</span>;
    }

    if (field === 'type') {
      return <StatusBadge status={currentValue as TestCaseTypeType} type="type" className={auxiliaryPillClassName} />;
    }

    return <StatusBadge status={currentValue as PriorityType} type="priority" className={auxiliaryPillClassName} />;
  }, [field, hidePillBorder, plain]);

  const isPillField = field === 'status' || (!plain && (field === 'type' || field === 'priority'));

  return (
    <InlineEditableSelect
      value={value}
      options={OPTIONS_BY_FIELD[field]}
      onChange={handleChange}
      renderValue={renderValue}
      disabled={disabled}
      isPill={isPillField}
      buttonHeight={plain ? 'auto' : undefined}
    />
  );
};

export default InlineEditableField;
