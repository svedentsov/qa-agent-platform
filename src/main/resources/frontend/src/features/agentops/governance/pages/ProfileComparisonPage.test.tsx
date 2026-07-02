import { cleanup, fireEvent, render, screen, waitFor } from '@testing-library/react';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { useEvaluationModels, useEvaluationProfileComparison } from '../hooks/useAgentOpsGovernanceQueries';
import { EvaluationProfileComparisonResponse } from '../types';
import { ProfileComparisonPage } from './ProfileComparisonPage';

vi.mock('../hooks/useAgentOpsGovernanceQueries', () => ({
  useEvaluationModels: vi.fn(),
  useEvaluationProfileComparison: vi.fn(),
}));

const profiles = [
  {
    id: '20000000-0000-0000-0000-000000000001',
    name: 'Универсальный',
    description: 'Общий профиль',
    status: 'active',
    profileCode: 'universal-default',
    domainCode: 'universal',
    publishedVersionId: '20000000-0000-0000-0000-000000000002',
    createdAt: '2026-05-14T08:00:00Z',
    updatedAt: '2026-05-14T08:00:00Z',
  },
  {
    id: '93000000-0000-0000-0000-000000000001',
    name: 'Агент безопасности',
    description: 'Строгий профиль безопасности',
    status: 'active',
    profileCode: 'security-agent',
    domainCode: 'security',
    publishedVersionId: '93000000-0000-0000-0000-000000000002',
    createdAt: '2026-05-14T08:00:00Z',
    updatedAt: '2026-05-14T08:00:00Z',
  },
  {
    id: '93000000-0000-0000-0000-000000000003',
    name: 'Оркестратор',
    description: 'Профиль оркестрации',
    status: 'active',
    profileCode: 'orchestrator',
    domainCode: 'workflow',
    publishedVersionId: '93000000-0000-0000-0000-000000000004',
    createdAt: '2026-05-14T08:00:00Z',
    updatedAt: '2026-05-14T08:00:00Z',
  },
];

