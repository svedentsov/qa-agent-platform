import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { cleanup, render, screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { agentOpsGovernanceApi } from '../api/agentOpsGovernanceApi';
import { useMetricLibraryTemplates } from '../hooks/useAgentOpsGovernanceQueries';
import { MetricLibraryTemplateResponse } from '../types';
import { MetricLibraryPage } from './MetricLibraryPage';

vi.mock('../hooks/useAgentOpsGovernanceQueries', () => ({
  useMetricLibraryTemplates: vi.fn(),
}));

vi.mock('../api/agentOpsGovernanceApi', () => ({
  agentOpsGovernanceApi: {
    applyMetricLibraryTemplate: vi.fn(),
    cloneMetricLibraryTemplate: vi.fn(),
    compareMetricLibraryTemplates: vi.fn(),
  },
}));

const templates: MetricLibraryTemplateResponse[] = [
  {
    id: 'template-1',
    code: 'enterprise_default',
    name: 'Enterprise Default',
    description: 'Balanced model',
    status: 'active',
    version: '1.0.0',
    recommended: true,
    supportedAgentTypes: ['chat', 'rag'],
    templateConfig: { groupWeights: { quality: 50, safety: 20 } },
    createdAt: '2026-04-24T10:00:00.000Z',
    updatedAt: '2026-04-24T10:00:00.000Z',
  },
  {
    id: 'template-2',
    code: 'cost_sensitive',
    name: 'Cost Sensitive',
    description: 'Cost focused model',
    status: 'active',
    version: '1.0.0',
    recommended: false,
    supportedAgentTypes: ['function_calling'],
    templateConfig: { groupWeights: { cost_efficiency: 40, quality: 30 } },
    createdAt: '2026-04-24T10:00:00.000Z',
    updatedAt: '2026-04-24T10:00:00.000Z',
  },
];

const renderPage = () => {
  const queryClient = new QueryClient({
    defaultOptions: {
      queries: { retry: false },
      mutations: { retry: false },
    },
  });
  return render(
    <QueryClientProvider client={queryClient}>
      <MetricLibraryPage />
    </QueryClientProvider>
  );
};

describe('MetricLibraryPage', () => {
  afterEach(() => {
    cleanup();
    vi.restoreAllMocks();
    vi.clearAllMocks();
  });

  it('applies template from an inline modal without browser prompts', async () => {
    const user = userEvent.setup();
    const promptSpy = vi.spyOn(window, 'prompt');
    const confirmSpy = vi.spyOn(window, 'confirm');
    vi.mocked(useMetricLibraryTemplates).mockReturnValue({
      data: templates,
      isLoading: false,
      error: null,
    } as ReturnType<typeof useMetricLibraryTemplates>);
    vi.mocked(agentOpsGovernanceApi.applyMetricLibraryTemplate).mockResolvedValue({ id: 'model-1' } as never);

    renderPage();

    await user.click(screen.getByRole('button', { name: /Применить/ }));
    const applyForm = (await screen.findByRole('heading', { name: 'Применить шаблон' })).closest('form');
    expect(applyForm).toBeTruthy();
    await user.click(within(applyForm as HTMLElement).getByRole('button', { name: 'Применить' }));

    await waitFor(() => {
      expect(agentOpsGovernanceApi.applyMetricLibraryTemplate).toHaveBeenCalledWith(
        'template-1',
        expect.objectContaining({
          modelName: 'Enterprise Default',
          projectId: null,
          publish: false,
        })
      );
    });
    expect(promptSpy).not.toHaveBeenCalled();
    expect(confirmSpy).not.toHaveBeenCalled();
  });

  it('compares selected template with a template chosen from the modal', async () => {
    const user = userEvent.setup();
    vi.mocked(useMetricLibraryTemplates).mockReturnValue({
      data: templates,
      isLoading: false,
      error: null,
    } as ReturnType<typeof useMetricLibraryTemplates>);
    vi.mocked(agentOpsGovernanceApi.compareMetricLibraryTemplates).mockResolvedValue({
      leftTemplate: templates[0],
      rightTemplate: templates[1],
      groupWeightDiffs: [{ groupCode: 'quality', leftWeight: 50, rightWeight: 30, delta: -20 }],
      supportedAgentTypeDiffs: [],
      configDiffKeys: ['groupWeights'],
    });

    renderPage();

    await user.click(screen.getByRole('button', { name: /Сравнить/ }));
    const compareForm = (await screen.findByRole('heading', { name: 'Сравнить шаблоны' })).closest('form');
    expect(compareForm).toBeTruthy();
    expect(within(compareForm as HTMLElement).getByRole('combobox')).toBeTruthy();
    await user.click(within(compareForm as HTMLElement).getByRole('button', { name: 'Сравнить' }));

    await waitFor(() => {
      expect(agentOpsGovernanceApi.compareMetricLibraryTemplates).toHaveBeenCalledWith('template-1', 'template-2');
    });
    expect(await screen.findByText('Enterprise Default → Cost Sensitive')).toBeTruthy();
  });
});
