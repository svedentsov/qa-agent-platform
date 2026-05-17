import React from 'react';
import styles from '../../styles/AgentOpsGovernance.module.css';

interface StatusPillProps {
  value?: string | null;
}

const STATUS_LABELS: Record<string, string> = {
  active: 'Активно',
  accept: 'Принято',
  accepted: 'Принято',
  allowed: 'Разрешено',
  completed: 'Завершен',
  confidence_reduced: 'Уверенность снижена',
  open: 'Открыто',
  created: 'Создано',
  success: 'Успешно',
  successful: 'Успешно',
  pass: 'Пройдено',
  passed: 'Пройдено',
  published: 'Опубликовано',
  draft: 'Черновик',
  disabled: 'Отключено',
  enabled: 'Включено',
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
  skipped: 'Пропущено',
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

const getToneClass = (value?: string | null): string => {
  const normalized = (value ?? '').toLowerCase();
  if (normalized.includes('active') || normalized.includes('open') || normalized.includes('pass') || normalized.includes('success') || normalized.includes('accept') || normalized.includes('allowed') || normalized.includes('enabled') || normalized.includes('published') || normalized.includes('completed')) {
    return styles.statusSuccess;
  }
  if (normalized.includes('draft') || normalized.includes('warn') || normalized.includes('update') || normalized.includes('confidence_reduced') || normalized.includes('skipped')) {
    return styles.statusWarning;
  }
  if (normalized.includes('fail') || normalized.includes('error') || normalized.includes('reject') || normalized.includes('critical') || normalized.includes('blocked') || normalized.includes('disabled') || normalized.includes('stale')) {
    return styles.statusDanger;
  }
  return styles.statusNeutral;
};

const formatStatusLabel = (value?: string | null): string => {
  const raw = (value ?? '').trim();
  const normalized = raw.toLowerCase();
  return normalized ? STATUS_LABELS[normalized] ?? raw : '-';
};

export const StatusPill: React.FC<StatusPillProps> = ({ value }) => (
  <span className={`${styles.statusPill} ${getToneClass(value)}`}>{formatStatusLabel(value)}</span>
);
