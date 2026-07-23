import type { ReactElement } from 'react';
import {
  CheckmarkCircle16Regular,
  Clock16Regular,
  DismissCircle16Regular,
  ErrorCircle16Regular,
  QuestionCircle16Regular,
  Warning16Regular,
} from '@fluentui/react-icons';
import { AppStatusBadge, type AppStatusTone } from '../../../../components/fluent/AppStatusBadge';

interface MetricStatusBadgeProps {
  status?: string | null;
  label?: string;
  showRawStatusInTitle?: boolean;
}

const STATUS_LABELS: Record<string, string> = {
  active: 'Активно',
  accept: 'Принято',
  accepted: 'Принято',
  allowed: 'Разрешено',
  completed: 'Завершено',
  confidence_reduced: 'Уверенность снижена',
  open: 'Открыто',
  created: 'Создано',
  success: 'Успешно',
  successful: 'Успешно',
  pass: 'Пройдено',
  passed: 'Пройдено',
  published: 'Опубликовано',
  valid: 'Валидно',
  draft: 'Черновик',
  disabled: 'Отключено',
  enabled: 'Включено',
  warn: 'Предупреждение',
  warning: 'Предупреждение',
  conditional: 'Условно пройдено',
  conditional_pass: 'Условно пройдено',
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
  stale_data: 'Устаревшие данные',
  high: 'Высокий',
  medium: 'Средний',
  low: 'Низкий',
  none: 'Норма',
  normal: 'Норма',
  watching: 'Под наблюдением',
  resolved: 'Закрыто',
  insufficient_data: 'Мало данных',
  recommended: 'Рекомендуется',
  done: 'Готово',
  dismissed: 'Отклонено',
  in_progress: 'В работе',
  invalid: 'Невалидно',
  no_data: 'Нет данных',
  not_calculated: 'Не рассчитано',
  unknown: 'Неизвестно',
  system: 'Система',
  frontend: 'Клиентская часть',
};

export const normalizeMetricStatus = (status?: string | null): string => (
  (status ?? '').trim().toLowerCase().replace(/[\s-]+/g, '_')
);

export const metricStatusLabel = (status?: string | null): string => {
  const raw = (status ?? '').trim();
  const normalized = normalizeMetricStatus(raw);
  return normalized ? STATUS_LABELS[normalized] ?? raw : 'Неизвестно';
};

const resolveTone = (status?: string | null): AppStatusTone => {
  const normalized = normalizeMetricStatus(status);
  if (/pass|success|accept|allow|enable|publish|complete|valid|active|low/.test(normalized)) return 'success';
  if (/warn|conditional|draft|update|confidence|skip|medium|watch|progress/.test(normalized)) return 'warning';
  if (/fail|error|reject|critical|block|disable|invalid|high/.test(normalized)) return 'danger';
  if (/stale/.test(normalized)) return 'warning';
  if (/no_data|not_calculated|insufficient|unknown|none/.test(normalized)) return 'neutral';
  return 'informative';
};

const resolveIcon = (status?: string | null): ReactElement => {
  const tone = resolveTone(status);
  const normalized = normalizeMetricStatus(status);
  if (normalized.includes('stale')) return <Clock16Regular />;
  if (normalized.includes('no_data') || normalized.includes('not_calculated') || normalized.includes('unknown')) {
    return <QuestionCircle16Regular />;
  }
  if (tone === 'success') return <CheckmarkCircle16Regular />;
  if (tone === 'warning') return <Warning16Regular />;
  if (tone === 'danger' && normalized.includes('error')) return <ErrorCircle16Regular />;
  if (tone === 'danger') return <DismissCircle16Regular />;
  return <QuestionCircle16Regular />;
};

export const MetricStatusBadge = ({ status, label, showRawStatusInTitle = true }: MetricStatusBadgeProps) => {
  const raw = (status ?? '').trim();
  return (
    <AppStatusBadge
      tone={resolveTone(status)}
      icon={resolveIcon(status)}
      title={showRawStatusInTitle && raw ? `Статус: ${raw}` : undefined}
    >
      {label ?? metricStatusLabel(status)}
    </AppStatusBadge>
  );
};
