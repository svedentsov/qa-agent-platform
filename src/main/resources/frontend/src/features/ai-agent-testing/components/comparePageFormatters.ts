import type { BaselineComparisonRunSide } from '../types';
import styles from '../AIAgentTestingComparePage.module.css';

export const emptyText = 'нет данных';

export const shortId = (value?: string | null): string => {
  if (!value) return '';
  return value.length > 8 ? value.slice(0, 8) : value;
};

export const formatDate = (value?: string | null): string => {
  if (!value) return emptyText;
  const date = new Date(value);
  if (Number.isNaN(date.getTime())) return emptyText;
  return date.toLocaleString('ru-RU', {
    day: '2-digit',
    month: 'short',
    year: 'numeric',
    hour: '2-digit',
    minute: '2-digit',
  });
};

export const formatNumber = (value?: number | null, digits = 2): string => (
  value == null || Number.isNaN(value)
    ? emptyText
    : value.toLocaleString('ru-RU', { maximumFractionDigits: digits })
);

export const formatCost = (value?: number | null): string => (
  value == null || Number.isNaN(value) ? emptyText : `$${value.toFixed(4)}`
);

export const formatLatency = (value?: number | null): string => (
  value == null || Number.isNaN(value) ? emptyText : `${value.toFixed(2)}с`
);

export const verdictLabel = (value?: string | null): string => {
  const normalized = (value || '').toUpperCase();
  if (['PASS', 'PASSED', 'SUCCESS'].includes(normalized)) return 'Пройден';
  if (['WARN', 'WARNING'].includes(normalized)) return 'Требует внимания';
  if (['FAIL', 'FAILED', 'ERROR'].includes(normalized)) return 'Провален';
  if (normalized === 'COMPLETED') return 'Завершен';
  return value || emptyText;
};

export const directionLabel = (value?: string | null): string => {
  if (value === 'improved') return 'улучшение';
  if (value === 'degraded') return 'регрессия';
  return 'без изменений';
};

export const severityClass = (value?: string | null): string => {
  if (value === 'success') return styles.toneSuccess;
  if (value === 'warning') return styles.toneWarning;
  if (value === 'danger') return styles.toneDanger;
  return styles.toneNeutral;
};

export const runStatusClass = (run?: BaselineComparisonRunSide | null): string => {
  const verdict = (run?.verdict || run?.status || '').toUpperCase();
  if (['PASS', 'PASSED', 'SUCCESS', 'COMPLETED'].includes(verdict)) return styles.dotSuccess;
  if (['WARN', 'WARNING'].includes(verdict)) return styles.dotWarning;
  if (['FAIL', 'FAILED', 'ERROR'].includes(verdict)) return styles.dotDanger;
  return styles.dotNeutral;
};

export const truncateMiddle = (value?: string | null): string => {
  if (!value) return emptyText;
  return value.length > 18 ? `${value.slice(0, 8)}...${value.slice(-6)}` : value;
};

export const scoreDisplay = (value?: number | null): string => (
  value == null || Number.isNaN(value) ? '—' : value.toLocaleString('ru-RU', { maximumFractionDigits: 3 })
);
