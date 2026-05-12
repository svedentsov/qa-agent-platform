import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { cleanup, fireEvent, render, screen, waitFor } from '@testing-library/react';
import React from 'react';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { agentOpsGovernanceApi } from '../api/agentOpsGovernanceApi';
import {
  useCompareEvaluationModelVersions,
  usePolicyPreview,
  useRebalanceEvaluationModelWeights,
  useRevertEvaluationModelDraft,
  useUpdateEvaluationModelStarred,
} from './useAgentOpsGovernanceQueries';

vi.mock('../api/agentOpsGovernanceApi', () => ({
  agentOpsGovernanceApi: {
    compareEvaluationModelVersions: vi.fn(),
    getPolicyPreview: vi.fn(),
    rebalanceEvaluationModelWeights: vi.fn(),
    revertEvaluationModelDraft: vi.fn(),
    updateEvaluationModelStarred: vi.fn(),
  },
}));

const renderWithClient = (ui: React.ReactElement) => {
  const queryClient = new QueryClient({
    defaultOptions: {
      mutations: { retry: false },
      queries: { retry: false },
    },
  });

  return render(
    <QueryClientProvider client={queryClient}>
      {ui}
    </QueryClientProvider>
  );
};

describe('хуки редактора политик AgentOps', () => {
  afterEach(() => {
    cleanup();
    vi.clearAllMocks();
  });

  it('загружает предпросмотр политики с параметрами запроса', async () => {
    vi.mocked(agentOpsGovernanceApi.getPolicyPreview).mockResolvedValue({
      modelVersionId: 'version-1',
      sampleSize: 128,
      forecastScore: 82,
      forecastLabel: 'Хорошо',
      scoreRange: { min: 75, max: 89 },
      impact: { scoreDelta: 3.4, passThresholdDelta: 0, passRateDelta: 4.2 },
      verdictDistribution: [],
      histogram: [],
      generatedAt: '2026-05-10T08:00:00Z',
    });

    const Consumer: React.FC = () => {
      const { data, isLoading } = usePolicyPreview('version-1', { sampleLimit: 128, agentName: 'support-agent' });
      return <div>{isLoading ? 'Загрузка' : data?.forecastLabel}</div>;
    };

    renderWithClient(<Consumer />);

    await waitFor(() => expect(screen.getByText('Хорошо')).toBeTruthy());
    expect(agentOpsGovernanceApi.getPolicyPreview).toHaveBeenCalledWith('version-1', {
      agentName: 'support-agent',
      sampleLimit: 128,
    });
  });

  it('вызывает мутации сравнения, ребаланса, отката и избранного с API-пейлоадами', async () => {
    vi.mocked(agentOpsGovernanceApi.compareEvaluationModelVersions).mockResolvedValue({
      leftVersionId: 'left',
      rightVersionId: 'right',
      summary: {
        added: 0,
        removed: 0,
        changed: 1,
        thresholdsChanged: false,
        scoringSettingsChanged: false,
      },
      diffs: [],
    });
    vi.mocked(agentOpsGovernanceApi.rebalanceEvaluationModelWeights).mockResolvedValue({
      modelVersionId: 'version-1',
      status: 'VALID',
      totalWeightPercent: 100,
      errors: [],
      warnings: [],
      valid: true,
    });
    vi.mocked(agentOpsGovernanceApi.revertEvaluationModelDraft).mockResolvedValue({
      id: 'version-1',
      modelId: 'model-1',
      version: '2.3',
      status: 'DRAFT',
      createdAt: '2026-05-10T08:00:00Z',
      updatedAt: '2026-05-10T08:00:00Z',
    });
    vi.mocked(agentOpsGovernanceApi.updateEvaluationModelStarred).mockResolvedValue({
      id: 'model-1',
      name: 'Корпоративная политика',
      status: 'DRAFT',
      starred: true,
      createdAt: '2026-05-10T08:00:00Z',
      updatedAt: '2026-05-10T08:00:00Z',
    });

    const Consumer: React.FC = () => {
      const compare = useCompareEvaluationModelVersions();
      const rebalance = useRebalanceEvaluationModelWeights();
      const revert = useRevertEvaluationModelDraft();
      const starred = useUpdateEvaluationModelStarred();
      return (
        <>
          <button type="button" onClick={() => compare.mutate({ leftVersionId: 'left', rightVersionId: 'right' })}>
            Сравнить
          </button>
          <button
            type="button"
            onClick={() => rebalance.mutate({ modelVersionId: 'version-1', payload: { scope: 'metric_rules', strategy: 'equal' } })}
          >
            Сбалансировать
          </button>
          <button type="button" onClick={() => revert.mutate({ modelVersionId: 'version-1', requestedBy: 'qa' })}>
            Откатить
          </button>
          <button type="button" onClick={() => starred.mutate({ modelId: 'model-1', starred: true, updatedBy: 'qa' })}>
            В избранное
          </button>
        </>
      );
    };

    renderWithClient(<Consumer />);

    fireEvent.click(screen.getByText('Сравнить'));
    fireEvent.click(screen.getByText('Сбалансировать'));
    fireEvent.click(screen.getByText('Откатить'));
    fireEvent.click(screen.getByText('В избранное'));

    await waitFor(() => expect(agentOpsGovernanceApi.compareEvaluationModelVersions).toHaveBeenCalledWith('left', 'right'));
    expect(agentOpsGovernanceApi.rebalanceEvaluationModelWeights).toHaveBeenCalledWith('version-1', {
      scope: 'metric_rules',
      strategy: 'equal',
    });
    expect(agentOpsGovernanceApi.revertEvaluationModelDraft).toHaveBeenCalledWith('version-1', 'qa');
    expect(agentOpsGovernanceApi.updateEvaluationModelStarred).toHaveBeenCalledWith('model-1', {
      starred: true,
      updatedBy: 'qa',
    });
  });
});
