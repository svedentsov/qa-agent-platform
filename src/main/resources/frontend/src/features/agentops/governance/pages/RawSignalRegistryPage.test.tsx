import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { cleanup, render, screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { DEFAULT_USER_PROFILE, useUserStore } from '../../../../state/useUserStore';
import { agentOpsGovernanceApi } from '../api/agentOpsGovernanceApi';
import {
  useRawSignalDetail,
  useRawSignalFilters,
  useRawSignalRegistry,
} from '../hooks/useAgentOpsGovernanceQueries';
import { RawSignalDetailResponse, RawSignalRegistryResponse } from '../types';
import { RawSignalRegistryPage } from './RawSignalRegistryPage';

vi.mock('../hooks/useAgentOpsGovernanceQueries', () => ({
  useRawSignalRegistry: vi.fn(),
  useRawSignalDetail: vi.fn(),
  useRawSignalFilters: vi.fn(),
}));

vi.mock('../api/agentOpsGovernanceApi', () => ({
  agentOpsGovernanceApi: {
    createSignal: vi.fn(),
    updateSignal: vi.fn(),
    updateSignalStatus: vi.fn(),
  },
}));

vi.mock('../../../../hooks/useRouter', () => ({
  useRouter: () => ({
    pathname: '/agentops/raw-signals',
    search: '',
    sessionId: null,
    navigate: vi.fn(),
  }),
}));

const registryResponse: RawSignalRegistryResponse = {
  items: [
    {
      id: 'signal-prompt',
      code: 'prompt_tokens',
      displayName: 'Prompt Tokens',
      category: 'tokens',
      signalType: 'raw',
      status: 'active',
      source: {
        id: 'source-telemetry',
        code: 'llm_telemetry',
        name: 'Run Telemetry',
        sourceType: 'telemetry',
        owner: 'data-eng',
        schemaVersion: 'v1.0.0',
      },
      dataType: 'integer',
      unit: 'tokens',
      frequency: 'per_run',
      required: true,
      derivedSignalCount: 2,
      sourceSignalCount: 0,
      usedInMetricsCount: 2,
      domains: ['GenAI', 'Cost'],
      quality: {
        status: 'excellent',
        label: 'Отлично',
        missingRate: 0.0002,
        freshnessSeconds: 60,
        volume7d: 15200000,
        duplicateRate: 0.0001,
        lastSeenAt: '2026-04-26T10:00:00Z',
      },
      owner: 'data-eng',
      description: 'Prompt token count.',
      lastSeenAt: '2026-04-26T10:00:00Z',
    },
    {
      id: 'signal-timeout',
      code: 'timeout_count',
      displayName: 'Timeout Count',
      category: 'tooling',
      signalType: 'raw',
      status: 'active',
      source: {
        id: 'source-tools',
        code: 'tool_execution_traces',
        name: 'Tool Calls',
        sourceType: 'tooling',
        owner: 'sre',
        schemaVersion: 'v1.0.0',
      },
      dataType: 'integer',
      unit: 'count',
      frequency: 'per_run',
      required: true,
      derivedSignalCount: 1,
      sourceSignalCount: 0,
      usedInMetricsCount: 1,
      domains: ['Reliability', 'UX'],
      quality: {
        status: 'attention',
        label: 'Требует внимания',
        missingRate: 0.0034,
        freshnessSeconds: 120,
        volume7d: 8200000,
        duplicateRate: 0.0002,
        lastSeenAt: '2026-04-26T10:02:00Z',
      },
      owner: 'sre',
      description: 'Timeout events.',
      lastSeenAt: '2026-04-26T10:02:00Z',
    },
  ],
  sources: [
    {
      id: 'source-telemetry',
      code: 'llm_telemetry',
      name: 'Run Telemetry',
      sourceType: 'telemetry',
      signalsCount: 1,
    },
    {
      id: 'source-tools',
      code: 'tool_execution_traces',
      name: 'Tool Calls',
      sourceType: 'tooling',
      signalsCount: 1,
    },
  ],
  counts: {
    all: 2,
    raw: 2,
    derived: 0,
    warning: 1,
    critical: 0,
  },
  facets: {
    categories: [
      { value: 'tokens', count: 1 },
      { value: 'tooling', count: 1 },
    ],
    domains: [
      { value: 'GenAI', count: 1 },
      { value: 'Reliability', count: 1 },
    ],
    qualityStatuses: [
      { value: 'excellent', count: 1 },
      { value: 'attention', count: 1 },
    ],
    signalTypes: [
      { value: 'raw', count: 2 },
      { value: 'derived', count: 0 },
    ],
    statuses: [{ value: 'active', count: 2 }],
    owners: [
      { value: 'data-eng', count: 1 },
      { value: 'sre', count: 1 },
    ],
    required: [{ value: 'true', count: 2 }],
    usedInMetrics: [{ value: 'true', count: 2 }],
    hasWarnings: [
      { value: 'true', count: 1 },
      { value: 'false', count: 1 },
    ],
  },
  pageMeta: {
    offset: 0,
    limit: 200,
    returned: 2,
    total: 2,
    hasMore: false,
  },
};

const detailResponse: RawSignalDetailResponse = {
  signal: registryResponse.items[0],
  source: registryResponse.items[0].source,
  metrics: [
    {
      metricId: 'metric-input-tokens',
      code: 'input_tokens_per_run',
      name: 'Input Tokens Per Run',
      groupCode: 'cost',
      groupName: 'Стоимость',
      role: 'primary',
      confidence: 0.98,
      direction: 'lower_is_better',
      unit: 'tokens',
      status: 'active',
      domains: ['GenAI', 'Cost'],
    },
  ],
  sampleValues: [{ runId: 'run_01HZ7KST1', agentId: 'agent_sales_v2', value: 1256 }],
  quality: registryResponse.items[0].quality,
  warnings: [],
  events: [],
  derivedSignals: ['total_tokens', 'prompt_token_share'],
  sourceSignals: [],
  relatedRuns: [
    {
      runId: 'run-id-1',
      runKey: 'run_01HZ7KST1',
      agentName: 'agent_sales_v2',
      status: 'success',
      verdict: 'PASS',
      value: 1256,
      startedAt: '2026-04-26T10:21:33Z',
    },
  ],
  history: [
    {
      id: 'history-1',
      action: 'status_update',
      actor: 'qa',
      details: { status: 'active' },
      createdAt: '2026-04-26T11:00:00Z',
    },
  ],
};

const mockPageQuery = () => {
  vi.mocked(useRawSignalRegistry).mockReturnValue({
    data: registryResponse,
    isLoading: false,
    isFetching: false,
    error: null,
  } as unknown as ReturnType<typeof useRawSignalRegistry>);
  vi.mocked(useRawSignalFilters).mockReturnValue({
    data: {
      sources: registryResponse.sources,
      facets: registryResponse.facets,
    },
    isLoading: false,
    isFetching: false,
    error: null,
  } as unknown as ReturnType<typeof useRawSignalFilters>);
  vi.mocked(useRawSignalDetail).mockReturnValue({
    data: detailResponse,
    isLoading: false,
    isFetching: false,
    error: null,
  } as unknown as ReturnType<typeof useRawSignalDetail>);
};

const renderPage = () => {
  const queryClient = new QueryClient({
    defaultOptions: {
      queries: { retry: false },
      mutations: { retry: false },
    },
  });
  return render(
    <QueryClientProvider client={queryClient}>
      <RawSignalRegistryPage />
    </QueryClientProvider>
  );
};

describe('RawSignalRegistryPage', () => {
  beforeEach(() => useUserStore.setState({
    user: DEFAULT_USER_PROFILE,
    status: 'authenticated',
    isAuthenticated: true,
  }));

  afterEach(() => {
    cleanup();
    vi.clearAllMocks();
  });

  it('renders registry grid and opens the detail drawer explicitly', async () => {
    const user = userEvent.setup();
    mockPageQuery();

    renderPage();

    expect(screen.getByRole('heading', { name: 'Реестр сигналов' })).toBeTruthy();
    expect(screen.queryByText('2 сигналов')).toBeNull();
    const typeSelect = screen.getByRole('combobox', { name: 'Вид' });
    expect(within(typeSelect).getByRole('option', { name: 'Все сигналы (2)' })).toBeTruthy();
    expect(within(typeSelect).getByRole('option', { name: 'Сырые (2)' })).toBeTruthy();
    expect(screen.getByRole('button', { name: /Добавить сигнал/ })).toBeTruthy();
    expect(screen.getAllByText('Токены промпта').length).toBeGreaterThan(0);
    expect(screen.getByText('Таймауты')).toBeTruthy();
    await user.click(screen.getByRole('row', { name: /Токены промпта/ }));
    expect(await screen.findByText('Входные токены за запуск')).toBeTruthy();
    expect(screen.getByText('Всего токенов')).toBeTruthy();
    expect(screen.getAllByText('run_01HZ7KST1').length).toBeGreaterThan(0);
    expect(screen.getByText(/Обновление статуса/)).toBeTruthy();
    expect(screen.getByText(/статус: активен/)).toBeTruthy();
    expect(screen.queryByText(/Экспорт/i)).toBeNull();
    expect(screen.queryByText(/Импорт/i)).toBeNull();
  });

  it('updates query when search and filters change', async () => {
    const user = userEvent.setup();
    mockPageQuery();

    renderPage();

    await user.type(screen.getByLabelText('Поиск сигналов'), 'prompt');
    await user.selectOptions(screen.getByLabelText('Категория'), 'tokens');
    await user.selectOptions(screen.getByLabelText('Качество'), 'excellent');

    await waitFor(() => {
      expect(vi.mocked(useRawSignalRegistry).mock.calls.at(-1)?.[0]).toEqual(
        expect.objectContaining({
          query: 'prompt',
          category: 'tokens',
          qualityStatus: 'excellent',
        })
      );
    });
  });

  it('filters by source from the unified filter bar', async () => {
    const user = userEvent.setup();
    mockPageQuery();

    renderPage();

    await user.selectOptions(screen.getByRole('combobox', { name: 'Источник' }), 'source-tools');

    await waitFor(() => {
      expect(vi.mocked(useRawSignalRegistry).mock.calls.at(-1)?.[0]).toEqual(
        expect.objectContaining({
          sourceId: 'source-tools',
        })
      );
    });
  });

  it('opens create signal modal and submits payload', async () => {
    const user = userEvent.setup();
    mockPageQuery();
    vi.mocked(agentOpsGovernanceApi.createSignal).mockResolvedValue({
      ...detailResponse,
      signal: {
        ...registryResponse.items[0],
        id: 'signal-latency',
        code: 'latency_sec',
        displayName: 'Latency Seconds',
        signalType: 'derived',
        formula: 'latency_ms / 1000',
      },
    });

    renderPage();

    await user.click(screen.getByRole('button', { name: /Добавить сигнал/ }));
    const dialog = await screen.findByRole('dialog', { name: 'Новый сигнал' }, { timeout: 3_000 });
    await user.type(within(dialog).getByRole('textbox', { name: /^Код$/ }), 'latency_sec');
    await user.type(within(dialog).getByRole('textbox', { name: /^Название$/ }), 'Latency Seconds');
    await user.selectOptions(within(dialog).getByLabelText('Вид'), 'derived');
    await user.type(within(dialog).getByRole('textbox', { name: /^Формула$/ }), 'latency_ms / 1000');
    await user.click(within(dialog).getByRole('button', { name: 'Сохранить' }));

    await waitFor(() => {
      expect(agentOpsGovernanceApi.createSignal).toHaveBeenCalledWith(
        expect.objectContaining({
          code: 'latency_sec',
          displayName: 'Latency Seconds',
          signalType: 'derived',
          sourceId: 'source-telemetry',
          formula: 'latency_ms / 1000',
        })
      );
    });
  }, 15_000);

  it('updates query when signal type, status and warning filters change', async () => {
    const user = userEvent.setup();
    mockPageQuery();

    renderPage();

    await user.selectOptions(screen.getByRole('combobox', { name: 'Вид' }), 'derived');
    await user.click(screen.getByRole('button', { name: 'Дополнительные фильтры' }));
    await user.selectOptions(screen.getByLabelText('Статус'), 'archived');
    await user.selectOptions(screen.getByLabelText('Предупреждения'), 'true');

    await waitFor(() => {
      expect(vi.mocked(useRawSignalRegistry).mock.calls.at(-1)?.[0]).toEqual(
        expect.objectContaining({
          signalType: 'derived',
          status: 'archived',
          hasWarnings: true,
        })
      );
    });
  });

  it('opens edit signal modal and submits changed signal fields', async () => {
    const user = userEvent.setup();
    mockPageQuery();
    vi.mocked(agentOpsGovernanceApi.updateSignal).mockResolvedValue({
      ...detailResponse,
      signal: {
        ...registryResponse.items[0],
        displayName: 'Prompt Tokens Updated',
      },
    });

    renderPage();

    await user.click(screen.getByRole('row', { name: /Токены промпта/ }));
    await user.click(screen.getByRole('button', { name: 'Редактировать' }));
    const dialog = await screen.findByRole('dialog', { name: 'Редактировать сигнал' });
    await waitFor(() => expect(dialog.getAttribute('aria-hidden')).not.toBe('true'));
    expect(within(dialog).getByDisplayValue('genai, cost')).toBeTruthy();
    const nameInput = within(dialog).getByRole('textbox', { name: /^Название$/ });
    await user.clear(nameInput);
    await user.type(nameInput, 'Prompt Tokens Updated');
    await user.click(within(dialog).getByRole('button', { name: 'Сохранить' }));

    await waitFor(() => {
      expect(agentOpsGovernanceApi.updateSignal).toHaveBeenCalledWith(
        'signal-prompt',
        expect.objectContaining({
          code: 'prompt_tokens',
          displayName: 'Prompt Tokens Updated',
          sourceId: 'source-telemetry',
          domains: ['genai', 'cost'],
        })
      );
    });
  });

  it('archives selected signal from the detail drawer', async () => {
    const user = userEvent.setup();
    mockPageQuery();
    vi.mocked(agentOpsGovernanceApi.updateSignalStatus).mockResolvedValue({
      ...detailResponse,
      signal: {
        ...registryResponse.items[0],
        status: 'archived',
      },
    });

    renderPage();

    await user.click(screen.getByRole('row', { name: /Токены промпта/ }));
    await user.click(screen.getByRole('button', { name: 'Архивировать' }));

    await waitFor(() => {
      expect(agentOpsGovernanceApi.updateSignalStatus).toHaveBeenCalledWith('signal-prompt', {
        status: 'archived',
        changedBy: expect.any(String),
      });
    });
  });

  it('restores archived signal from the detail drawer', async () => {
    const user = userEvent.setup();
    const archivedRegistry: RawSignalRegistryResponse = {
      ...registryResponse,
      items: [
        {
          ...registryResponse.items[0],
          status: 'archived',
        },
        registryResponse.items[1],
      ],
    };
    vi.mocked(useRawSignalRegistry).mockReturnValue({
      data: archivedRegistry,
      isLoading: false,
      isFetching: false,
      error: null,
    } as unknown as ReturnType<typeof useRawSignalRegistry>);
    vi.mocked(useRawSignalFilters).mockReturnValue({
      data: {
        sources: registryResponse.sources,
        facets: registryResponse.facets,
      },
      isLoading: false,
      isFetching: false,
      error: null,
    } as unknown as ReturnType<typeof useRawSignalFilters>);
    vi.mocked(useRawSignalDetail).mockReturnValue({
      data: {
        ...detailResponse,
        signal: archivedRegistry.items[0],
      },
      isLoading: false,
      isFetching: false,
      error: null,
    } as unknown as ReturnType<typeof useRawSignalDetail>);
    vi.mocked(agentOpsGovernanceApi.updateSignalStatus).mockResolvedValue({
      ...detailResponse,
      signal: {
        ...registryResponse.items[0],
        status: 'active',
      },
    });

    renderPage();

    await user.click(screen.getByRole('row', { name: /Токены промпта/ }));
    await user.click(screen.getByRole('button', { name: 'Активировать' }));

    await waitFor(() => {
      expect(agentOpsGovernanceApi.updateSignalStatus).toHaveBeenCalledWith('signal-prompt', {
        status: 'active',
        changedBy: expect.any(String),
      });
    });
  });
});
