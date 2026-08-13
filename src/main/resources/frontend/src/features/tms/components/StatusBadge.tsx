import React from 'react';
import { Badge } from '../../../components/elements/Badge';
import {
  TableStatusBadge,
  type TableStatusTone,
} from '../../../components/table';
import tableStyles from '../../../components/table/styles/Table.module.css';
import {
  TestCaseStatusLabels,
  TestCaseStatus,
  TestTypeLabels,
  PriorityLabels,
  TestCaseStatusType,
  TestCaseTypeType,
  PriorityType,
  TestCaseType,
  Priority
} from '../types';

type BadgeType = 'status' | 'type' | 'priority';

interface StatusBadgeProps {
  status: string;
  type?: BadgeType;
  className?: string;
  plain?: boolean; // Если true, отображает просто текст без цветного выделения
}

// ============================================
// COLORS - Shadcn UI inspired palette
// Цвета для статуса, типа и приоритета тест-кейса
// ============================================

const STATUS_TONES: Record<TestCaseStatusType, TableStatusTone> = {
  [TestCaseStatus.DRAFT]: 'neutral',
  [TestCaseStatus.DETAILING]: 'info',
  [TestCaseStatus.EDITING]: 'accent',
  [TestCaseStatus.PENDING_APPROVAL]: 'warning',
  [TestCaseStatus.APPROVED]: 'success',
  [TestCaseStatus.ACTIVE]: 'success',
  [TestCaseStatus.ARCHIVED]: 'neutral-strong',
};

// Цвета для типа теста
const TYPE_COLORS: Record<TestCaseTypeType, string> = {
  [TestCaseType.POSITIVE]: 'hsl(142, 71%, 88%)',    // green-200 (прозрачный)
  [TestCaseType.NEGATIVE]: 'hsl(0, 84%, 88%)',      // red-200 (прозрачный)
  [TestCaseType.EDGE_CASE]: 'hsl(38, 92%, 88%)',    // amber-200 (прозрачный)
  [TestCaseType.SECURITY]: 'hsl(0, 84%, 88%)',
  [TestCaseType.PERFORMANCE]: 'hsl(199, 89%, 88%)',
  [TestCaseType.USABILITY]: 'hsl(262, 83%, 90%)',
  [TestCaseType.COMPATIBILITY]: 'hsl(217, 91%, 90%)',
  [TestCaseType.REGRESSION]: 'hsl(25, 95%, 88%)',
  [TestCaseType.SMOKE]: 'hsl(220, 9%, 85%)',
  [TestCaseType.E2E]: 'hsl(188, 86%, 88%)',
  [TestCaseType.API]: 'hsl(221, 83%, 90%)',
  [TestCaseType.UI]: 'hsl(316, 70%, 90%)',
  [TestCaseType.UNIT]: 'hsl(142, 71%, 88%)',
  [TestCaseType.INTEGRATION]: 'hsl(38, 92%, 88%)',
};

// Цвета для приоритета
const PRIORITY_COLORS: Record<PriorityType, string> = {
  [Priority.CRITICAL]: 'hsl(0, 84%, 82%)',
  [Priority.HIGH]: 'hsl(0, 84%, 88%)',       // red-200 (прозрачный)
  [Priority.MEDIUM]: 'hsl(38, 92%, 88%)',    // amber-200 (прозрачный)
  [Priority.LOW]: 'hsl(142, 71%, 88%)',      // green-200 (прозрачный)
};

// ============================================
// LABELS
// ============================================

const getLabel = (status: string, badgeType: BadgeType): string => {
  switch (badgeType) {
    case 'type':
      return TestTypeLabels[status as TestCaseTypeType] || status;
    case 'priority':
      return PriorityLabels[status as PriorityType] || status;
    default:
      return TestCaseStatusLabels[status as TestCaseStatusType] || status;
  }
};

// ============================================
// COLOR RESOLVER
// Цвета применяются для статуса, типа и приоритета
// ============================================

const getColor = (status: string, badgeType: BadgeType): string | undefined => {
  switch (badgeType) {
    case 'type':
      return TYPE_COLORS[status as TestCaseTypeType];
    case 'priority':
      return PRIORITY_COLORS[status as PriorityType];
    default:
      return undefined;
  }
};

// ============================================
// MOLECULE: StatusBadge
// Специализированный бейдж для TMS статусов, типов и приоритетов
// ============================================

export const StatusBadge: React.FC<StatusBadgeProps> = ({ status, type = 'status', plain = false, className = '' }) => {
  const label = getLabel(status, type);

  if (plain) {
    return (
      <span className={`${tableStyles.tableText} ${className}`.trim()}>
        {label}
      </span>
    );
  }

  if (type === 'status') {
    const tone = STATUS_TONES[status as TestCaseStatusType];
    if (!tone) {
      return (
        <span className={`${tableStyles.tableText} ${className}`.trim()}>
          {label}
        </span>
      );
    }

    return (
      <TableStatusBadge tone={tone} className={className}>
        {label}
      </TableStatusBadge>
    );
  }

  const color = getColor(status, type);
  if (!color) {
    return (
      <span className={`${tableStyles.tableText} ${className}`.trim()}>
        {label}
      </span>
    );
  }

  return (
    <Badge color={color} size="sm" className={className}>
      {label}
    </Badge>
  );
};
