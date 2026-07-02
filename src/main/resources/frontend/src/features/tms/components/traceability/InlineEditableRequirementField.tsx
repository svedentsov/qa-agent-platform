import React, { useCallback } from 'react';
import { InlineEditableSelect, InlineEditableSelectOption } from '../../../../components/table';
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
import tableStyles from '../../../../components/table/styles/Table.module.css';

type FieldType = 'type' | 'priority' | 'status';

const TYPE_OPTIONS: InlineEditableSelectOption[] = (
  ['FUNCTIONAL', 'NON_FUNCTIONAL', 'BUSINESS_RULE', 'CONSTRAINT', 'SECURITY', 'PERFORMANCE', 'USABILITY'] as RequirementType[]
).map((value) => ({
  value,
  label: getRequirementTypeLabel(value),
}));

const PRIORITY_OPTIONS: InlineEditableSelectOption[] = (
  ['CRITICAL', 'HIGH', 'MEDIUM', 'LOW', 'OPTIONAL'] as RequirementPriority[]
).map((value) => ({
  value,
  label: getRequirementPriorityLabel(value),
}));

const STATUS_OPTIONS: InlineEditableSelectOption[] = (
  RequirementWorkflowStatuses as readonly RequirementStatus[]
).map((value) => ({
  value,
  label: getRequirementStatusLabel(value),
}));

const OPTIONS_BY_FIELD: Record<FieldType, InlineEditableSelectOption[]> = {
  type: TYPE_OPTIONS,
  priority: PRIORITY_OPTIONS,
  status: STATUS_OPTIONS,
};

interface InlineEditableRequirementFieldProps {
  requirementId: string;
  field: FieldType;
  value: string;
  onUpdate: (requirementId: string, field: FieldType, value: string) => Promise<void>;
  plain?: boolean;
}

export const InlineEditableRequirementField: React.FC<InlineEditableRequirementFieldProps> = ({
  requirementId,
  field,
  value,
  onUpdate,
  plain = false,
}) => {
  const handleChange = useCallback(async (option: InlineEditableSelectOption) => {
    try {
      await onUpdate(requirementId, field, option.value);
    } catch (error) {
      console.error('Не удалось обновить поле требования:', error);
      throw error;
    }
  }, [field, onUpdate, requirementId]);

  const renderValue = useCallback((currentValue: string) => {
    if (field === 'status') {
      return <RequirementStatusBadge status={currentValue as RequirementStatus} size="small" className={tableStyles.statusBadge} />;
    }

    if (field === 'type') {
      if (plain) {
        return (
          <span className={tableStyles.tableText}>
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
        <span className={tableStyles.tableText}>
          {getRequirementPriorityLabel(currentValue as RequirementPriority)}
        </span>
      );
    }

    return (
      <span className={`${tableStyles.priorityBadge} ${traceabilityStyles.priorityBadge} ${traceabilityStyles[(currentValue || 'MEDIUM').toLowerCase()]}`}>
        {getRequirementPriorityLabel(currentValue as RequirementPriority)}
      </span>
    );
  }, [field, plain]);

  const isPillField = field === 'status' || (!plain && (field === 'type' || field === 'priority'));

  return (
    <InlineEditableSelect
      value={value}
      options={OPTIONS_BY_FIELD[field]}
      onChange={handleChange}
      renderValue={renderValue}
      isPill={isPillField}
      buttonHeight={plain ? 'auto' : undefined}
    />
  );
};
