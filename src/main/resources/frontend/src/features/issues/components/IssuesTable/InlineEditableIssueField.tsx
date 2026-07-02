import React, { useCallback } from 'react';
import { InlineEditableSelect, InlineEditableSelectOption } from '../../../../components/table';
import { IssuePriority, IssueStatus, IssueType } from '../../types';
import { StatusBadge } from '../StatusBadge';
import tableStyles from '../../../../components/table/styles/Table.module.css';

type FieldType = 'type' | 'priority' | 'status';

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

const TYPE_OPTIONS: InlineEditableSelectOption[] = Object.values(IssueType).map((value) => ({
  value,
  label: TYPE_LABELS[value] || value,
}));

const PRIORITY_OPTIONS: InlineEditableSelectOption[] = Object.values(IssuePriority).map((value) => ({
  value,
  label: PRIORITY_LABELS[value] || value,
}));

const STATUS_OPTIONS: InlineEditableSelectOption[] = Object.values(IssueStatus).map((value) => ({
  value,
  label: STATUS_LABELS[value] || value,
}));

const OPTIONS_BY_FIELD: Record<FieldType, InlineEditableSelectOption[]> = {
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
  const handleChange = useCallback(async (option: InlineEditableSelectOption) => {
    try {
      await onUpdate(issueId, field, option.value);
    } catch (error) {
      console.error('Не удалось обновить поле задачи:', error);
      throw error;
    }
  }, [field, issueId, onUpdate]);

  const renderValue = useCallback((currentValue: string) => {
    if (field === 'status') {
      return <StatusBadge status={currentValue as IssueStatus} size="sm" className={tableStyles.statusBadge} />;
    }

    if (field === 'type') {
      return <span className={tableStyles.tableText}>{TYPE_LABELS[currentValue] || currentValue}</span>;
    }

    return <span className={tableStyles.tableText}>{PRIORITY_LABELS[currentValue] || currentValue}</span>;
  }, [field]);

  const isPillField = field === 'status';

  return (
    <InlineEditableSelect
      value={value}
      options={OPTIONS_BY_FIELD[field]}
      onChange={handleChange}
      renderValue={renderValue}
      disabled={disabled}
      isPill={isPillField}
      buttonHeight={isPillField ? undefined : 'auto'}
    />
  );
};
