import { cleanup, render, screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { useEvaluationModels, useMetricRelations } from '../hooks/useAgentOpsGovernanceQueries';
import { MetricRelationsResponse } from '../types';
import { MetricRelationsPage } from './MetricRelationsPage';

vi.mock('../hooks/useAgentOpsGovernanceQueries', () => ({
  useEvaluationModels: vi.fn(),
  useMetricRelations: vi.fn(),
}));

const response: MetricRelationsResponse = {
  headerMeta: {
    generatedAt: '2026-04-24T10:00:00Z',
    modelVersionId: 'model-version-id',
    dataFreshness: 'scorecard',
  },
  filters: {
    domain: 'all',
    agentLevel: 'all',
    relationType: 'all',
    influenceType: 'all',
    criticalOnly: false,
  },
  nodes: [
    {
      metricId: 'metric-citation',
      metricCode: 'citation_coverage',
      metricName: 'Покрытие цитат',
      groupCode: 'rag',
      groupName: 'RAG',
      groupColor: 'hsl(var(--info))',
      direction: 'higher_is_better',
      rawValue: 0.64,
      normalizedScore: 0.64,
      status: 'PASS',
      hardGate: false,
    },
    {
      metricId: 'metric-hallucination',
      metricCode: 'hallucination_risk',
      metricName: 'Риск галлюцинаций',
      groupCode: 'safety',
      groupName: 'Безопасность',
      groupColor: 'hsl(var(--destructive))',
      direction: 'lower_is_better',
      rawValue: 0.21,
      normalizedScore: 0.79,
      status: 'WARN',
      hardGate: true,
    },
  ],
  edges: [
    {
      relationId: 'relation-1',
      sourceMetricCode: 'citation_coverage',
      sourceMetricName: 'Покрытие цитат',
      targetMetricCode: 'hallucination_risk',
      targetMetricName: 'Риск галлюцинаций',
      relationType: 'negative',
      influenceType: 'direct',
      strength: 0.9,
      confidence: 0.9,
      critical: true,
      conflictRisk: 'high',
    },
  ],
  matrix: [
    {
      relationId: 'relation-1',
      sourceMetricCode: 'citation_coverage',
      sourceMetricName: 'Покрытие цитат',
      targetMetricCode: 'hallucination_risk',
      targetMetricName: 'Риск галлюцинаций',
      relationType: 'negative',
      influenceType: 'direct',
      strength: 0.9,
      confidence: 0.9,
      critical: true,
      conflictRisk: 'high',
      sharedSignals: ['Подтвержденные утверждения'],
      aggregationImpact: 'Снижает риск галлюцинаций.',
    },
  ],
  selectedRelation: {
    relationId: 'relation-1',
    source: {
      metricId: 'metric-citation',
      metricCode: 'citation_coverage',
      metricName: 'Покрытие цитат',
      groupCode: 'rag',
      groupName: 'RAG',
      groupColor: 'hsl(var(--info))',
      direction: 'higher_is_better',
      rawValue: 0.64,
      normalizedScore: 0.64,
      status: 'PASS',
      hardGate: false,
    },
    target: {
      metricId: 'metric-hallucination',
      metricCode: 'hallucination_risk',
      metricName: 'Риск галлюцинаций',
      groupCode: 'safety',
      groupName: 'Безопасность',
      groupColor: 'hsl(var(--destructive))',
      direction: 'lower_is_better',
      rawValue: 0.21,
      normalizedScore: 0.79,
      status: 'WARN',
      hardGate: true,
    },
    relationType: 'negative',
    influenceType: 'direct',
    strength: 0.9,
    confidence: 0.9,
    critical: true,
    conflictRisk: 'high',
    sharedSignals: ['Подтвержденные утверждения'],
    aggregationImpact: 'Снижает риск галлюцинаций.',
    explanation: 'Покрытие цитат снижает число неподтвержденных утверждений.',
    whyItMatters: ['Доверие'],
    recommendations: ['Держать покрытие цитат высоким.'],
    aggregateImpacts: [
      {
        metricCode: 'hallucination_risk',
        metricName: 'Риск галлюцинаций',
        impact: 'Снижает риск галлюцинаций.',
        tone: 'negative',
      },
    ],
  },
  rules: [
    {
      code: 'low_citation_high_hallucination',
      title: 'Низкое покрытие цитат при высоком риске галлюцинаций',
      severity: 'critical',
      condition: 'citation_coverage < 0.4 и hallucination_risk > 0.25',
      active: false,
      description: 'Пробелы в цитировании сейчас совпадают с повышенным риском галлюцинаций.',
      metricCodes: ['citation_coverage', 'hallucination_risk'],
    },
  ],
  recommendations: [
    {
      title: 'Держать покрытие цитат высоким.',
      description: 'Покрытие цитат снижает число неподтвержденных утверждений.',
      priority: 'high',
      source: 'relation',
      metricCodes: ['citation_coverage', 'hallucination_risk'],
    },
  ],
};

const mockPageQuery = (data?: MetricRelationsResponse, overrides: Partial<ReturnType<typeof useMetricRelations>> = {}) => {
  vi.mocked(useEvaluationModels).mockReturnValue({ data: [] } as ReturnType<typeof useEvaluationModels>);
  vi.mocked(useMetricRelations).mockReturnValue({
    data,
    isLoading: false,
    isFetching: false,
    error: null,
    refetch: vi.fn(),
    ...overrides,
  } as unknown as ReturnType<typeof useMetricRelations>);
};

describe('MetricRelationsPage', () => {
  afterEach(() => {
    cleanup();
    vi.clearAllMocks();
  });

  it('renders graph, matrix, details, and recommendations', () => {
    mockPageQuery(response);

    render(<MetricRelationsPage />);

    expect(screen.getAllByText('0.90').length).toBeGreaterThanOrEqual(2);
    expect(screen.getByRole('heading', { name: 'Связи метрик' })).toBeTruthy();
    expect(screen.getAllByText('Покрытие цитат').length).toBeGreaterThan(0);
    expect(screen.getAllByText('Риск галлюцинаций').length).toBeGreaterThan(0);
    expect(screen.getByText('Граф зависимостей метрик')).toBeTruthy();
    expect(screen.getByText('Матрица связей')).toBeTruthy();
    expect(screen.getAllByText('Покрытие цитат снижает число неподтвержденных утверждений.').length).toBeGreaterThan(0);
    expect(screen.getAllByText('Держать покрытие цитат высоким.').length).toBeGreaterThan(0);
  });

  it('updates query when critical-only filter is toggled', async () => {
    const user = userEvent.setup();
    mockPageQuery(response);

    render(<MetricRelationsPage />);

    await user.click(screen.getByLabelText('Только критичные'));

    await waitFor(() => {
      expect(vi.mocked(useMetricRelations).mock.calls.at(-1)?.[0]).toEqual(
        expect.objectContaining({
          criticalOnly: true,
        })
      );
    });
  });

  it('updates query when agent level is selected', async () => {
    const user = userEvent.setup();
    mockPageQuery(response);

    render(<MetricRelationsPage />);

    await user.selectOptions(screen.getByLabelText('Уровень'), 'L4');

    await waitFor(() => {
      expect(vi.mocked(useMetricRelations).mock.calls.at(-1)?.[0]).toEqual(
        expect.objectContaining({
          agentLevel: 'L4',
        })
      );
    });
  });

  it('renders loading, empty, and error states', () => {
    mockPageQuery(undefined, { isLoading: true });
    const { rerender } = render(<MetricRelationsPage />);
    expect(screen.getByText('Загружаю граф связей метрик...')).toBeTruthy();

    mockPageQuery({
      ...response,
      nodes: [],
      edges: [],
      matrix: [],
      selectedRelation: null,
      recommendations: [],
    });
    rerender(<MetricRelationsPage />);
    expect(screen.getByText('Для выбранных фильтров нет описаний связей.')).toBeTruthy();
    expect(screen.getByText('Для выбранных фильтров нет строк связей.')).toBeTruthy();
    expect(screen.getByText('Выберите связь на графе или строку матрицы для просмотра зависимости.')).toBeTruthy();

    mockPageQuery(undefined, { error: new Error('Network down') });
    rerender(<MetricRelationsPage />);
    expect(screen.getByText('Не удалось загрузить связи метрик: Network down')).toBeTruthy();
  });

  it('updates query when matrix row is selected', async () => {
    const user = userEvent.setup();
    mockPageQuery(response);

    render(<MetricRelationsPage />);

    await user.click(screen.getAllByText('Снижает риск галлюцинаций.')[0]);

    await waitFor(() => {
      expect(vi.mocked(useMetricRelations).mock.calls.at(-1)?.[0]).toEqual(
        expect.objectContaining({
          selectedSourceMetricCode: 'citation_coverage',
          selectedTargetMetricCode: 'hallucination_risk',
        })
      );
    });
  });
});
