import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { cleanup, render, screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { agentOpsGovernanceApi } from '../api/agentOpsGovernanceApi';
import {
  useEvaluationModels,
  useMetricCatalogSearch,
  useRawSignalRegistry,
  useSignalMetricMappingFilters,
  useSignalMetricMappings,
} from '../hooks/useAgentOpsGovernanceQueries';
import { SignalMetricMappingResponse } from '../types';
import { SignalMetricMappingPage } from './SignalMetricMappingPage';

vi.mock('../api/agentOpsGovernanceApi', () => ({
  agentOpsGovernanceApi: {
    getRawSignalDetail: vi.fn(),
    updateSignalMetricLinks: vi.fn(),
  },
}));

vi.mock('../hooks/useAgentOpsGovernanceQueries', () => ({
  useEvaluationModels: vi.fn(),
  useMetricCatalogSearch: vi.fn(),
  useRawSignalRegistry: vi.fn(),
  useSignalMetricMappingFilters: vi.fn(),
  useSignalMetricMappings: vi.fn(),
}));

const mappingResponse: SignalMetricMappingResponse = {
  items: [
    {
      mappingId: 'hallucination_rate__hallucination_risk',
      rawSignals: [
        {
          id: 'signal-unsupported',
          code: 'unsupported_claim_count',
          displayName: 'Неподтвержденные утверждения',
          signalType: 'raw',
          status: 'active',
        },
        {
          id: 'signal-answer',
          code: 'answer_claim_count',
          displayName: 'Утверждения ответа',
          signalType: 'raw',
          status: 'active',
        },
      ],
      transformation: {
        type: 'ratio',
        label: 'Деление',
        operator: 'ratio',
        inputCodes: ['unsupported_claim_count', 'answer_claim_count'],
      },
      derivedSignal: {
        id: 'signal-derived',
        code: 'hallucination_rate',
        displayName: 'Уровень галлюцинаций',
        signalType: 'derived',
        status: 'active',
      },
      formula: 'unsupported_claim_count / answer_claim_count',
      finalMetric: {
        id: 'metric-hallucination',
        code: 'hallucination_risk',
        name: 'Риск галлюцинаций',
        unit: 'ratio',
        direction: 'lower_is_better',
        status: 'active',
      },
      metricGroup: {
        id: 'group-quality',
        code: 'quality',
        name: 'Quality',
      },
      weight: 0.25,
      domains: ['QA', 'Safety'],
      hardGateImpact: {
        level: 'high',
        label: 'Высокое',
        hardGate: true,
        passed: false,
        effect: 'Может провалить блокирующий порог',
      },
      status: 'active',
    },
  ],
  filters: {
    metricGroups: [{ value: 'quality', label: 'Quality', count: 1 }],
    domains: [{ value: 'Safety', label: 'Safety', count: 1 }],
    statuses: [{ value: 'active', label: 'active', count: 1 }],
  },
  selectedChain: {
    mappingId: 'hallucination_rate__hallucination_risk',
    chain: [
      { type: 'raw_signal', code: 'unsupported_claim_count', label: 'Неподтвержденные утверждения' },
      { type: 'raw_signal', code: 'answer_claim_count', label: 'Утверждения ответа' },
      { type: 'derived_signal', code: 'hallucination_rate', label: 'Уровень галлюцинаций' },
      { type: 'final_metric', code: 'hallucination_risk', label: 'Риск галлюцинаций' },
    ],
    equation: 'unsupported_claim_count / answer_claim_count',
    runExample: {
      parameters: {
        unsupported_claim_count: 7,
        answer_claim_count: 23,
      },
      value: 0.304348,
      unit: 'ratio',
    },
    thresholdBands: [
      {
        code: 'bad',
        label: 'Плохо',
        minInclusive: 0.3,
        level: 'negative',
        scoreImpactPercent: -100,
        hardGate: true,
        matched: true,
      },
    ],
    scoreImpact: {
      weight: 0.25,
      normalizedScore: 0,
      contribution: 0,
      maxContribution: 0.25,
      contributionLoss: 0.25,
      impactDelta: -0.25,
      status: 'FAIL',
    },
    meaning: 'Значение попало в критический диапазон.',
    recommendations: ['Проверить grounding.'],
  },
  pageMeta: {
    offset: 0,
    limit: 200,
    returned: 1,
    total: 1,
    hasMore: false,
  },
  summary: {
    totalMappings: 1,
    activeMappings: 1,
    hardGateMappings: 1,
    totalWeight: 0.25,
  },
};

const mockQueries = () => {
  vi.mocked(useSignalMetricMappings).mockReturnValue({
    data: mappingResponse,
    isLoading: false,
    isFetching: false,
    error: null,
    refetch: vi.fn(),
  } as unknown as ReturnType<typeof useSignalMetricMappings>);
  vi.mocked(useSignalMetricMappingFilters).mockReturnValue({
    data: mappingResponse.filters,
  } as unknown as ReturnType<typeof useSignalMetricMappingFilters>);
  vi.mocked(useEvaluationModels).mockReturnValue({
    data: [],
  } as unknown as ReturnType<typeof useEvaluationModels>);
  vi.mocked(useRawSignalRegistry).mockReturnValue({
    data: {
      items: [
        {
          id: 'signal-derived',
          code: 'hallucination_rate',
          displayName: 'Уровень галлюцинаций',
          category: 'quality',
          signalType: 'derived',
          status: 'active',
          dataType: 'decimal',
          frequency: 'per_run',
          required: true,
          derivedSignalCount: 0,
          usedInMetricsCount: 1,
          domains: ['Safety'],
          quality: { status: 'good', label: 'Good' },
        },
      ],
      sources: [],
      facets: {
        categories: [],
        domains: [],
        qualityStatuses: [],
        owners: [],
        required: [],
        usedInMetrics: [],
      },
      pageMeta: { offset: 0, limit: 100, returned: 1, total: 1, hasMore: false },
    },
  } as unknown as ReturnType<typeof useRawSignalRegistry>);
  vi.mocked(useMetricCatalogSearch).mockReturnValue({
    data: {
      items: [
        {
          id: 'metric-hallucination',
          code: 'hallucination_risk',
          name: 'Риск галлюцинаций',
          groupId: 'group-quality',
          groupCode: 'quality',
          groupName: 'Quality',
          direction: 'lower_is_better',
          active: true,
        },
      ],
      groups: [],
      facets: { statuses: [], hardGate: [], domains: [], profiles: [] },
      pageMeta: { offset: 0, limit: 100, returned: 1, total: 1, hasMore: false },
    },
  } as unknown as ReturnType<typeof useMetricCatalogSearch>);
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
      <SignalMetricMappingPage />
    </QueryClientProvider>
  );
};

