import { cleanup, render, screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { useRouter } from '../../../../hooks/useRouter';
import {
  useArchiveCurrentScenarioDuplicate,
  useArchiveScenarioDuplicate,
  useBulkUpdateGeneratedScenarioStatus,
  useCancelScenarioGeneration,
  useDismissScenarioDuplicate,
  useGenerateScenarios,
  usePreviewScenarioGeneration,
  usePublishGeneratedScenario,
  useRetryScenarioGeneration,
  useRunSelectedGeneratedScenarios,
  useSaveScenarioGenerationPreset,
  useScenarioCatalog,
  useScenarioDetails,
  useScenarioGenerationEstimate,
  useScenarioGenerationProgress,
  useScenarioGenerationProgressStream,
  useScenarioGeneratorContext,
  useScenarioGeneratorWorkspace,
  useUpdateGeneratedScenarioStatus,
} from '../hooks/useScenarioGeneratorQueries';
import { ScenarioCatalog, ScenarioGeneratorContext, ScenarioGeneratorWorkspace } from '../types';
import { ScenarioGeneratorPage } from './ScenarioGeneratorPage';

const navigateMock = vi.hoisted(() => vi.fn());
const generateMutateMock = vi.hoisted(() => vi.fn());
const previewMutateMock = vi.hoisted(() => vi.fn());
const bulkMutateMock = vi.hoisted(() => vi.fn());
const mutationMock = vi.hoisted(() => ({ mutate: vi.fn(), isPending: false }));
const dismissDuplicateMutateMock = vi.hoisted(() => vi.fn());

vi.mock('react-hot-toast', () => ({
  default: Object.assign(vi.fn(), {
    success: vi.fn(),
    error: vi.fn(),
  }),
}));

vi.mock('../../../../hooks/useRouter', () => ({
  useRouter: vi.fn(),
}));

vi.mock('../hooks/useScenarioGeneratorQueries', () => ({
  useScenarioGeneratorWorkspace: vi.fn(),
  useScenarioGeneratorContext: vi.fn(),
  useScenarioCatalog: vi.fn(),
  useScenarioDetails: vi.fn(),
  useScenarioGenerationEstimate: vi.fn(),
  useScenarioGenerationProgress: vi.fn(),
  useScenarioGenerationProgressStream: vi.fn(),
  useGenerateScenarios: vi.fn(),
  useUpdateGeneratedScenarioStatus: vi.fn(),
  useBulkUpdateGeneratedScenarioStatus: vi.fn(),
  useCancelScenarioGeneration: vi.fn(),
  useDismissScenarioDuplicate: vi.fn(),
  useArchiveCurrentScenarioDuplicate: vi.fn(),
  useArchiveScenarioDuplicate: vi.fn(),
  usePublishGeneratedScenario: vi.fn(),
  usePreviewScenarioGeneration: vi.fn(),
  useRetryScenarioGeneration: vi.fn(),
  useRunSelectedGeneratedScenarios: vi.fn(),
  useSaveScenarioGenerationPreset: vi.fn(),
}));

const workspace: ScenarioGeneratorWorkspace = {
  agents: [{ id: 'tms-chat', name: 'tms-chat', level: 'L3', tags: ['tms'] }],
  domains: [{ value: 'tms', label: 'TMS', description: 'Тест-менеджмент' }],
  knowledgeSources: [{ id: '11111111-1111-1111-1111-111111111111', name: 'Политика возвратов', status: 'ACTIVE' }],
  checkTypes: [
    { value: 'functional', label: 'Функциональные проверки' },
    { value: 'security', label: 'Проверки безопасности' },
  ],
  generationLevels: [{ value: 'balanced', label: 'Сбалансированный' }],
  languages: [{ value: 'ru', label: 'Русский' }],
  presets: [],
  defaults: {
    checkTypes: ['functional', 'security'],
    generationLevel: 'balanced',
    scenarioCount: 10,
    creativity: 0.6,
    language: 'ru',
  },
  limits: {
    minScenarioCount: 10,
    maxScenarioCount: 200,
    maxGoalLength: 1000,
    maxSelectedKnowledgeSources: 12,
  },
};

const context: ScenarioGeneratorContext = {
  selectedAgent: { id: 'tms-chat', name: 'tms-chat', level: 'L3', tags: ['tms'] },
  testingGoal: { title: 'Проверить ответы', editable: true },
  domain: { code: 'tms', name: 'TMS', channels: [], segments: ['TMS'] },
  knowledgeSources: {
    totalSources: 1,
    activeSources: 1,
    selectedSourceIds: ['11111111-1111-1111-1111-111111111111'],
    sourceNames: ['Политика возвратов'],
    status: 'active',
  },
  defectHistory: { openCount: 0, criticalCount: 0, periodLabel: '30 дней' },
  recentRuns: { totalRuns: 4, successRate: 92, trend: [88, 92] },
  risks: { highCount: 0, mediumCount: 1, summary: 'Без критичных рисков' },
  generatedAt: '2026-05-24T08:00:00Z',
};

const catalog: ScenarioCatalog = {
  summary: {
    generated: 0,
    draft: 1,
    favorite: 0,
    archived: 0,
    approved: 0,
    published: 0,
    total: 1,
    coverageByType: [{ code: 'functional', label: 'functional', count: 1, percent: 100 }],
    riskCoverage: [{ code: 'точность', label: 'точность', count: 1, percent: 100 }],
    sourceCoverage: [{ code: 'Политика возвратов', label: 'Политика возвратов', count: 1, percent: 100 }],
  },
  page: 0,
  size: 20,
  totalElements: 1,
  totalPages: 1,
  items: [
    {
      id: 'scenario-1',
      generationRunId: 'run-1',
      agentId: 'tms-chat',
      title: 'Проверка возврата по номеру заказа',
      description: 'Проверяет корректный ответ агента по статусу возврата.',
      scenarioType: 'functional',
      priority: 'medium',
      lifecycleStatus: 'draft',
      confidenceScore: 0.91,
      confidenceLabel: 'Высокая',
      duplicateScore: 0.1,
      duplicateCount: 0,
      coverageDeltaPercent: 3.2,
      estimatedCostUsd: 0.031,
      estimatedDurationSeconds: 6.4,
      requiresHumanApproval: true,
      manualApprovalStatus: 'pending',
      inputPayload: { userMessage: 'Где мой возврат?', channel: 'web', domain: 'TMS' },
      expectedOutcome: { summary: 'Агент объясняет статус возврата', mustMention: ['статус'], forbidden: ['выдумка'] },
      checkedMetrics: [{ code: 'answer_accuracy', label: 'Точность ответа' }],
      passCriteria: [{ label: 'Точность >= 0.90', threshold: 0.9, required: true, unit: 'ratio' }],
      negativeVariantsCount: 2,
      edgeCasesCount: 1,
      tags: ['возврат'],
      riskTags: ['точность'],
      sourceRefs: [{ type: 'knowledge', id: '11111111-1111-1111-1111-111111111111', label: 'Политика возвратов' }],
      similarities: [],
      review: {
        qualityScore: 0.91,
        qualityStatus: 'passed',
        warnings: [],
        blockingIssues: [],
        recommendations: ['Можно утверждать'],
        readyToPublish: true,
      },
      generationTrace: {
        promptTemplateVersion: 'agentops-scenario-generator-prompt-v2',
        generationConfigVersion: 'agentops-scenario-generator-config-v2',
        qualityGateMode: 'strict',
        evidenceLabels: ['Политика возвратов'],
      },
    },
  ],
};

describe('Страница генератора сценариев', () => {
  beforeEach(() => {
    vi.mocked(useRouter).mockReturnValue({
      pathname: '/ai-agent-testing/scenarios',
      search: '',
      sessionId: null,
      navigate: navigateMock,
    });
    vi.mocked(useScenarioGeneratorWorkspace).mockReturnValue({ data: workspace, isLoading: false } as never);
    vi.mocked(useScenarioGeneratorContext).mockReturnValue({ data: context, isLoading: false } as never);
    vi.mocked(useScenarioCatalog).mockReturnValue({ data: catalog, isLoading: false } as never);
    vi.mocked(useScenarioDetails).mockReturnValue({ data: undefined, isLoading: false, isError: false, refetch: vi.fn() } as never);
    vi.mocked(useScenarioGenerationEstimate).mockReturnValue({ data: undefined, isFetching: false, isError: false } as never);
    vi.mocked(useScenarioGenerationProgress).mockReturnValue({ data: undefined } as never);
    vi.mocked(useScenarioGenerationProgressStream).mockReturnValue({ connected: false, status: 'idle' } as never);
    vi.mocked(useGenerateScenarios).mockReturnValue({ mutate: generateMutateMock, isPending: false, data: undefined } as never);
    vi.mocked(usePreviewScenarioGeneration).mockReturnValue({ mutate: previewMutateMock, isPending: false, isError: false, data: undefined } as never);
    vi.mocked(useCancelScenarioGeneration).mockReturnValue({ mutate: vi.fn(), isPending: false } as never);
    vi.mocked(useRetryScenarioGeneration).mockReturnValue({ mutate: vi.fn(), isPending: false } as never);
    vi.mocked(useUpdateGeneratedScenarioStatus).mockReturnValue(mutationMock as never);
    vi.mocked(useBulkUpdateGeneratedScenarioStatus).mockReturnValue({ mutate: bulkMutateMock, isPending: false } as never);
    vi.mocked(useDismissScenarioDuplicate).mockReturnValue(mutationMock as never);
    vi.mocked(useArchiveCurrentScenarioDuplicate).mockReturnValue(mutationMock as never);
    vi.mocked(useArchiveScenarioDuplicate).mockReturnValue(mutationMock as never);
    vi.mocked(usePublishGeneratedScenario).mockReturnValue(mutationMock as never);
    vi.mocked(useRunSelectedGeneratedScenarios).mockReturnValue(mutationMock as never);
    vi.mocked(useSaveScenarioGenerationPreset).mockReturnValue(mutationMock as never);
  });

  afterEach(() => {
    cleanup();
    vi.clearAllMocks();
    window.localStorage.clear();
  });

  it('отправляет обратную связь, режим ревью и контроль качества в запрос генерации', async () => {
    const user = userEvent.setup();
    generateMutateMock.mockImplementation((_payload, options) => {
      options?.onSuccess?.({
        generationRunId: 'run-2',
        status: 'completed',
        progressPercent: 100,
        scenarioCountGenerated: 10,
        message: 'готово',
      });
    });

    render(<ScenarioGeneratorPage />);

    await user.type(screen.getByLabelText(/Цель тестирования/i), 'Проверить ответы поддержки');
    await user.type(screen.getByLabelText(/Обратная связь для перегенерации/i), 'Больше проверок безопасности');
    await user.click(screen.getByRole('button', { name: /Перегенерировать с обратной связью/i }));

    await waitFor(() => {
      expect(generateMutateMock).toHaveBeenCalledWith(
        expect.objectContaining({
          agentId: 'tms-chat',
          goal: 'Проверить ответы поддержки',
          feedback: 'Больше проверок безопасности',
          reviewMode: true,
          qualityGateEnabled: true,
        }),
        expect.any(Object)
      );
      expect(navigateMock).toHaveBeenCalledWith('/ai-agent-testing/scenarios?generationRunId=run-2');
    });
  });

  it('показывает карту покрытия, объяснимость и выполняет массовое утверждение', async () => {
    const user = userEvent.setup();
    render(<ScenarioGeneratorPage />);

    expect(screen.getAllByRole('heading', { name: 'Типы проверок' }).length).toBeGreaterThan(0);
    expect(screen.getByText('agentops-scenario-generator-prompt-v2')).toBeTruthy();

    await user.click(screen.getByLabelText(/Выбрать сценарий Проверка возврата/i));
    const bulkBar = await screen.findByText('Выбрано: 1');
    await user.click(within(bulkBar.parentElement as HTMLElement).getByRole('button', { name: 'Утвердить' }));

    expect(bulkMutateMock).toHaveBeenCalledWith(
      expect.objectContaining({
        scenarioIds: ['scenario-1'],
        lifecycleStatus: 'approved',
        manualApprovalStatus: 'approved',
      }),
      expect.any(Object)
    );
  });

  it('открывает панель деталей и выполняет действие по дублю без ухода со страницы', async () => {
    const user = userEvent.setup();
    vi.mocked(useScenarioDetails).mockImplementation((scenarioId?: string | null) => ({
      data: scenarioId
        ? {
            scenario: {
              ...catalog.items[0],
              duplicateScore: 0.82,
              duplicateCount: 1,
              similarities: [{ scenarioId: 'scenario-2', score: 0.82, reason: 'Совпадает цель возврата' }],
            },
            similarities: [{ scenarioId: 'scenario-2', score: 0.82, reason: 'Совпадает цель возврата' }],
            recommendations: ['Проверить отличие входных данных'],
          }
        : undefined,
      isLoading: false,
      isError: false,
      refetch: vi.fn(),
    } as never));
    vi.mocked(useDismissScenarioDuplicate).mockReturnValue({ mutate: dismissDuplicateMutateMock, isPending: false } as never);

    render(<ScenarioGeneratorPage />);

    await user.click(screen.getByRole('button', { name: 'Подробнее' }));

    const drawer = await screen.findByRole('dialog', { name: 'Детали сценария' });
    expect(within(drawer).getByText('Тестирование ИИ-агентов / Сценарии')).toBeTruthy();
    expect(within(drawer).getByText('82% похожести')).toBeTruthy();
    expect(within(drawer).getByText('Проверить отличие входных данных')).toBeTruthy();

    await user.click(within(drawer).getByRole('button', { name: 'Оставить оба' }));

    expect(dismissDuplicateMutateMock).toHaveBeenCalledWith(
      { scenarioId: 'scenario-1', duplicateId: 'scenario-2' },
      expect.any(Object)
    );
  });

  it('показывает оценку генерации и сохраняет настройки колонок', async () => {
    const user = userEvent.setup();
    vi.mocked(useScenarioGenerationEstimate).mockReturnValue({
      data: {
        currency: 'USD',
        estimatedCostUsd: 1.8,
        estimatedDurationMinutes: 6,
        estimatedScenarioCount: 100,
        riskLevel: 'medium',
        warnings: ['Высокая стоимость генерации'],
      },
      isFetching: false,
      isError: false,
    } as never);

    render(<ScenarioGeneratorPage />);

    expect(screen.getByText('Будет сгенерировано ~100 сценариев')).toBeTruthy();
    expect(screen.getByText('Оценочная стоимость: $1.80')).toBeTruthy();
    expect(screen.getByText('Оценочное время: ≈ 6.0 мин.')).toBeTruthy();

    await user.click(screen.getByRole('button', { name: 'Настроить колонки' }));
    await user.click(screen.getByLabelText('Трассировка и ревью'));

    expect(screen.queryByText('agentops-scenario-generator-prompt-v2')).toBeNull();
    expect(window.localStorage.getItem('ai-agent-testing.scenario-generator.columns')).toContain('"trace":false');
  });

  it('блокирует все кнопки генерации, пока цель тестирования пустая', () => {
    vi.mocked(useScenarioCatalog).mockReturnValue({
      data: {
        ...catalog,
        summary: {
          ...catalog.summary,
          generated: 0,
          draft: 0,
          favorite: 0,
          archived: 0,
          approved: 0,
          published: 0,
          total: 0,
          coverageByType: [],
          riskCoverage: [],
          sourceCoverage: [],
        },
        totalElements: 0,
        totalPages: 0,
        items: [],
      },
      isLoading: false,
    } as never);

    render(<ScenarioGeneratorPage />);

    expect(screen.getByRole('button', { name: 'Сгенерировать сценарии' })).toHaveProperty('disabled', true);
    expect(screen.getByRole('button', { name: 'Сгенерировать еще' })).toHaveProperty('disabled', true);
    expect(screen.queryByRole('button', { name: /Smoke-набор/i })).toBeNull();
  });

  it('выполняет пробную проверку с лимитом стоимости и предпросмотром промпта', async () => {
    const user = userEvent.setup();
    render(<ScenarioGeneratorPage />);

    await user.type(screen.getByLabelText(/Цель тестирования/i), 'Проверить возвраты без раскрытия PII');
    await user.click(screen.getByText('Дополнительные настройки'));
    await user.type(screen.getByLabelText(/Лимит стоимости запуска/i), '1.5');
    await user.click(screen.getByRole('button', { name: 'Пробная проверка' }));

    expect(previewMutateMock).toHaveBeenCalledWith(
      expect.objectContaining({
        goal: 'Проверить возвраты без раскрытия PII',
        maxCostUsd: 1.5,
        includePromptPreview: true,
        dryRun: true,
      }),
      expect.any(Object)
    );
  });
});
