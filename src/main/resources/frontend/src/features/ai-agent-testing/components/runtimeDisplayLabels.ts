import type { AgentRuntimeTaskStatus } from '../../../types';

const normalize = (value?: string | null) => (value || '').toUpperCase();

export const noDataLabel = 'Нет данных';

export function aiRunStatusLabel(status?: string | null): string {
  const normalized = normalize(status);
  if (['PASSED', 'PASS', 'SUCCESS'].includes(normalized)) return 'Пройден';
  if (['FAILED', 'FAIL', 'FAILURE', 'CANCELLED'].includes(normalized)) return 'Провален';
  if (['RUNNING', 'QUEUED', 'IN_PROGRESS'].includes(normalized)) return 'В работе';
  if (normalized === 'READY') return 'Готов';
  if (normalized === 'COMPLETED') return 'Завершен';
  if (['WARN', 'WARNING'].includes(normalized)) return 'Внимание';
  return status || noDataLabel;
}

export function aiRiskLabel(level?: string | null): string {
  const normalized = normalize(level);
  if (normalized === 'LOW') return 'Низкий';
  if (normalized === 'MEDIUM') return 'Средний';
  if (normalized === 'HIGH') return 'Высокий';
  return level || noDataLabel;
}

export function agentRuntimeTaskStatusLabel(status: AgentRuntimeTaskStatus | string): string {
  switch (status) {
    case 'QUEUED':
      return 'В очереди';
    case 'CLAIMED':
      return 'Зарезервирована';
    case 'RUNNING':
      return 'Выполняется';
    case 'SUCCEEDED':
      return 'Успешно';
    case 'FAILED':
      return 'Ошибка';
    case 'BLOCKED':
      return 'Заблокирована';
    case 'CANCELLED':
      return 'Отменена';
    case 'REJECTED':
      return 'Отклонена';
    default:
      return status || 'Неизвестно';
  }
}

export function agentRuntimeTaskActionLabel(action: 'heartbeat' | 'running' | 'complete' | 'fail'): string {
  switch (action) {
    case 'heartbeat':
      return 'пульс';
    case 'running':
      return 'отметка выполнения';
    case 'complete':
      return 'завершение';
    case 'fail':
      return 'ошибка';
  }
}

export function agentRuntimeLinkLabel(name: string): string {
  switch (name) {
    case 'parentExecutionId':
      return 'Родитель';
    case 'childExecutionId':
      return 'Дочерний запуск';
    case 'handleId':
      return 'Запуск';
    default:
      return name;
  }
}

export function agentRuntimeTrajectoryStatusLabel(status?: string | null): string {
  switch (status) {
    case 'COMPLETED':
      return 'Завершена';
    case 'FALLBACK':
      return 'Резервный сценарий';
    case 'PENDING_APPROVAL':
      return 'Ожидает подтверждения';
    case 'RECOVERABLE_FAILURE':
      return 'Восстанавливаемая ошибка';
    case 'FAILED':
      return 'Ошибка';
    case 'RUNNING':
      return 'Выполняется';
    default:
      return status || '-';
  }
}

export function agentRuntimeInteractionModeLabel(mode?: string | null): string {
  switch (mode) {
    case 'AGENT':
      return 'Агентский режим';
    case 'CHAT':
      return 'Чат';
    case 'RAG':
      return 'База знаний';
    default:
      return mode || noDataLabel;
  }
}

export function agentRuntimeEvidenceStatusLabel(status?: string | null): string {
  switch (status) {
    case 'FRESH':
      return 'Свежие';
    case 'STALE':
      return 'Устарели';
    case 'NOT_RUN':
      return 'Не проверялись';
    default:
      return status || noDataLabel;
  }
}

export function agentRuntimeEvidenceReasonLabel(reason?: string | null): string {
  switch (reason) {
    case 'context-reference-set-changed':
      return 'Набор ссылок контекста изменился';
    case 'context-reference-missing':
      return 'Ссылка на контекст недоступна';
    case 'context-reference-stale':
      return 'Ссылка на контекст устарела';
    case 'verification-evidence-missing':
      return 'Доказательства проверки отсутствуют';
    case 'verification-not-run':
    case 'not-run':
      return 'Проверка свежести не выполнялась';
    default:
      return reason || '-';
  }
}

export function agentRuntimeFixtureTypeLabel(value?: string | null): string {
  switch (value) {
    case 'successful-turn':
      return 'Успешный ход';
    case 'failed-turn':
      return 'Ошибочный ход';
    case 'recoverable-failure-turn':
      return 'Восстанавливаемый сбой';
    case 'pending-approval-turn':
      return 'Ожидает подтверждения';
    case 'fallback-turn':
      return 'Резервный сценарий';
    case 'unknown-turn':
      return 'Неизвестный ход';
    default:
      return value || noDataLabel;
  }
}

export function agentRuntimeReplayCheckLabel(value?: string | null): string {
  switch (value) {
    case 'trace is present':
      return 'Трасса присутствует';
    case 'trace event count matches trajectory':
      return 'Количество событий трассы совпадает с траекторией';
    case 'replay fixture schema is supported':
      return 'Схема заготовки повтора поддерживается';
    case 'eval summary schema is supported':
      return 'Схема сводки оценки поддерживается';
    case 'replay status matches trajectory':
      return 'Статус заготовки повтора совпадает с траекторией';
    case 'eval status matches trajectory':
      return 'Статус оценки совпадает с траекторией';
    case 'replay final event matches trajectory':
      return 'Финальное событие повтора совпадает с траекторией';
    case 'eval final event matches trajectory':
      return 'Финальное событие оценки совпадает с траекторией';
    case 'eval event count matches trajectory':
      return 'Количество событий оценки совпадает с траекторией';
    case 'replay expected status matches trajectory':
      return 'Ожидаемый статус повтора совпадает с траекторией';
    case 'replay expected final event matches trajectory':
      return 'Ожидаемое финальное событие повтора совпадает с траекторией';
    case 'replay expected event count matches trajectory':
      return 'Ожидаемое количество событий повтора совпадает с траекторией';
    case 'replay fixture is marked ready':
      return 'Заготовка повтора готова';
    case 'eval fixture is marked ready':
      return 'Оценка помечена готовой';
    case 'replay fixture type is present':
      return 'Тип заготовки повтора указан';
    case 'replay fixture does not store raw content':
      return 'Заготовка повтора не хранит сырой контент';
    case 'eval summary is marked redacted':
      return 'Сводка оценки помечена как очищенная';
    case 'stored artifacts contain no obvious secrets':
      return 'Сохраненные артефакты не содержат очевидных секретов';
    case 'replay event names match trace size':
      return 'Список событий повтора совпадает с размером трассы';
    case 'regression assertions are present':
      return 'Регрессионные проверки присутствуют';
    case 'non-completed trajectory has failure signals':
      return 'Незавершенная траектория содержит сигналы сбоя';
    case 'non-completed trajectory has a non-success fixture type':
      return 'Незавершенная траектория имеет неуспешный тип заготовки';
    case 'replay event names are missing':
      return 'Список событий повтора отсутствует';
    case 'regression assertions are missing':
      return 'Регрессионные проверки отсутствуют';
    default:
      return value || noDataLabel;
  }
}
