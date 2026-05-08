import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { cleanup, render, screen, waitFor } from '@testing-library/react';
import React from 'react';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { agentOpsGovernanceApi } from '../api/agentOpsGovernanceApi';
import { TrendsDriftDashboardQuery, TrendsDriftDashboardResponse } from '../types';
import { useTrendsDriftDashboard } from './useAgentOpsGovernanceQueries';

vi.mock('../api/agentOpsGovernanceApi', () => ({
  agentOpsGovernanceApi: {
    getTrendsDriftDashboard: vi.fn(),
  },
}));

const response: TrendsDriftDashboardResponse = {
  headerMeta: {
    generatedAt: '2026-05-07T10:00:00Z',
    baselineFound: true,
    dataFreshness: 'fresh',
  },
  filters: {
    metricCodes: ['success_rate'],
    selectedMetricCode: 'success_rate',
  },
  kpis: [
    {
      key: 'success_rate',
      title: 'Доля успешных запусков',
      value: 0.96,
      formattedValue: '96%',
      formattedDelta: '+1 п.п.',
      deltaDirection: 'improved',
      severity: 'low',
      sourceType: 'runtime',
    },
  ],
  metricTrends: [],
  driftHeatmap: {
    metricCodes: ['success_rate'],
    metricNames: ['Доля успешных запусков'],
    metricGroups: [
      {
        groupCode: 'answer_quality',
        groupName: 'Качество ответов',
        startIndex: 0,
        span: 1,
        metricCodes: ['success_rate'],
      },
    ],
    rows: [],
  },
  regressions: [],
  selectedDrift: null,
  dataQuality: {
    status: 'full_data',
    currentSampleCount: 12,
    baselineSampleCount: 12,
    baselineFound: true,
    warnings: [],
  },
  pageMeta: {
    offset: 0,
    limit: 50,
    returned: 0,
    total: 0,
    hasMore: false,
  },
};

const renderHookConsumer = (query: TrendsDriftDashboardQuery) => {
  const queryClient = new QueryClient({
    defaultOptions: {
      queries: {
        retry: false,
      },
    },
  });

  const Consumer: React.FC = () => {
    const { data, isLoading } = useTrendsDriftDashboard(query);
      return <div>{isLoading ? 'загрузка' : data?.kpis[0]?.title}</div>;
  };

  return render(
    <QueryClientProvider client={queryClient}>
      <Consumer />
    </QueryClientProvider>
  );
};

describe('useTrendsDriftDashboard', () => {
  afterEach(() => {
    cleanup();
    vi.clearAllMocks();
  });

  it('вызывает governance API с query панели и возвращает данные', async () => {
    vi.mocked(agentOpsGovernanceApi.getTrendsDriftDashboard).mockResolvedValue(response);

    const query: TrendsDriftDashboardQuery = {
      agentName: 'Агент поддержки',
      metricCodes: ['success_rate'],
      selectedMetricCode: 'success_rate',
      selectedAgentName: 'Агент поддержки',
      interval: 'day',
      limit: 50,
    };
    renderHookConsumer(query);

    await waitFor(() => expect(screen.getByText('Доля успешных запусков')).toBeTruthy());
    expect(agentOpsGovernanceApi.getTrendsDriftDashboard).toHaveBeenCalledWith(query);
  });
});
