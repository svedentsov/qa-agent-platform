import React from 'react';
import styles from '../../styles/AgentOpsGovernance.module.css';

interface ScoreBadgeProps {
  value: string;
}

const SCORE_LABELS: Record<string, string> = {
  pass: 'Пройдено',
  passed: 'Пройдено',
  accept: 'Принято',
  accepted: 'Принято',
  success: 'Успешно',
  valid: 'Валидно',
  invalid: 'Невалидно',
  published: 'Опубликовано',
  low: 'Низкий',
  warn: 'Предупреждение',
  warning: 'Предупреждение',
  conditional_pass: 'Условно пройдено',
  conditional: 'Условно пройдено',
  draft: 'Черновик',
  medium: 'Средний',
  fail: 'Провалено',
  failed: 'Провалено',
  failure: 'Ошибка',
  error: 'Ошибка',
  reject: 'Отклонено',
  rejected: 'Отклонено',
  blocked: 'Заблокировано',
  critical: 'Критично',
  high: 'Высокий',
  no_data: 'Нет данных',
};

const getToneClass = (value: string): string => {
  const normalized = value.toLowerCase();
  if (normalized.includes('pass') || normalized.includes('accept') || normalized.includes('success') || normalized.includes('valid') || normalized.includes('published') || normalized.includes('low')) {
    return styles.scoreGood;
  }
  if (normalized.includes('warn') || normalized.includes('conditional') || normalized.includes('draft') || normalized.includes('medium')) {
    return styles.scoreWarn;
  }
  if (normalized.includes('fail') || normalized.includes('error') || normalized.includes('reject') || normalized.includes('block') || normalized.includes('critical') || normalized.includes('high')) {
    return styles.scoreDanger;
  }
  return styles.scoreNeutral;
};

const formatScoreLabel = (value: string): string => SCORE_LABELS[value.toLowerCase()] ?? value;

export const ScoreBadge: React.FC<ScoreBadgeProps> = ({ value }) => (
  <span className={`${styles.scoreBadge} ${getToneClass(value)}`}>{formatScoreLabel(value)}</span>
);
