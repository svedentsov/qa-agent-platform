import React from 'react';
import styles from '../../styles/ObservabilityDashboard.module.css';

interface StatusPillProps {
  value: string;
}

const STATUS_LABELS: Record<string, string> = {
  success: 'Успешно',
  succeeded: 'Успешно',
  accept: 'Принято',
  accepted: 'Принято',
  ok: 'ОК',
  partial: 'Частично',
  warning: 'Предупреждение',
  warn: 'Предупреждение',
  fail: 'Провалено',
  failed: 'Провалено',
  failure: 'Ошибка',
  error: 'Ошибка',
  reject: 'Отклонено',
  rejected: 'Отклонено',
  pass: 'Пройдено',
  blocked: 'Заблокировано',
};

const getToneClass = (value: string): string => {
  const normalized = value.toLowerCase();
  if (normalized.includes('success') || normalized.includes('accept') || normalized.includes('ok')) {
    return styles.statusSuccess;
  }
  if (normalized.includes('partial') || normalized.includes('warning') || normalized.includes('warn')) {
    return styles.statusWarning;
  }
  if (normalized.includes('fail') || normalized.includes('error') || normalized.includes('reject')) {
    return styles.statusDanger;
  }
  return styles.statusNeutral;
};

const formatStatusLabel = (value: string): string => STATUS_LABELS[value.toLowerCase()] ?? value;

export const StatusPill: React.FC<StatusPillProps> = ({ value }) => {
  return <span className={`${styles.statusPill} ${getToneClass(value)}`}>{formatStatusLabel(value)}</span>;
};