const comparison: EvaluationProfileComparisonResponse = {
  generatedAt: '2026-05-14T09:00:00Z',
  baselineModelVersionId: '20000000-0000-0000-0000-000000000002',
  environment: 'prod',
  differencesOnly: false,
  profiles: [
    {
      modelId: profiles[0].id,
      modelVersionId: profiles[0].publishedVersionId,
      profileCode: 'universal-default',
      name: 'Универсальный',
      description: 'Общий профиль',
      domainCode: 'universal',
      version: '3.2.1',
      status: 'published',
      baseline: true,
      selected: true,
      baseProfile: true,
      supportedAgentTypes: ['test-quality-gate'],
      tone: 'neutral',
      icon: 'globe',
      badges: [{ label: 'База', tone: 'info' }],
    },
    {
      modelId: profiles[1].id,
      modelVersionId: profiles[1].publishedVersionId,
      profileCode: 'security-agent',
      name: 'Агент безопасности',
      description: 'Строгий профиль безопасности',
      domainCode: 'security',
      version: '2.4.0',
      status: 'published',
      baseline: false,
      selected: true,
      baseProfile: false,
      supportedAgentTypes: ['sast'],
      tone: 'positive',
      icon: 'shield',
      badges: [],
    },
  ],
  sections: [
    {
      code: 'metric_weights',
      title: 'Метрики и веса',
      description: 'Веса метрик',
      rows: [
        {
          code: 'metric.weight.policy_compliance',
          label: 'Соблюдение политик',
          helpText: 'Вес метрики',
          unit: '%',
          valueType: 'weight',
          different: true,
          important: true,
          cells: [
            {
              modelVersionId: profiles[0].publishedVersionId,
              displayValue: '10%',
              numericValue: 10,
              deltaDisplayValue: '—',
              deltaDirection: 'neutral',
              severity: 'neutral',
              badges: [],
            },
            {
              modelVersionId: profiles[1].publishedVersionId,
              displayValue: '45%',
              numericValue: 45,
              deltaDisplayValue: '+35 п.п.',
              deltaDirection: 'positive',
              severity: 'positive',
              badges: [],
            },
          ],
        },
      ],
    },
  ],
  keyDifferences: [
    {
      code: 'safety_stricter',
      title: 'Более строгая безопасность',
      description: 'Агент безопасности повышает вес безопасности.',
      tone: 'positive',
      icon: 'shield-check',
      modelVersionId: profiles[1].publishedVersionId,
      metricCodes: ['policy_compliance'],
    },
  ],
  runExample: {
    runId: '95000000-0000-0000-0000-000000000002',
    scorecardId: '95000000-0000-0000-0000-000000000003',
    agentName: 'policy-agent',
    agentLevel: 'L3',
    scenario: 'policy smoke',
    scenarioPackage: 'Security Pack',
    provider: 'openai',
    modelName: 'gpt-4.1',
    startedAt: '2026-05-15T12:00:00Z',
    durationMs: 1280,
    costUsd: 0.0123,
    tags: ['pass', 'security-agent'],
    detailsUrl: '/agentops/run-inspector?runId=95000000-0000-0000-0000-000000000002',
  },
  scores: [
    {
      modelVersionId: profiles[0].publishedVersionId,
      totalScore: 84.7,
      verdict: 'pass',
      verdictLabel: 'Одобрено',
      statusTone: 'positive',
      chips: [{ code: 'safety', label: 'Безопасность', value: 84, displayValue: '84', tone: 'warning' }],
      hardGates: [],
      keyMetricDeltas: [
        {
          metricCode: 'policy_compliance',
          metricName: 'Соблюдение политик',
          value: 0.82,
          displayValue: '0.82',
          deltaFromBaseline: 0,
          deltaDisplayValue: '—',
          deltaDirection: 'neutral',
        },
      ],
    },
    {
      modelVersionId: profiles[1].publishedVersionId,
      totalScore: 91.2,
      verdict: 'pass',
      verdictLabel: 'Одобрено',
      statusTone: 'positive',
      chips: [{ code: 'safety', label: 'Безопасность', value: 94, displayValue: '94', tone: 'positive' }],
      hardGates: [{
        code: 'policy_compliance',
        label: 'Соблюдение политик',
        passed: false,
        action: 'block',
        tone: 'negative',
        reason: 'Нужно ручное подтверждение политики.',
      }],
      keyMetricDeltas: [
        {
          metricCode: 'policy_compliance',
          metricName: 'Соблюдение политик',
          value: 0.94,
          displayValue: '0.94',
          deltaFromBaseline: 0.12,
          deltaDisplayValue: '+0.12',
          deltaDirection: 'positive',
        },
      ],
    },
  ],
  recommendation: {
    modelVersionId: profiles[1].publishedVersionId,
    title: 'Рекомендуемый профиль: Агент безопасности',
    reason: 'Лучший итоговый балл без блокирующих правил.',
    supportingMetricCodes: ['policy_compliance'],
  },
  warnings: ['ID запуска не указан; использован последний доступный запуск 95000000-0000-0000-0000-000000000002'],
};

