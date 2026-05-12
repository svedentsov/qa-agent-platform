import React from 'react';
import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { cleanup, fireEvent, render, screen, waitFor } from '@testing-library/react';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { agentOpsGovernanceApi } from '../api/agentOpsGovernanceApi';
import { useRunScoringSimulation } from './useAgentOpsGovernanceQueries';

vi.mock('../api/agentOpsGovernanceApi', () => ({
  agentOpsGovernanceApi: {
    simulateScore: vi.fn(),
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

describe('хуки управления лабораторией формул', () => {
  afterEach(() => {
    cleanup();
    vi.clearAllMocks();
  });

  it('запускает симуляцию скоринга с флагами чувствительности и объяснений', async () => {
    vi.mocked(agentOpsGovernanceApi.simulateScore).mockResolvedValue({
      modelVersionId: 'version-1',
      modelVersion: '1.0.0',
      totalScore: 82,
      verdict: 'pass',
      metricScores: [],
      hardGateResults: [],
    });

    const Consumer = () => {
      const mutation = useRunScoringSimulation();
      return (
        <button
          type="button"
          onClick={() => mutation.mutate({
            modelVersionId: 'version-1',
            payload: {
              metricValues: { accuracy: 0.86 },
              includeDecisionSummary: true,
              includeMetricSensitivity: true,
              metricSensitivityPercent: 10,
              includeFormulaExplanation: true,
            },
          })}
        >
          Run
        </button>
      );
    };

    renderWithClient(<Consumer />);
    fireEvent.click(screen.getByRole('button', { name: 'Run' }));

    await waitFor(() => expect(agentOpsGovernanceApi.simulateScore).toHaveBeenCalledWith(
      'version-1',
      expect.objectContaining({
        metricValues: { accuracy: 0.86 },
        includeMetricSensitivity: true,
        includeFormulaExplanation: true,
      })
    ));
  });
});
