import styles from '../AIAgentTestingRunAnalysis.module.css';
import { aiRiskLabel, aiRunStatusLabel } from './runtimeDisplayLabels';

export type DetailTab = 'response' | 'parsed' | 'prompt' | 'trace';

export const statusTone = (value?: string | null): string => {
  const normalized = (value || '').toUpperCase();
  if (['PASS', 'PASSED', 'SUCCESS', 'COMPLETED', 'LOW'].includes(normalized)) {
    return styles.badgeSuccess;
  }
  if (['WARN', 'WARNING', 'MEDIUM', 'RUNNING', 'QUEUED'].includes(normalized)) {
    return styles.badgeWarning;
  }
  if (['FAIL', 'FAILED', 'FAILURE', 'HIGH', 'CANCELLED'].includes(normalized)) {
    return styles.badgeDanger;
  }
  return '';
};

export const riskLabel = (level?: string | null): string => {
  return aiRiskLabel(level);
};

export const statusLabel = (status?: string | null): string => {
  return aiRunStatusLabel(status);
};

export const isSuccessfulVerdict = (value?: string | null): boolean => {
  const normalized = (value || '').toUpperCase();
  return normalized === 'PASS' || normalized === 'PASSED' || normalized === 'SUCCESS';
};

export const isFailedVerdict = (value?: string | null): boolean => {
  const normalized = (value || '').toUpperCase();
  return normalized === 'FAIL' || normalized === 'FAILED' || normalized === 'FAILURE';
};

export const isCompletedStatus = (value?: string | null): boolean => {
  const normalized = (value || '').toUpperCase();
  return normalized === 'COMPLETED';
};

export const formatDate = (value?: string | null): string => {
  if (!value) return 'нет даты';
  const date = new Date(value);
  if (Number.isNaN(date.getTime())) return 'недавно';
  return new Intl.DateTimeFormat('ru-RU', {
    day: '2-digit',
    month: '2-digit',
    year: 'numeric',
    hour: '2-digit',
    minute: '2-digit',
  }).format(date);
};

export const formatDuration = (ms?: number | null): string => {
  if (ms == null) return 'нет данных';
  if (ms < 1000) return `${ms} мс`;
  return `${(ms / 1000).toFixed(2)}с`;
};

export const formatNumber = (value?: number | null): string => {
  if (value == null || Number.isNaN(value)) return 'нет данных';
  return value.toLocaleString('ru-RU', { maximumFractionDigits: 2 });
};

export const formatCost = (value?: number | null): string => {
  if (value == null || Number.isNaN(value)) return 'нет данных';
  return `$${value.toFixed(4)}`;
};

export const prettyJson = (value: unknown): string => {
  if (value == null) return 'Нет данных';
  if (typeof value === 'string') return value || 'Нет данных';
  try {
    return JSON.stringify(value, null, 2);
  } catch {
    return String(value);
  }
};

export const hasData = (value?: Record<string, unknown> | null): boolean => Boolean(value && Object.keys(value).length > 0);
