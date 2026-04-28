import React from 'react';
import styles from '../../styles/AgentOpsGovernance.module.css';

interface StatusPillProps {
  value: string;
}

const STATUS_LABELS: Record<string, string> = {
  active: 'Активно',
  completed: 'Завершен',
  open: 'Открыто',
  pass: 'Пройдено',
  passed: 'Пройдено',
  published: 'Опубликовано',
  draft: 'Черновик',
  warn: 'Предупреждение',
  warning: 'Предупреждение',
  update: 'Обновление',
  fail: 'Провалено',
  failed: 'Провалено',
  critical: 'Критично',
  blocked: 'Заблокировано',
  stale: 'Устарело',
  high: 'Высокий',
  medium: 'Средний',
  low: 'Низкий',
  recommended: 'Рекомендуемый',
  done: 'Готово',
  dismissed: 'Отклонено',
  in_progress: 'В работе',
  invalid: 'Невалидно',
  no_data: 'Нет данных',
  unknown: 'Неизвестно',
  system: 'Система',
  frontend: 'Клиентская часть',
};

const getToneClass = (value: string): string => {
  const normalized = value.toLowerCase();
  if (normalized.includes('active') || normalized.includes('open') || normalized.includes('pass') || normalized.includes('published') || normalized.includes('completed')) {
    return styles.statusSuccess;
  }
  if (normalized.includes('draft') || normalized.includes('warn') || normalized.includes('update')) {
    return styles.statusWarning;
  }
  if (normalized.includes('fail') || normalized.includes('critical') || normalized.includes('blocked') || normalized.includes('stale')) {
    return styles.statusDanger;
  }
  return styles.statusNeutral;
};

const formatStatusLabel = (value: string): string => STATUS_LABELS[value.toLowerCase()] ?? value;

export const StatusPill: React.FC<StatusPillProps> = ({ value }) => (
  <span className={`${styles.statusPill} ${getToneClass(value)}`}>{formatStatusLabel(value)}</span>
);
