import React from 'react';
import { Badge } from '../../../components/elements/Badge';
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

// Shadcn-совместимые цвета для статуса (прозрачные для читаемости черного текста)
const STATUS_COLORS: Record<TestCaseStatusType, string> = {
  [TestCaseStatus.DRAFT]: 'hsl(220, 9%, 85%)',           // gray-300 (прозрачный)
  [TestCaseStatus.DETAILING]: 'hsl(221, 83%, 90%)',      // blue-200 (прозрачный)
  [TestCaseStatus.EDITING]: 'hsl(25, 95%, 88%)',         // orange-200 (прозрачный)
  [TestCaseStatus.PENDING_APPROVAL]: 'hsl(38, 92%, 88%)', // amber-200 (прозрачный)
  [TestCaseStatus.APPROVED]: 'hsl(142, 71%, 88%)',       // green-200 (прозрачный)
  [TestCaseStatus.ACTIVE]: 'hsl(142, 71%, 88%)',         // green-200 (без бирюзового)
  [TestCaseStatus.ARCHIVED]: 'hsl(220, 9%, 80%)',        // gray-300 (прозрачный)
};

// Цвета для типа теста
const TYPE_COLORS: Record<TestCaseTypeType, string> = {
  [TestCaseType.POSITIVE]: 'hsl(142, 71%, 88%)',    // green-200 (прозрачный)
  [TestCaseType.NEGATIVE]: 'hsl(0, 84%, 88%)',      // red-200 (прозрачный)
  [TestCaseType.EDGE_CASE]: 'hsl(38, 92%, 88%)',    // amber-200 (прозрачный)
};

// Цвета для приоритета
const PRIORITY_COLORS: Record<PriorityType, string> = {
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
    case 'status':
      return STATUS_COLORS[status as TestCaseStatusType];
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
  const color = getColor(status, type);
  
  // Если plain=true или цвет не найден, отображаем простой текст
  if (plain || !color) {
    return (
      <span className={`${tableStyles.tableText} ${className}`}>
        {getLabel(status, type)}
      </span>
    );
  }
  
  return (
    <Badge color={color} size="sm" className={className}>
      {getLabel(status, type)}
    </Badge>
  );
};