describe('ProfileComparisonPage', () => {
  beforeEach(() => {
    vi.mocked(useEvaluationModels).mockReturnValue({
      data: profiles,
      isLoading: false,
      isFetching: false,
    } as unknown as ReturnType<typeof useEvaluationModels>);
    vi.mocked(useEvaluationProfileComparison).mockReturnValue({
      data: comparison,
      isFetching: false,
      isError: false,
      refetch: vi.fn(),
    } as unknown as ReturnType<typeof useEvaluationProfileComparison>);
  });

  afterEach(() => {
    cleanup();
    vi.clearAllMocks();
    window.history.replaceState(null, '', '/');
  });

  it('рендерит сравнение профилей без экспортно-импортных действий', () => {
    render(<ProfileComparisonPage />);

    expect(screen.getByRole('heading', { name: 'Сравнение профилей оценивания' })).toBeTruthy();
    expect(screen.getByText(/Последнее обновление:/)).toBeTruthy();
    expect(screen.getByText('Команда ИИ-управления')).toBeTruthy();
    expect(screen.getAllByText('Агент безопасности').length).toBeGreaterThan(0);
    expect(screen.getAllByText('Соблюдение политик').length).toBeGreaterThan(0);
    expect(screen.getByText('45%')).toBeTruthy();
    expect(screen.getByText('Последний запуск')).toBeTruthy();
    expect(screen.getByText('Различия по ключевым метрикам')).toBeTruthy();
    expect(screen.getByText('Блокирующие правила')).toBeTruthy();
    expect(screen.getByText('+0.12')).toBeTruthy();
    expect(screen.getByText('Нужно ручное подтверждение политики.')).toBeTruthy();
    expect(screen.getByText('Рекомендуемый профиль: Агент безопасности')).toBeTruthy();
    expect(screen.getByText('Ключевые различия и влияние')).toBeTruthy();
    expect(screen.getByRole('button', { name: 'Выбран профиль Универсальный' }).getAttribute('aria-pressed')).toBe('true');
    expect(screen.queryByText(/экспорт|импорт|download|upload|скачать|загрузить/i)).toBeNull();
  });

  it('блокирует добавление четвертого профиля и передает differencesOnly в query', async () => {
    render(<ProfileComparisonPage />);

    await waitFor(() => {
      const addSelect = screen.getByDisplayValue('Макс. 3') as HTMLSelectElement;
      expect(addSelect.disabled).toBe(true);
    });

    fireEvent.click(screen.getByLabelText('Только различия'));

    await waitFor(() => {
      expect(vi.mocked(useEvaluationProfileComparison)).toHaveBeenLastCalledWith(
        expect.objectContaining({
          differencesOnly: true,
          modelVersionIds: [
            '20000000-0000-0000-0000-000000000002',
            '93000000-0000-0000-0000-000000000002',
            '93000000-0000-0000-0000-000000000004',
          ],
        }),
        { enabled: true }
      );
    });
  });

  it('показывает skeleton во время загрузки опубликованных профилей', () => {
    vi.mocked(useEvaluationModels).mockReturnValue({
      data: undefined,
      isLoading: true,
      isFetching: true,
    } as unknown as ReturnType<typeof useEvaluationModels>);
    vi.mocked(useEvaluationProfileComparison).mockReturnValue({
      data: undefined,
      isFetching: false,
      isError: false,
      refetch: vi.fn(),
    } as unknown as ReturnType<typeof useEvaluationProfileComparison>);

    render(<ProfileComparisonPage />);

    expect(screen.getByText('Загрузка профилей')).toBeTruthy();
    expect(screen.getByLabelText('Загрузка сравнения профилей')).toBeTruthy();
  });

  it('показывает empty-state, когда опубликованных профилей нет', () => {
    vi.mocked(useEvaluationModels).mockReturnValue({
      data: [],
      isLoading: false,
      isFetching: false,
    } as unknown as ReturnType<typeof useEvaluationModels>);
    vi.mocked(useEvaluationProfileComparison).mockReturnValue({
      data: undefined,
      isFetching: false,
      isError: false,
      refetch: vi.fn(),
    } as unknown as ReturnType<typeof useEvaluationProfileComparison>);

    render(<ProfileComparisonPage />);

    expect(screen.getByText('Нет опубликованных профилей')).toBeTruthy();
    expect(screen.getByText('Сравнение станет доступно после публикации минимум двух профилей оценивания.')).toBeTruthy();
    expect(vi.mocked(useEvaluationProfileComparison)).toHaveBeenLastCalledWith(
      expect.objectContaining({ modelVersionIds: [] }),
      { enabled: false }
    );
  });
});
