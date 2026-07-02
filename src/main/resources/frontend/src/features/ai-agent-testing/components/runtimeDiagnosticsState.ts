import { useQuery } from '@tanstack/react-query';
import { getRuntimeDiagnostics } from '../api';
import type {
  RuntimeDiagnosticsEventFilter,
  RuntimeDiagnosticsQuery,
  RuntimeDiagnosticsResponse,
} from '../types';

export type EventFilters = {
  eventSource: string;
  eventType: string;
  eventStatus: string;
  search: string;
  page: number;
  size: number;
  sort: string;
};

export const hasEventFilter = (filter?: RuntimeDiagnosticsEventFilter | null): boolean => Boolean(
  filter && (filter.eventSource || filter.eventType || filter.eventStatus || filter.search)
);

export const filterPatch = (filter?: RuntimeDiagnosticsEventFilter | null): Partial<EventFilters> => ({
  eventSource: filter?.eventSource || 'all',
  eventType: filter?.eventType || 'all',
  eventStatus: filter?.eventStatus || 'all',
  search: filter?.search || '',
  page: 0,
});

export const initialFilters: EventFilters = {
  eventSource: 'all',
  eventType: 'all',
  eventStatus: 'all',
  search: '',
  page: 0,
  size: 50,
  sort: 'occurredAt,asc',
};

export const runtimeDiagnosticsQueryKey = (runId: string, query: RuntimeDiagnosticsQuery) => (
  ['ai-agent-testing', 'runtime-diagnostics', runId, query] as const
);

export const runtimeLabel = (label: string): string => {
  if (label === 'Тестирование AI-агентов') return 'Тестирование ИИ-агентов';
  return label;
};

export const useRuntimeDiagnostics = (
  runId: string,
  query: RuntimeDiagnosticsQuery,
  autoRefresh: boolean
) => useQuery<RuntimeDiagnosticsResponse>({
  queryKey: runtimeDiagnosticsQueryKey(runId, query),
  queryFn: () => getRuntimeDiagnostics(runId, query),
  enabled: Boolean(runId),
  refetchInterval: (queryState) => (
    autoRefresh && queryState.state.data?.pageState.streamRecommended
      ? queryState.state.data?.pageState.refreshIntervalMs || 2000
      : false
  ),
});
