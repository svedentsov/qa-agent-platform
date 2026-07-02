import React from 'react';
import {
  Circle,
  CircleCheck,
  CircleX,
  Info,
  TriangleAlert,
} from 'lucide-react';
import type { RuntimeDiagnosticsChart } from '../types';
import styles from '../AIAgentTestingRuntimeDiagnosticsPage.module.css';

export const toneClass = (tone?: string | null): string => {
  const normalized = (tone || '').toLowerCase();
  if (['success', 'pass', 'ok'].includes(normalized)) return styles.toneSuccess;
  if (['warning', 'warn'].includes(normalized)) return styles.toneWarning;
  if (['danger', 'error', 'fail'].includes(normalized)) return styles.toneDanger;
  if (['info', 'running'].includes(normalized)) return styles.toneInfo;
  return styles.toneNeutral;
};

export const statusIcon = (tone?: string | null): React.ReactNode => {
  const normalized = (tone || '').toLowerCase();
  if (normalized === 'success') return <CircleCheck size={18} />;
  if (normalized === 'warning') return <TriangleAlert size={18} />;
  if (normalized === 'danger') return <CircleX size={18} />;
  if (normalized === 'info') return <Info size={18} />;
  return <Circle size={18} />;
};

export const formatDate = (value?: string | null): string => {
  if (!value) return 'н/д';
  const date = new Date(value);
  if (Number.isNaN(date.getTime())) return 'н/д';
  return new Intl.DateTimeFormat('ru-RU', {
    day: '2-digit',
    month: '2-digit',
    hour: '2-digit',
    minute: '2-digit',
    second: '2-digit',
  }).format(date);
};

export const compact = (value?: string | null): string => {
  if (!value) return 'н/д';
  return value.length > 18 ? `${value.slice(0, 8)}...${value.slice(-4)}` : value;
};

export const numberValue = (value?: number | null): number => (
  typeof value === 'number' && Number.isFinite(value) ? value : 0
);

export const maxChartValue = (chart: RuntimeDiagnosticsChart): number => (
  Math.max(1, ...chart.points.map((point) => numberValue(point.value)))
);

export const jsonPreview = (value: unknown): string => {
  if (!value || typeof value !== 'object' || Object.keys(value as Record<string, unknown>).length === 0) {
    return 'Данные события не включены в текущий ответ. Включите расширенные детали в запросе, если нужен сырой контекст.';
  }
  try {
    return JSON.stringify(value, null, 2);
  } catch {
    return String(value);
  }
};
