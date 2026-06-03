const REQUIREMENT_TYPE_LABELS: Record<string, string> = {
  FUNCTIONAL: 'Функциональное',
  NON_FUNCTIONAL: 'Нефункциональное',
  BUSINESS_RULE: 'Бизнес-правило',
  CONSTRAINT: 'Ограничение',
  SECURITY: 'Безопасность',
  PERFORMANCE: 'Производительность',
  USABILITY: 'Юзабилити',
  AVAILABILITY: 'Доступность',
  UNSPECIFIED: 'Без типа',
};

const REQUIREMENT_PRIORITY_LABELS: Record<string, string> = {
  CRITICAL: 'Критический',
  HIGH: 'Высокий',
  MEDIUM: 'Средний',
  LOW: 'Низкий',
  OPTIONAL: 'Опциональный',
  UNSPECIFIED: 'Без приоритета',
};

export const getRequirementTypeLabel = (type?: string | null): string => {
  if (!type) {
    return REQUIREMENT_TYPE_LABELS.UNSPECIFIED;
  }
  return REQUIREMENT_TYPE_LABELS[type] ?? type;
};

export const getRequirementPriorityLabel = (priority?: string | null): string => {
  if (!priority) {
    return REQUIREMENT_PRIORITY_LABELS.UNSPECIFIED;
  }
  return REQUIREMENT_PRIORITY_LABELS[priority] ?? priority;
};

export const getClassificationConfidenceLabel = (confidence?: number | null): string | null => {
  if (confidence === null || confidence === undefined) {
    return null;
  }
  return `${Math.round(confidence * 100)}%`;
};
