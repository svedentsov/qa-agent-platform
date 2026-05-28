import { cleanup, fireEvent, render, screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { useRouter } from '../../../../hooks/useRouter';
import {
  useCreateScenarioDraft,
  useLaunchScenario,
  useRebuildScenarioRunSteps,
  useScenarioBuilderDraft,
  useScenarioBuilderWorkspace,
  useScenarioDraftOverview,
  useScenarioEstimate,
  useScenarioPreview,
  useScenarioRuntimeAudit,
  useScenarioRunDiagnostics,
  useScenarioRunOverview,
  useScenarioRunSteps,
  useScenarioRunStepStream,
  useScenarioSimulation,
  useUpdateScenarioDraft,
} from '../hooks/useScenarioBuilderQueries';
import { ScenarioBuilderPage } from './ScenarioBuilderPage';

vi.mock('react-hot-toast', () => ({
  default: {
    success: vi.fn(),
    error: vi.fn(),
  },
}));

vi.mock('../../../../hooks/useRouter', () => ({
  useRouter: vi.fn(),
}));

vi.mock('../hooks/useScenarioBuilderQueries', () => ({
  useCreateScenarioDraft: vi.fn(),
  useLaunchScenario: vi.fn(),
  useRebuildScenarioRunSteps: vi.fn(),
  useScenarioBuilderDraft: vi.fn(),
  useScenarioBuilderWorkspace: vi.fn(),
  useScenarioDraftOverview: vi.fn(),
  useScenarioEstimate: vi.fn(),
  useScenarioPreview: vi.fn(),
  useScenarioRuntimeAudit: vi.fn(),
  useScenarioRunDiagnostics: vi.fn(),
  useScenarioRunOverview: vi.fn(),
  useScenarioRunSteps: vi.fn(),
  useScenarioRunStepStream: vi.fn(),
  useScenarioSimulation: vi.fn(),
  useUpdateScenarioDraft: vi.fn(),
}));

const plannedSteps = [
  {
    stepKey: 'data_preparation',
    order: 1,
    title: 'Подготовка данных',
    description: 'Загрузка датасета',
    status: 'PENDING',
    colorToken: 'blue',
    badge: '10 примеров',
    expectedEventTypes: ['user_input'],
    actualEventTypes: [],
    required: true,
  },
  {
    stepKey: 'agent_execution',
    order: 2,
    title: 'Запуск агента',
    description: 'Отправка запросов агенту',
    status: 'PENDING',
    colorToken: 'green',
    badge: 'Последовательно',
    expectedEventTypes: ['agent_start'],
    actualEventTypes: [],
    required: true,
  },
];

const runtimeSteps = [
  {
    ...plannedSteps[0],
    id: 'step-1',
    runId: 'run-1',
    status: 'DONE',
    actualEventTypes: ['user_input'],
    badge: '1 событий',
  },
];

const workspace = {
  agents: [{ id: 'agent-1', name: 'Тестовый агент', level: 'L3', category: 'Тестирование', tags: [] }],
  agentLevels: [{ value: 'L3', label: 'L3', description: 'Специалист' }],
  models: [{ id: 'model-1', name: 'gpt-test', provider: 'OpenAI', available: true, inputUsdPerMillionTokens: 1, outputUsdPerMillionTokens: 2 }],
  promptVersions: [{ id: 'prompt-1', label: 'Основной профиль', active: true, status: 'active' }],
  baselineOptions: [{ id: 'scorecard-1', runId: 'run-1', label: 'Эталон 0,91', score: 0.91, verdict: 'PASS' }],
  datasets: [{ id: 'dataset-1', packageCode: 'pkg-1', name: 'Checkout dataset', sampleCount: 10 }],
  knowledgeSources: [],
  checkTypes: [{ value: 'functional', label: 'Функциональная', description: 'Функциональная проверка' }],
  qualityThresholdDefaults: {
    functional: 90,
    regression: 90,
    security: 90,
    performance: 90,
    rag: 90,
    contract: 90,
  },
  criterionTemplates: [
    {
      checkType: 'functional',
      code: 'functional_accuracy',
      name: 'Точность',
      description: 'Корректность результата относительно ожидаемого ответа.',
      metricCode: 'accuracy',
      weight: 0.4,
      threshold: 90,
      required: true,
    },
  ],
  defaultPipelineSteps: plannedSteps,
  runtimeContract: {
    eventTypes: [],
    pipelineMapping: [],
  },
  limits: {
    maxNameLength: 255,
    maxGoalLength: 1000,
    maxSuccessCriteriaLength: 2000,
    maxExamples: 10000,
    maxParallelism: 50,
  },
};

const preview = {
  agentName: 'Тестовый агент',
  modelName: 'gpt-test',
  datasetName: 'Checkout dataset',
  datasetSampleCount: 10,
  checkType: 'functional',
  checkTypeLabel: 'Функциональная',
  qualityThresholdLabel: '>= 90',
  expectedJsonSchemaName: 'Базовая JSON-проверка',
  baselineLabel: 'Не выбран',
  effectiveParallelism: 1,
  artifactRetentionPolicy: 'Сохранять',
  warnings: [],
};

const estimate = {
  currency: 'USD',
  estimatedCostUsd: 1.25,
  inputTokens: 1000,
  outputTokens: 500,
  inputTokensCostUsd: 0.5,
  outputTokensCostUsd: 0.75,
  artifactStorageMb: 1,
  artifactStorageCostUsd: 0,
  otherOperationsCostUsd: 0,
  totalDurationMinutes: 4,
  dataPreparationMinutes: 1,
  agentExecutionMinutes: 2,
  validationMinutes: 1,
  otherOperationsMinutes: 0,
  risks: [],
};

describe('ScenarioBuilderPage runtime diagnostics', () => {
  beforeEach(() => {
    vi.mocked(useRouter).mockReturnValue({ navigate: vi.fn(), search: '' });
    vi.mocked(useScenarioBuilderWorkspace).mockReturnValue({ data: workspace, isLoading: false } as unknown as ReturnType<typeof useScenarioBuilderWorkspace>);
    vi.mocked(useScenarioBuilderDraft).mockReturnValue({ data: undefined } as unknown as ReturnType<typeof useScenarioBuilderDraft>);
    vi.mocked(useScenarioDraftOverview).mockReturnValue({ data: undefined, isLoading: false } as unknown as ReturnType<typeof useScenarioDraftOverview>);
    vi.mocked(useScenarioRunOverview).mockReturnValue({ data: undefined, isLoading: false } as unknown as ReturnType<typeof useScenarioRunOverview>);
    vi.mocked(useCreateScenarioDraft).mockReturnValue({ mutateAsync: vi.fn(), isPending: false } as unknown as ReturnType<typeof useCreateScenarioDraft>);
    vi.mocked(useUpdateScenarioDraft).mockReturnValue({ mutateAsync: vi.fn(), isPending: false } as unknown as ReturnType<typeof useUpdateScenarioDraft>);
    vi.mocked(useScenarioPreview).mockReturnValue({ data: preview, mutate: vi.fn() } as unknown as ReturnType<typeof useScenarioPreview>);
    vi.mocked(useScenarioEstimate).mockReturnValue({ data: estimate, mutate: vi.fn() } as unknown as ReturnType<typeof useScenarioEstimate>);
    vi.mocked(useScenarioSimulation).mockReturnValue({
      data: {
        validation: { valid: true, errors: [], warnings: [] },
        preview,
        estimate,
        plannedSteps,
        blockingReasons: [],
        warnings: [],
        launchReady: true,
      },
      mutate: vi.fn(),
    } as unknown as ReturnType<typeof useScenarioSimulation>);
    vi.mocked(useScenarioRunStepStream).mockReturnValue({ connected: true, status: 'live', reconnectAttempt: 0, lastUpdatedAt: '2026-05-21T10:00:00Z' });
    vi.mocked(useRebuildScenarioRunSteps).mockReturnValue({ mutateAsync: vi.fn(), isPending: false } as unknown as ReturnType<typeof useRebuildScenarioRunSteps>);
    vi.mocked(useScenarioRuntimeAudit).mockReturnValue({
      data: {
        projectId: null,
        requestedLimit: 10,
        runCount: 1,
        passedCount: 0,
        warningCount: 0,
        failedCount: 1,
        averageTraceCompletenessPercent: 75,
        diagnosticSql: 'select',
        runs: [],
      },
      isLoading: false,
    } as unknown as ReturnType<typeof useScenarioRuntimeAudit>);
    vi.mocked(useScenarioRunSteps).mockReturnValue({ data: runtimeSteps, isFetching: false } as unknown as ReturnType<typeof useScenarioRunSteps>);
    vi.mocked(useScenarioRunDiagnostics).mockReturnValue({
      data: {
        runId: 'run-1',
        qualityGate: {
          status: 'FAILED',
          completedRequirements: 3,
          totalRequirements: 4,
          missingRequirements: 1,
          missingEventTypes: ['scorecard_calculated'],
          message: 'Запуск неполный: не выполнено требований полноты runtime-данных: 1.',
        },
        completeness: {
          traceEventCount: 1,
          knownEventCount: 1,
          unknownEventCount: 0,
          persistedStepCount: 1,
          failedStepCount: 0,
          skippedStepCount: 0,
          runScenarioCount: 1,
          evidenceLinkCount: 0,
          traceCompletenessPercent: 75,
          evidenceCoveragePercent: 0,
        },
        issues: [
          {
            code: 'SCORECARD_MISSING',
            severity: 'HIGH',
            message: 'Для запуска нет сохраненного scorecard.',
            action: 'Проверьте расчет и сохранение agentops_scorecards.',
            relatedObject: 'agentops_scorecards',
          },
        ],
        expectedSteps: plannedSteps,
        actualSteps: runtimeSteps,
        events: [],
      },
    } as unknown as ReturnType<typeof useScenarioRunDiagnostics>);
    vi.mocked(useLaunchScenario).mockReturnValue({
      mutateAsync: vi.fn().mockResolvedValue({
        draftId: 'draft-1',
        runId: 'run-1',
        status: 'completed',
        runDetailPath: '/agentops/run-inspector?runId=run-1&draftId=draft-1',
        inspectorUrl: '/agentops/run-inspector?runId=run-1',
        dashboardUrl: '/agentops/support-quality',
        steps: runtimeSteps,
        plannedSteps,
      }),
      isPending: false,
    } as unknown as ReturnType<typeof useLaunchScenario>);
  });

  afterEach(() => {
    cleanup();
    vi.clearAllMocks();
  });

  it('shows expected and actual pipeline with runtime diagnostics after launch', async () => {
    const user = userEvent.setup();

    render(<ScenarioBuilderPage />);

    fireEvent.change(screen.getByLabelText(/Название сценария/), { target: { value: 'Checkout runtime' } });
    fireEvent.change(screen.getByLabelText(/Цель проверки/), {
      target: { value: 'Проверить полный runtime pipeline агента после запуска.' },
    });
    fireEvent.change(screen.getByLabelText(/Критерии успеха/), {
      target: { value: 'Все обязательные события runtime должны быть сохранены и связаны с метриками.' },
    });
    await user.click(screen.getByRole('button', { name: /Сохранить и запустить/ }));

    await waitFor(() => {
      expect(screen.queryByText('Плановый контракт')).not.toBeNull();
      expect(screen.queryByText('Фактическое выполнение')).not.toBeNull();
      expect(screen.queryByText('Диагностика данных выполнения')).not.toBeNull();
      expect(screen.queryByText('Не пройден')).not.toBeNull();
      expect(screen.queryByText('75%')).not.toBeNull();
      expect(screen.queryByText('Для запуска нет сохраненного scorecard.')).not.toBeNull();
    });
  });

  it('после запуска переходит по серверному маршруту результата', async () => {
    const user = userEvent.setup();
    const navigate = vi.fn();
    vi.mocked(useRouter).mockReturnValue({ navigate, search: '' });

    render(<ScenarioBuilderPage />);

    fireEvent.change(screen.getByLabelText(/Название сценария/), { target: { value: 'Checkout runtime' } });
    fireEvent.change(screen.getByLabelText(/Цель проверки/), {
      target: { value: 'Проверить полный runtime pipeline агента после запуска.' },
    });
    fireEvent.change(screen.getByLabelText(/Критерии успеха/), {
      target: { value: 'Все обязательные события runtime должны быть сохранены и связаны с метриками.' },
    });
    await user.click(screen.getByRole('button', { name: /Сохранить и запустить/ }));

    await waitFor(() => {
      expect(navigate).toHaveBeenCalledWith('/agentops/run-inspector?runId=run-1&draftId=draft-1');
    });
  });

  it('оставляет сохраненный черновик доступным, когда в рабочей области еще нет эталонов', () => {
    const { baselineOptions: _baselineOptions, ...legacyWorkspace } = workspace;
    vi.mocked(useRouter).mockReturnValue({ navigate: vi.fn(), search: '?draftId=draft-1' });
    vi.mocked(useScenarioBuilderWorkspace).mockReturnValue({ data: legacyWorkspace, isLoading: false } as unknown as ReturnType<typeof useScenarioBuilderWorkspace>);
    vi.mocked(useScenarioBuilderDraft).mockReturnValue({
      data: {
        draftId: 'draft-1',
        status: 'DRAFT',
        createdAt: '2026-05-23T20:00:00Z',
        updatedAt: '2026-05-23T20:00:00Z',
        projectId: null,
        packageCode: 'pkg-1',
        name: 'Saved scenario',
        goal: 'Проверить сохраненный сценарий после загрузки черновика.',
        agentId: 'agent-1',
        agentLevel: 'L3',
        promptVersionId: 'prompt-1',
        modelId: 'model-1',
        datasetId: 'dataset-1',
        knowledgeSourceId: null,
        checkType: 'functional',
        qualityThreshold: 90,
        expectedJsonSchemaArtifactId: null,
        expectedJsonSchemaName: '',
        successCriteria: 'Сценарий должен оставаться доступным после сохранения черновика.',
        requireHumanApproval: false,
        saveArtifacts: true,
        compareWithBaseline: true,
        baselineId: null,
        testDataConfig: { exampleCount: 10 },
        edgeCasesConfig: { enabled: false, exampleCount: 0 },
        negativeScenariosConfig: { enabled: false, exampleCount: 0 },
        loadRunConfig: { enabled: false, runMode: 'parallel', maxTokens: 2048, retryCount: 0, parallelism: 1, timeoutSeconds: 120, stopOnCriticalFailure: false },
        traceCheckConfig: { enabled: false },
        pipelineConfig: {},
        validation: { valid: true, errors: [], warnings: [] },
        preview,
        estimate,
        pipeline: plannedSteps,
      },
    } as unknown as ReturnType<typeof useScenarioBuilderDraft>);

    render(<ScenarioBuilderPage />);

    expect(screen.queryByText('Эталонный запуск')).not.toBeNull();
    expect(screen.queryByText('В истории оценок пока нет завершенных оценочных карт с ID запуска для эталона.')).not.toBeNull();
    expect(screen.queryByText('Параметры сценария')).not.toBeNull();
  });
});
