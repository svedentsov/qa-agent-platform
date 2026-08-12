import type {
  PushOperationalDashboardResponse,
  PushOperationalGroup,
  PushOperationalMetricStatus,
  PushOperationalObservation,
} from './types';
import {
  pushOperationalGroupLabel,
  pushReasonLabel,
} from './pushQualityLabels';

export type PushOperationalSummaryTone =
  | 'ready'
  | 'limited'
  | 'attention'
  | 'empty';

export interface PushOperationalException {
  groupKey: string;
  groupLabel: string;
  status: PushOperationalMetricStatus;
  unavailableCount: number;
  reason: string;
}

export interface PushOperationalSummaryModel {
  tone: PushOperationalSummaryTone;
  title: string;
  description: string;
  partialGroupCount: number;
  unavailableGroupCount: number;
  emptyGroupCount: number;
  exceptions: PushOperationalException[];
  orderedGroups: PushOperationalGroup[];
}

export interface PushOperationalTrendSummary {
  first: PushOperationalObservation;
  last: PushOperationalObservation;
  delta: number;
  direction: 'up' | 'down' | 'flat';
}

const STATUS_RANK: Record<PushOperationalMetricStatus, number> = {
  NOT_AVAILABLE: 0,
  PARTIAL: 1,
  EMPTY: 2,
  AVAILABLE: 3,
};

const unavailableObservations = (
  group: PushOperationalGroup,
): PushOperationalObservation[] => group.observations.filter(
  observation => observation.status !== 'AVAILABLE',
);

const exceptionForGroup = (
  group: PushOperationalGroup,
): PushOperationalException | null => {
  const unavailable = unavailableObservations(group);
  if (group.status === 'AVAILABLE' && unavailable.length === 0) return null;

  const reasonCode = unavailable.find(
    observation => Boolean(observation.reasonCode),
  )?.reasonCode;
  const reason = reasonCode
    ? pushReasonLabel(reasonCode)
    : group.status === 'EMPTY'
      ? 'Нет данных за выбранный период.'
      : group.status === 'PARTIAL'
        ? 'Доступна только часть метрик за выбранный период.'
        : 'Метрики группы недоступны.';

  return {
    groupKey: group.groupKey,
    groupLabel: pushOperationalGroupLabel(group.groupKey, group.label),
    status: group.status,
    unavailableCount: unavailable.length,
    reason,
  };
};

export const buildPushOperationalSummary = (
  dashboard: PushOperationalDashboardResponse,
): PushOperationalSummaryModel => {
  const partialGroupCount = dashboard.groups.filter(
    group => group.status === 'PARTIAL',
  ).length;
  const unavailableGroupCount = dashboard.groups.filter(
    group => group.status === 'NOT_AVAILABLE',
  ).length;
  const emptyGroupCount = dashboard.groups.filter(
    group => group.status === 'EMPTY',
  ).length;
  const exceptions = dashboard.groups
    .map(exceptionForGroup)
    .filter((exception): exception is PushOperationalException => (
      exception !== null
    ))
    .sort((left, right) => (
      STATUS_RANK[left.status] - STATUS_RANK[right.status]
    ));
  const orderedGroups = dashboard.groups
    .map((group, order) => ({ group, order }))
    .sort((left, right) => (
      STATUS_RANK[left.group.status] - STATUS_RANK[right.group.status]
      || left.order - right.order
    ))
    .map(({ group }) => group);

  if (dashboard.groups.length === 0) {
    return {
      tone: 'empty',
      title: dashboard.registeredGroupCount === 0
        ? 'Метрики для проекта не настроены'
        : 'Сводка не содержит группы метрик',
      description: dashboard.registeredGroupCount === 0
        ? 'Операционный каталог не содержит групп метрик для проекта. Проверьте конфигурацию и обновите сводку.'
        : 'Сервер сообщил о зарегистрированных группах, но не передал их данные. Обновите сводку; если это повторяется, проверьте сервис.',
      partialGroupCount,
      unavailableGroupCount,
      emptyGroupCount,
      exceptions,
      orderedGroups,
    };
  }

  if (unavailableGroupCount > 0) {
    return {
      tone: 'attention',
      title: 'Некоторые группы метрик недоступны',
      description: 'Откройте группу ниже: рядом с недоступным значением указана причина.',
      partialGroupCount,
      unavailableGroupCount,
      emptyGroupCount,
      exceptions,
      orderedGroups,
    };
  }
  if (partialGroupCount > 0 || emptyGroupCount > 0) {
    return {
      tone: 'limited',
      title: 'Часть метрик доступна не полностью',
      description: 'В некоторых группах не хватает значений за выбранный период. Причины указаны ниже.',
      partialGroupCount,
      unavailableGroupCount,
      emptyGroupCount,
      exceptions,
      orderedGroups,
    };
  }
  return {
    tone: 'ready',
    title: 'Все метрики доступны',
    description: 'Все зарегистрированные группы содержат данные за выбранный период.',
    partialGroupCount,
    unavailableGroupCount,
    emptyGroupCount,
    exceptions,
    orderedGroups,
  };
};

export const summarizePushOperationalTrend = (
  observations: PushOperationalObservation[],
): PushOperationalTrendSummary | null => {
  const points = observations
    .filter(observation => (
      observation.status === 'AVAILABLE'
      && observation.value != null
      && Number.isFinite(observation.value)
      && observation.bucketStart != null
      && Number.isFinite(Date.parse(observation.bucketStart))
    ))
    .sort((left, right) => (
      Date.parse(left.bucketStart ?? '') - Date.parse(right.bucketStart ?? '')
    ));
  const first = points[0];
  const last = points.at(-1);
  if (
    points.length < 2
    || !first
    || !last
    || first.value == null
    || last.value == null
  ) return null;

  const delta = last.value - first.value;
  if (!Number.isFinite(delta)) return null;
  return {
    first,
    last,
    delta,
    direction: delta > 0 ? 'up' : delta < 0 ? 'down' : 'flat',
  };
};

const validDate = (value: string | null | undefined): Date | null => {
  if (!value) return null;
  const date = new Date(value);
  return Number.isFinite(date.getTime()) ? date : null;
};

export const formatOperationalDate = (
  value: string | null | undefined,
): string => validDate(value)?.toLocaleDateString('ru-RU') ?? 'Неизвестно';

export const formatOperationalDateTime = (
  value: string | null | undefined,
): string => validDate(value)?.toLocaleString('ru-RU') ?? 'Неизвестно';

export const russianCount = (
  value: number,
  forms: readonly [string, string, string],
): string => {
  const absolute = Math.abs(value);
  const mod100 = absolute % 100;
  const mod10 = absolute % 10;
  const form = mod100 >= 11 && mod100 <= 14
    ? forms[2]
    : mod10 === 1
      ? forms[0]
      : mod10 >= 2 && mod10 <= 4
        ? forms[1]
        : forms[2];
  return `${value.toLocaleString('ru-RU')} ${form}`;
};

export const operationalObservationCount = (value: number): string => (
  russianCount(value, ['значение', 'значения', 'значений'])
);
