import React from 'react';
import {
  TestCaseStatusLabels,
  TestCaseStatusColors,
  TestTypeLabels,
  PriorityLabels,
  TestCaseStatusType,
  TestCaseTypeType,
  PriorityType
} from '../types';

type BadgeType = 'status' | 'type' | 'priority';

interface StatusBadgeProps {
  status: string;
  type?: BadgeType;
}

const getLabel = (status: string, type: BadgeType): string => {
  switch (type) {
    case 'type':
      return TestTypeLabels[status as TestCaseTypeType] || status;
    case 'priority':
      return PriorityLabels[status as PriorityType] || status;
    default:
      return TestCaseStatusLabels[status as TestCaseStatusType] || status;
  }
};

export const StatusBadge: React.FC<StatusBadgeProps> = ({ status, type = 'status' }) => {
  return (
    <span
      style={{
        display: 'inline-flex',
        alignItems: 'center',
      }}
    >
      {getLabel(status, type)}
    </span>
  );
};
