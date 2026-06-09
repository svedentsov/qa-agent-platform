import React from 'react';
import {
  RequirementStatus,
  RequirementType,
  RequirementPriority,
  getRequirementTypeLabel,
  getRequirementPriorityLabel,
  getRequirementStatusLabel
} from '../../api/requirementsApi';
import styles from './styles/Traceability.module.css';

interface StatusBadgeProps {
  status: RequirementStatus;
  size?: 'small' | 'medium';
  className?: string;
}

interface TypeBadgeProps {
  type: RequirementType;
  size?: 'small' | 'medium';
}

interface PriorityBadgeProps {
  priority: RequirementPriority;
  size?: 'small' | 'medium';
}

const getStatusColor = (status: RequirementStatus): string => {
  switch (status) {
    case 'NEW': return 'var(--color-warning, #f59e0b)';
    case 'APPROVED': return 'var(--color-success, #10b981)';
    case 'REJECTED': return 'var(--color-danger, #ef4444)';
    default: return 'var(--color-gray-500, #6b7280)';
  }
};

const getTypeColor = (type: RequirementType): string => {
  switch (type) {
    case 'FUNCTIONAL': return 'hsl(221, 83%, 53%)';
    case 'NON_FUNCTIONAL': return 'hsl(262, 83%, 58%)';
    case 'BUSINESS_RULE': return 'hsl(142, 76%, 36%)';
    case 'CONSTRAINT': return 'hsl(25, 95%, 53%)';
    case 'SECURITY': return 'hsl(0, 84%, 60%)';
    case 'PERFORMANCE': return 'hsl(199, 89%, 48%)';
    case 'USABILITY': return 'hsl(330, 81%, 60%)';
    default: return 'var(--color-gray-500, #6b7280)';
  }
};

const getPriorityColor = (priority: RequirementPriority): string => {
  switch (priority) {
    case 'CRITICAL': return 'hsl(0, 84%, 60%)';
    case 'HIGH': return 'hsl(25, 95%, 53%)';
    case 'MEDIUM': return 'hsl(45, 93%, 47%)';
    case 'LOW': return 'hsl(142, 76%, 36%)';
    case 'OPTIONAL': return 'var(--color-gray-400, #9ca3af)';
    default: return 'var(--color-gray-500, #6b7280)';
  }
};

const cx = (...classes: Array<string | undefined>) => classes.filter(Boolean).join(' ');

export const RequirementStatusBadge: React.FC<StatusBadgeProps> = ({ status, size = 'medium', className = '' }) => {
  return (
    <span
      className={cx(styles.badge, styles[size], className)}
      style={{ backgroundColor: getStatusColor(status) }}
    >
      {getRequirementStatusLabel(status)}
    </span>
  );
};

export const RequirementTypeBadge: React.FC<TypeBadgeProps> = ({ type, size = 'medium' }) => {
  return (
    <span
      className={cx(styles.badge, styles[size])}
      style={{ backgroundColor: getTypeColor(type) }}
    >
      {getRequirementTypeLabel(type)}
    </span>
  );
};

export const RequirementPriorityBadge: React.FC<PriorityBadgeProps> = ({ priority, size = 'medium' }) => {
  return (
    <span
      className={cx(styles.badge, styles[size])}
      style={{ backgroundColor: getPriorityColor(priority) }}
    >
      {getRequirementPriorityLabel(priority)}
    </span>
  );
};
