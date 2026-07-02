import { useMemo } from 'react';
import type {
  BaselineComparisonAction,
  BaselineComparisonMetricRow,
} from '../types';

export type MetricFilter = 'all' | 'regressions' | 'improvements' | 'changed';
export type MetricView = 'table' | 'compact';

export const metricFilterOptions: Array<{ key: MetricFilter; label: string }> = [
  { key: 'all', label: 'Все' },
  { key: 'regressions', label: 'Регрессии' },
  { key: 'improvements', label: 'Улучшения' },
  { key: 'changed', label: 'Изменённые' },
];

export const metricMatchesFilter = (row: BaselineComparisonMetricRow, filter: MetricFilter): boolean => {
  if (filter === 'regressions') return row.direction === 'degraded';
  if (filter === 'improvements') return row.direction === 'improved';
  if (filter === 'changed') return row.direction !== 'flat';
  return true;
};

export const actionByCode = (actions: BaselineComparisonAction[], code: string): BaselineComparisonAction | undefined => (
  actions.find((action) => action.code === code)
);

export const useCompareParams = (search: string) => useMemo(() => {
  const params = new URLSearchParams(search);
  const candidateRunId = params.get('rightRunId')
    || params.get('candidateRunId')
    || params.get('right')
    || params.get('runId')
    || '';
  const baselineRunId = params.get('baselineRunId')
    || params.get('leftRunId')
    || params.get('left')
    || undefined;
  return {
    candidateRunId,
    baselineRunId,
    scenarioId: params.get('scenarioId') || undefined,
    packageId: params.get('packageId') || undefined,
    selectedMetric: params.get('selectedMetric') || undefined,
    selectedAssertion: params.get('selectedAssertion') || undefined,
  };
}, [search]);
