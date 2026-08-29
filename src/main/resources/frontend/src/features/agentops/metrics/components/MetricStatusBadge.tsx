import type { ReactElement } from 'react';
import {
  CheckCircle2,
  CircleAlert,
  CircleHelp,
  Clock,
  TriangleAlert,
  XCircle,
} from 'lucide-react';
import { Badge, type BadgeVariant } from '../../../../components';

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

const resolveTone = (status?: string | null): BadgeVariant => {
  const normalized = normalizeMetricStatus(status);
  if (/pass|success|accept|allow|enable|publish|complete|valid|active|low/.test(normalized)) return 'success';
  if (/warn|conditional|draft|update|confidence|skip|medium|watch|progress/.test(normalized)) return 'warning';
  if (/fail|error|reject|critical|block|disable|invalid|high/.test(normalized)) return 'danger';
  if (/stale/.test(normalized)) return 'warning';
  if (/no_data|not_calculated|insufficient|unknown|none/.test(normalized)) return 'neutral';
  return 'info';
};

const resolveIcon = (status?: string | null): ReactElement => {
  const tone = resolveTone(status);
  const normalized = normalizeMetricStatus(status);
  if (normalized.includes('stale')) return <Clock size={14} />;
  if (normalized.includes('no_data') || normalized.includes('not_calculated') || normalized.includes('unknown')) {
    return <CircleHelp size={14} />;
  }
  if (tone === 'success') return <CheckCircle2 size={14} />;
  if (tone === 'warning') return <TriangleAlert size={14} />;
  if (tone === 'danger' && normalized.includes('error')) return <CircleAlert size={14} />;
  if (tone === 'danger') return <XCircle size={14} />;
  return <CircleHelp size={14} />;
};

export const MetricStatusBadge = ({ status, label, showRawStatusInTitle = true }: MetricStatusBadgeProps) => {
  const raw = (status ?? '').trim();
  return (
    <Badge
      variant={resolveTone(status)}
      title={showRawStatusInTitle && raw ? `Статус: ${raw}` : undefined}
    >
      {resolveIcon(status)}
      <span>{label ?? metricStatusLabel(status)}</span>
    </Badge>
  );
};
