import type { AuditPrincipal, AuditTarget } from '../api/auditApiTypes';

export const CATEGORY_LABELS: Record<string, string> = {
  SECURITY_ACCESS: 'Безопасность',
  CONTROL_PLANE: 'Управление',
  USER_ACTIVITY: 'Пользователи',
  AGENT_LIFECYCLE: 'Агенты',
  SYSTEM_OPERATION: 'Система',
  INTEGRATION: 'Интеграции',
};

export const OUTCOME_LABELS: Record<string, string> = {
  SUCCESS: 'Успех',
  DENIED: 'Отказано',
  FAILURE: 'Ошибка',
  CANCELLED: 'Отменено',
  TIMEOUT: 'Тайм-аут',
  PARTIAL: 'Частично',
  UNKNOWN: 'Неизвестно',
};

export const SEVERITY_LABELS: Record<string, string> = {
  INFO: 'Информация',
  WARNING: 'Предупреждение',
  ERROR: 'Ошибка',
  CRITICAL: 'Критично',
};

export const ACTOR_TYPE_LABELS: Record<string, string> = {
  HUMAN: 'Пользователь',
  AGENT: 'Агент',
  SERVICE: 'Сервис',
  SYSTEM: 'Система',
  INTEGRATION: 'Интеграция',
  API_KEY: 'API-ключ',
  RECOVERY: 'Восстановление',
};

export const EVENT_TYPE_LABELS: Record<string, string> = {
  'auth.login.succeeded': 'Вход выполнен',
  'auth.login.failed': 'Неудачная попытка входа',
  'auth.login.throttled': 'Вход ограничен',
  'auth.reauthentication.succeeded': 'Повторная аутентификация выполнена',
  'auth.logout.completed': 'Выход выполнен',
  'authorization.request.denied': 'Запрос доступа отклонён',
  'access.bootstrap.completed': 'Начальная настройка доступа завершена',
  'access.user.created': 'Пользователь создан',
  'access.user.profile_updated': 'Профиль пользователя изменён',
  'access.user.status_changed': 'Статус пользователя изменён',
  'access.user.permissions_replaced': 'Права пользователя заменены',
  'access.user.temporary_password_reset': 'Временный пароль сброшен',
  'access.user.password_changed': 'Пароль пользователя изменён',
  'access.user.sessions_revoked': 'Сессии пользователя отозваны',
  'access.role.permissions_replaced': 'Права роли заменены',
  'access.recovery.completed': 'Восстановление доступа завершено',
  'agent.run.requested': 'Запуск агента запрошен',
  'agent.run.started': 'Запуск агента начат',
  'agent.run.completed': 'Запуск агента завершён',
  'agent.run.failed': 'Запуск агента завершился ошибкой',
  'agent.run.cancelled': 'Запуск агента отменён',
  'agent.run.timed_out': 'Истекло время запуска агента',
  'agent.delegation.started': 'Делегирование начато',
  'agent.delegation.completed': 'Делегирование завершено',
  'agent.delegation.failed': 'Делегирование завершилось ошибкой',
  'agent.approval.requested': 'Запрошено подтверждение',
  'agent.approval.approved': 'Действие подтверждено',
  'agent.approval.rejected': 'Действие отклонено',
  'agent.side_effect.completed': 'Внешнее действие выполнено',
  'agent.side_effect.failed': 'Внешнее действие завершилось ошибкой',
  'assistant.turn.failed': 'Сообщение ассистента завершилось ошибкой',
  'system.settings.updated': 'Системные настройки изменены',
  'system.scheduler.job_started': 'Задание расписания начато',
  'system.scheduler.job_completed': 'Задание расписания завершено',
  'system.scheduler.job_failed': 'Задание расписания завершилось ошибкой',
  'integration.configuration.updated': 'Настройка интеграции изменена',
  'integration.delivery.completed': 'Доставка интеграции завершена',
  'integration.delivery.failed': 'Доставка интеграции завершилась ошибкой',
  'audit.export.requested': 'Экспорт аудита запрошен',
  'audit.export.completed': 'Экспорт аудита завершён',
  'audit.export.failed': 'Экспорт аудита завершился ошибкой',
  'audit.export.downloaded': 'Экспорт аудита скачан',
  'audit.retention.completed': 'Очистка аудита завершена',
  'audit.event.sensitive_viewed': 'Просмотрены чувствительные данные аудита',
};

export const eventTypeLabel = (eventType: string): string => EVENT_TYPE_LABELS[eventType] || eventType;

export const principalLabel = (principal?: AuditPrincipal | null): string => {
  if (!principal) return '—';
  return principal.displaySnapshot?.trim() || principal.id || ACTOR_TYPE_LABELS[principal.type] || principal.type;
};

export const targetLabel = (target?: AuditTarget | null): string => {
  if (!target) return '—';
  return target.displaySnapshot?.trim() || target.id || target.type;
};

export const shortId = (value?: string | null): string => {
  if (!value) return '—';
  return value.length <= 18 ? value : `${value.slice(0, 9)}…${value.slice(-6)}`;
};

export const formatLocalTime = (value: string): string => {
  const parsed = new Date(value);
  if (Number.isNaN(parsed.getTime())) return value;
  return new Intl.DateTimeFormat('ru-RU', {
    year: 'numeric', month: '2-digit', day: '2-digit',
    hour: '2-digit', minute: '2-digit', second: '2-digit',
  }).format(parsed);
};

export const formatUtcTime = (value: string): string => {
  const parsed = new Date(value);
  return Number.isNaN(parsed.getTime()) ? value : parsed.toISOString();
};
