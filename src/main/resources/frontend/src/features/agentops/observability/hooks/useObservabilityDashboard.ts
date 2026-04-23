import { useMemo } from 'react';
import { useQuery } from '@tanstack/react-query';
import { observabilityApi } from '../api/observabilityApi';
import { ObservabilityQuery } from '../types';

export const buildDefaultObservabilityQuery = (): ObservabilityQuery => {
  const end = new Date();
  const start = new Date(end);
  start.setDate(end.getDate() - 7);

  const compareEnd = new Date(start);
  const compareStart = new Date(compareEnd);
  compareStart.setDate(compareEnd.getDate() - 7);

  return {
    start: start.toISOString(),
    end: end.toISOString(),
    compareStart: compareStart.toISOString(),
    compareEnd: compareEnd.toISOString(),
    granularity: 'day',
  };
};

export const useObservabilityDashboard = (queryOverrides?: Partial<ObservabilityQuery>) => {
  const query = useMemo<ObservabilityQuery>(() => {
    return {
      ...buildDefaultObservabilityQuery(),
      ...queryOverrides,
    };
  }, [queryOverrides]);

  const dashboardQuery = useQuery({
    queryKey: ['agentops', 'observability', 'cost-performance', query],
    queryFn: () => observabilityApi.getCostPerformanceDashboard(query),
    refetchInterval: 60000,
  });

  return {
    query,
    ...dashboardQuery,
  };
};
