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

const getColor = (status: string, type: BadgeType): string => {
  if (type === 'status') {
    return TestCaseStatusColors[status as TestCaseStatusType] || '#6c757d';
  }
  if (type === 'priority') {
    switch (status) {
      case 'HIGH':
        return '#dc3545';
      case 'MEDIUM':
        return '#ffc107';
      case 'LOW':
        return '#28a745';
      default:
        return '#6c757d';
    }
  }
  return '#6c757d';
};

export const StatusBadge: React.FC<StatusBadgeProps> = ({ status, type = 'status' }) => {
  const color = getColor(status, type);
  const backgroundColor = `${color}20`; // 20% opacity
  const borderColor = `${color}40`; // 40% opacity

  return (
    <span
      style={{
        display: 'inline-flex',
        alignItems: 'center',
        padding: '4px 12px',
        borderRadius: '12px',
        fontSize: '12px',
        fontWeight: 500,
        color: color,
        backgroundColor: backgroundColor,
        border: `1px solid ${borderColor}`,
      }}
    >
      {getLabel(status, type)}
    </span>
  );
};
