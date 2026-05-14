import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { cleanup, render, screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import React from 'react';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { agentOpsGovernanceApi } from '../api/agentOpsGovernanceApi';
import {
  useDomainManagementMatrix,
  useRunMetricDomainSimulation,
  useUpdateDomainManagementFormulaSettings,
  useUpdateDomainManagementMetricRules,
  useUpsertDomainManagementEnvironmentOverride,
} from './useAgentOpsGovernanceQueries';

vi.mock('../api/agentOpsGovernanceApi', () => ({
  agentOpsGovernanceApi: {
    getDomainManagementMatrix: vi.fn(),
    simulateMetricDomain: vi.fn(),
    updateDomainManagementFormulaSettings: vi.fn(),
    updateDomainManagementMetricRules: vi.fn(),
    upsertDomainManagementEnvironmentOverride: vi.fn(),
  },
}));

const matrixResponse = {
  metricGroups: [],
  domains: [],
  environments: ['stage'],
  summary: {
    domainCount: 0,
    groupCount: 0,
    assignedCount: 0,
    partialCount: 0,
    notAssignedCount: 0,
    conflictCount: 0,
    domainsWithConflictsCount: 0,
    partialDomainsCount: 0,
    domainsWithoutProfileCount: 0,
  },
};

const createQueryClient = () => new QueryClient({
  defaultOptions: {
    queries: { retry: false },
    mutations: { retry: false },
  },
});

describe('domain-management query hooks', () => {
  afterEach(() => {
    cleanup();
    vi.clearAllMocks();
  });

  it('useDomainManagementMatrix сохраняет фильтры в query key и вызывает API с ними', async () => {
    vi.mocked(agentOpsGovernanceApi.getDomainManagementMatrix).mockResolvedValue(matrixResponse);
    const query = { domainCode: 'customer-support', environment: 'stage', conflictsOnly: true };
    const queryClient = createQueryClient();

    const Consumer: React.FC = () => {
      const result = useDomainManagementMatrix(query);
      return <div>{result.data?.environments?.[0] ?? 'нет данных'}</div>;
    };

    render(
      <QueryClientProvider client={queryClient}>
        <Consumer />
      </QueryClientProvider>
    );

    await waitFor(() => expect(screen.getByText('stage')).toBeTruthy());
    expect(agentOpsGovernanceApi.getDomainManagementMatrix).toHaveBeenCalledWith(query);
    expect(queryClient.getQueryCache().find({
      queryKey: ['agentops', 'governance', 'domain-management-matrix', query],
    })).toBeTruthy();
  });

  it('domain-management mutations инвалидируют matrix/workspace/configuration queries', async () => {
    const user = userEvent.setup();
    const queryClient = createQueryClient();
    const invalidateSpy = vi.spyOn(queryClient, 'invalidateQueries');
    vi.mocked(agentOpsGovernanceApi.updateDomainManagementMetricRules).mockResolvedValue(matrixResponse);
    vi.mocked(agentOpsGovernanceApi.updateDomainManagementFormulaSettings).mockResolvedValue({});
    vi.mocked(agentOpsGovernanceApi.upsertDomainManagementEnvironmentOverride).mockResolvedValue(matrixResponse);

    const Consumer: React.FC = () => {
      const metricMutation = useUpdateDomainManagementMetricRules();
      const formulaMutation = useUpdateDomainManagementFormulaSettings();
      const overrideMutation = useUpsertDomainManagementEnvironmentOverride();
      return (
        <>
          <button
            type="button"
            onClick={() => {
              void metricMutation.mutateAsync({ profileId: 'profile-1', payload: { rules: [] } });
            }}
          >
            metric
          </button>
          <button
            type="button"
            onClick={() => {
              void overrideMutation.mutateAsync({
                modelVersionId: 'version-1',
                payload: { ruleId: 'rule-1', ruleKind: 'group', environment: 'stage' },
              });
            }}
          >
            override
          </button>
          <button
            type="button"
            onClick={() => {
              void formulaMutation.mutateAsync({
                modelVersionId: 'version-1',
                payload: { verdictPassThreshold: 95, verdictWarnThreshold: 85, verdictFailThreshold: 70 },
              });
            }}
          >
            formula
          </button>
        </>
      );
    };

    render(
      <QueryClientProvider client={queryClient}>
        <Consumer />
      </QueryClientProvider>
    );

    await user.click(screen.getByRole('button', { name: 'metric' }));
    await user.click(screen.getByRole('button', { name: 'override' }));
    await user.click(screen.getByRole('button', { name: 'formula' }));

    await waitFor(() => {
      expect(invalidateSpy).toHaveBeenCalledWith({ queryKey: ['agentops', 'governance', 'domain-management-matrix'] });
      expect(invalidateSpy).toHaveBeenCalledWith({ queryKey: ['agentops', 'governance', 'domain-profiles-workspace'] });
      expect(invalidateSpy).toHaveBeenCalledWith({ queryKey: ['agentops', 'governance', 'evaluation-model-configuration'] });
    });
  });

  it('доменная симуляция инвалидирует обзор доменов метрик', async () => {
    const user = userEvent.setup();
    const queryClient = createQueryClient();
    const invalidateSpy = vi.spyOn(queryClient, 'invalidateQueries');
    vi.mocked(agentOpsGovernanceApi.simulateMetricDomain).mockResolvedValue({
      modelVersionId: 'version-1',
      modelVersion: 'v1',
      totalScore: 91,
      verdict: 'PASS',
      metricScores: [],
      hardGateResults: [],
      summary: {
        hardGatesPassed: 1,
        hardGatesTotal: 1,
        metricsBelowWarn: 0,
        metricsBelowFail: 0,
        topNegativeContributors: [],
        topPositiveContributors: [],
        groupBreakdown: [],
      },
    });

    const Consumer: React.FC = () => {
      const mutation = useRunMetricDomainSimulation();
      return (
        <button
          type="button"
          onClick={() => {
            void mutation.mutateAsync({
              domainCode: 'customer-support',
              payload: { includeDecisionSummary: true },
            });
          }}
        >
          simulate
        </button>
      );
    };

    render(
      <QueryClientProvider client={queryClient}>
        <Consumer />
      </QueryClientProvider>
    );

    await user.click(screen.getByRole('button', { name: 'simulate' }));

    await waitFor(() => {
      expect(agentOpsGovernanceApi.simulateMetricDomain).toHaveBeenCalledWith('customer-support', { includeDecisionSummary: true });
      expect(invalidateSpy).toHaveBeenCalledWith({ queryKey: ['agentops', 'governance', 'metric-domains-overview'] });
    });
  });
});
