import type { AppStatusTone } from '../../../components/fluent';
import { AppStatusBadge } from '../../../components/fluent';

const STATUS_LABELS: Record<string, string> = {
  ACTIVE: 'Активен',
  BLOCKED_BY_SAFETY: 'Заблокировано безопасностью',
  CANCELLED: 'Отменён',
  CANDIDATES_CREATED: 'Кандидаты созданы',
  COMPLETED: 'Завершён',
  DRAFT: 'Черновик',
  ERROR: 'Ошибка',
  FAIL: 'Провален',
  FAILED: 'Ошибка',
  FAILED_FINAL: 'Финальная ошибка',
  FAILED_RETRYABLE: 'Ошибка, можно повторить',
  FAILURE: 'Провален',
  HIGH: 'Высокий риск',
  IN_PROGRESS: 'Выполняется',
  LOW: 'Низкий риск',
  MEDIUM: 'Средний риск',
  NO_OP: 'Без изменений',
  PASS: 'Пройден',
  PASSED: 'Пройден',
  QUEUED: 'В очереди',
  READY: 'Готов',
  RUNNING: 'Выполняется',
  SKIPPED: 'Пропущен',
  SKIPPED_BY_POLICY: 'Пропущено политикой',
  SUCCESS: 'Успешно',
  WARN: 'Требует внимания',
  WARNING: 'Требует внимания',
};

const toneForStatus = (value: string): AppStatusTone => {
  if (['PASS', 'PASSED', 'SUCCESS', 'READY', 'ACTIVE', 'COMPLETED', 'LOW', 'CANDIDATES_CREATED'].includes(value)) {
    return 'success';
  }
  if (['FAIL', 'FAILED', 'FAILURE', 'ERROR', 'FAILED_FINAL', 'HIGH', 'CANCELLED', 'BLOCKED_BY_SAFETY'].includes(value)) {
    return 'danger';
  }
  if (['WARN', 'WARNING', 'MEDIUM', 'RUNNING', 'QUEUED', 'IN_PROGRESS', 'FAILED_RETRYABLE'].includes(value)) {
    return 'warning';
  }
  if (['DRAFT', 'SKIPPED', 'SKIPPED_BY_POLICY', 'NO_OP'].includes(value)) {
    return 'neutral';
  }
  return 'informative';
};

export const runStatusLabel = (status?: string | null): string => {
  const normalized = (status ?? '').trim().toUpperCase();
  if (!normalized) return 'Нет данных';
  return STATUS_LABELS[normalized] ?? status ?? 'Нет данных';
};

export const RunStatusBadge = ({
  status,
  label,
}: {
  status?: string | null;
  label?: string | null;
}) => {
  const normalized = (status ?? '').trim().toUpperCase();
  return (
    <AppStatusBadge tone={toneForStatus(normalized)} title={normalized || undefined}>
      {label || runStatusLabel(status)}
    </AppStatusBadge>
  );
};