describe('SignalMetricMappingPage', () => {
  afterEach(() => {
    cleanup();
    vi.clearAllMocks();
  });

  it('отображает таблицу маппингов и объяснение без действий импорта и экспорта', () => {
    mockQueries();

    renderPage();

    expect(screen.getByRole('heading', { name: 'Маппинг сигналов → метрик' })).toBeTruthy();
    expect(screen.getAllByText('unsupported_claim_count').length).toBeGreaterThan(0);
    expect(screen.getAllByText('unsupported_claim_count / answer_claim_count').length).toBeGreaterThan(0);
    expect(screen.getByText('Может провалить блокирующий порог')).toBeTruthy();
    expect(screen.queryByText(/Экспорт/i)).toBeNull();
    expect(screen.queryByText(/Импорт/i)).toBeNull();
  });

  it('добавляет маппинг через существующий API связей сигнала с метриками', async () => {
    const user = userEvent.setup();
    mockQueries();
    vi.mocked(agentOpsGovernanceApi.getRawSignalDetail).mockResolvedValue({
      metrics: [],
    } as never);
    vi.mocked(agentOpsGovernanceApi.updateSignalMetricLinks).mockResolvedValue({} as never);

    renderPage();

    await user.click(screen.getByRole('button', { name: /Добавить маппинг/ }));
    const dialog = await screen.findByRole('dialog', { name: 'Добавить маппинг' });
    await user.selectOptions(within(dialog).getByRole('combobox', { name: /^Сигнал/ }), 'signal-derived');
    await user.selectOptions(within(dialog).getByRole('combobox', { name: /^Метрика/ }), 'metric-hallucination');
    await user.click(within(dialog).getByRole('button', { name: 'Сохранить' }));

    await waitFor(() => {
      expect(agentOpsGovernanceApi.updateSignalMetricLinks).toHaveBeenCalledWith(
        'signal-derived',
        expect.objectContaining({
          links: [
            expect.objectContaining({
              metricId: 'metric-hallucination',
              role: 'primary',
              confidence: 0.95,
            }),
          ],
        })
      );
    });
  });

  it('передает пользовательские фильтры в запрос маппингов', async () => {
    const user = userEvent.setup();
    mockQueries();

    renderPage();

    await user.type(screen.getByLabelText('Поиск'), 'hallucination');
    await user.selectOptions(screen.getByLabelText('Группа метрик'), 'quality');
    await user.selectOptions(screen.getByLabelText('Домен'), 'safety');
    await user.selectOptions(screen.getByLabelText('Статус'), 'active');
    await user.click(screen.getByLabelText('Показывать неактивные'));

    await waitFor(() => {
      const lastCall = vi.mocked(useSignalMetricMappings).mock.calls.at(-1)?.[0];
      expect(lastCall).toEqual(expect.objectContaining({
        query: 'hallucination',
        metricGroup: 'quality',
        domain: 'safety',
        status: 'active',
        includeInactive: true,
        offset: 0,
        limit: 200,
        sort: 'metric',
      }));
    });
  });

  it('предзаполняет и редактирует выбранный маппинг через существующий API связей сигнала с метриками', async () => {
    const user = userEvent.setup();
    mockQueries();
    vi.mocked(agentOpsGovernanceApi.getRawSignalDetail).mockResolvedValue({
      metrics: [
        {
          metricId: 'metric-coverage',
          role: 'supporting',
          confidence: 0.8,
        },
        {
          metricId: 'metric-hallucination',
          role: 'primary',
          confidence: 0.95,
        },
      ],
    } as never);
    vi.mocked(agentOpsGovernanceApi.updateSignalMetricLinks).mockResolvedValue({} as never);

    renderPage();

    await user.click(screen.getByRole('button', { name: /Редактировать/ }));
    const dialog = await screen.findByRole('dialog', { name: 'Редактировать маппинг' });

    expect((within(dialog).getByRole('combobox', { name: /^Сигнал/ }) as HTMLSelectElement).value).toBe('signal-derived');
    expect((within(dialog).getByRole('combobox', { name: /^Метрика/ }) as HTMLSelectElement).value).toBe('metric-hallucination');

    await user.selectOptions(within(dialog).getByRole('combobox', { name: /^Роль/ }), 'supporting');
    await user.clear(within(dialog).getByLabelText('Доверие'));
    await user.type(within(dialog).getByLabelText('Доверие'), '0.7');
    await user.click(within(dialog).getByRole('button', { name: 'Сохранить' }));

    await waitFor(() => {
      expect(agentOpsGovernanceApi.updateSignalMetricLinks).toHaveBeenCalledWith(
        'signal-derived',
        expect.objectContaining({
          links: [
            expect.objectContaining({
              metricId: 'metric-coverage',
              role: 'supporting',
              confidence: 0.8,
            }),
            expect.objectContaining({
              metricId: 'metric-hallucination',
              role: 'supporting',
              confidence: 0.7,
            }),
          ],
        })
      );
    });
  });
});
