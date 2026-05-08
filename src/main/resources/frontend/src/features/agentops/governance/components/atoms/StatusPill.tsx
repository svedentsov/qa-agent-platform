import React from 'react';
import styles from '../../styles/AgentOpsGovernance.module.css';

interface StatusPillProps {
  value: string;
}

const STATUS_LABELS: Record<string, string> = {
  active: 'Активно',
  accept: 'Принято',
  accepted: 'Принято',
  completed: 'Завершен',
  open: 'Открыто',
  success: 'Успешно',
  successful: 'Успешно',
  pass: 'Пройдено',
  passed: 'Пройдено',
  published: 'Опубликовано',
  draft: 'Черновик',
  warn: 'Предупреждение',
  warning: 'Предупреждение',
  update: 'Обновление',
  fail: 'Провалено',
  failed: 'Провалено',
  failure: 'Ошибка',
  error: 'Ошибка',
  reject: 'Отклонено',
  rejected: 'Отклонено',
  critical: 'Критично',
  blocked: 'Заблокировано',
  stale: 'Устарело',
  high: 'Высокий',
  medium: 'Средний',
  low: 'Низкий',
  none: 'Норма',
  normal: 'Норма',
  watching: 'Под наблюдением',
  resolved: 'Закрыто',
  insufficient_data: 'Мало данных',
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
  if (normalized.includes('active') || normalized.includes('open') || normalized.includes('pass') || normalized.includes('success') || normalized.includes('accept') || normalized.includes('published') || normalized.includes('completed')) {
    return styles.statusSuccess;
  }
  if (normalized.includes('draft') || normalized.includes('warn') || normalized.includes('update')) {
    return styles.statusWarning;
  }
  if (normalized.includes('fail') || normalized.includes('error') || normalized.includes('reject') || normalized.includes('critical') || normalized.includes('blocked') || normalized.includes('stale')) {
    return styles.statusDanger;
  }
  return styles.statusNeutral;
};

const formatStatusLabel = (value: string): string => STATUS_LABELS[value.toLowerCase()] ?? value;

export const StatusPill: React.FC<StatusPillProps> = ({ value }) => (
  <span className={`${styles.statusPill} ${getToneClass(value)}`}>{formatStatusLabel(value)}</span>
);
