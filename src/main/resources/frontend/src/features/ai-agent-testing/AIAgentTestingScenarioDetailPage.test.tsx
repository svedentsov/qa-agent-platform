import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { cleanup, fireEvent, render, screen, waitFor } from '@testing-library/react';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { AIAgentTestingScenarioDetailPage } from './AIAgentTestingScenarioDetailPage';
import * as api from './api';
import { AIAgentTestingScenarioDetail } from './types';

const navigateMock = vi.hoisted(() => vi.fn());

vi.mock('../../hooks/useRouter', () => ({
  useRouter: () => ({
    pathname: '/ai-agent-testing/scenarios/scenario-1',
    search: '',
    sessionId: null,
    navigate: navigateMock,
  }),
}));

vi.mock('./api', () => ({
  getAIAgentTestingScenarioDetail: vi.fn(),
  launchAIAgentTestingScenario: vi.fn(),
  updateAIAgentTestingScenarioChecklistItem: vi.fn(),
}));

const detail: AIAgentTestingScenarioDetail = {
  header: {
    scenarioId: 'scenario-1',
    code: 'SCN-000142',
    title: 'Проверка генерации черновика тест-кейса',
    status: 'ACTIVE',
    statusLabel: 'Активен',
    ownerName: 'Алексей К.',
    ownerRole: 'Инженерия качества',
    version: '1.3.0',
    agentName: 'test-case-draft-generator',
    agentTitle: 'Генератор черновиков тест-кейсов',
    agentVersion: 'v2.4.1',
    promptVersion: '2.1.0',
    model: 'gpt-4o-2024-05-13',
    temperature: 0.2,
  },
  meta: {
    dataset: { title: 'TestCase Generation Set v2', recordCount: 1248 },
    knowledgeSource: { title: 'QA Knowledge Base v1.7', version: '1.7', updatedAt: '2026-05-17T10:00:00Z' },
    baseline: { runId: 'baseline-run', version: 'Эталон v1.2', date: '2026-05-17T10:00:00Z', metricName: 'Композитный скор', score: 0.82 },
  },
  payload: {
    value: {
      feature: 'Авторизация пользователя',
      requirements: ['Поддержка входа по email и паролю'],
    },
    format: 'JSON',
    empty: false,
  },
  expectedResult: {
    schema: { type: 'object', required: ['testCases'] },
    schemaUri: 'http://json-schema.org/draft-07/schema#',
    schemaLabel: 'JSON-схема Draft-07',
    stats: [
      { label: 'Обязательные поля', value: 15 },
      { label: 'Поля', value: 23 },
    ],
    successCriteria: ['Сгенерирован корректный JSON.'],
    negativeCases: ['Отсутствие обязательных полей.'],
    boundaryCases: ['Слишком длинное описание.'],
    traceabilityRequirements: ['Для каждого тест-кейса указан requirement id.'],
    validationIssues: [],
  },
  description: { text: 'Сценарий генерации черновика.' },
  scoreTrend: [
    { label: '17.05', score: 0.78, threshold: 0.8, runId: 'run-0', status: 'COMPLETED' },
    { label: '18.05', score: 0.82, threshold: 0.8, runId: 'run-1', status: 'COMPLETED' },
  ],
  latestRun: {
    runId: 'run-1',
    status: 'COMPLETED',
    statusLabel: 'Проверен',
    startedAt: '2026-05-18T10:42:11Z',
    durationMs: 1842,
    environment: 'Тестовая среда',
    initiatedBy: 'Алексей К.',
    agentVersion: 'v2.4.1',
    promptVersion: '2.1.0',
    model: 'gpt-4o-2024-05-13',
    score: 0.82,
    threshold: 0.8,
    reviewStatus: 'Проверен',
  },
  failedAssertions: [
    {
      code: '$.test_cases[1].priority',
      title: 'Приоритет',
      message: 'Имеет недопустимое значение',
      severity: 'high',
      blocking: true,
      source: 'quality_check',
    },
  ],
  approvalChecklist: {
    completed: 2,
    total: 6,
    progressPercent: 33,
    canApprove: false,
    items: [
      { code: 'expected_result_matches_requirements', label: 'Результат соответствует ожиданиям', checked: true, required: true },
      { code: 'requirements_coverage_enough', label: 'Покрытие требований достаточное', checked: false, required: true },
    ],
  },
  artifacts: [
    { id: 'artifact-1', artifactType: 'Отчет о качестве', title: 'Отчет о качестве', internalUri: 'agent-testbench://runs/run-1/quality', metadata: {} },
  ],
  artifactPreviews: [
    {
      id: 'scorecard-run-1',
      artifactType: 'scorecard',
      title: 'Оценочная карта прогона',
      previewKind: 'json',
      payload: { totalScore: 0.82, verdict: 'Пройден' },
      lines: [],
    },
    {
      id: 'prompt-run-1',
      artifactType: 'prompt',
      title: 'Промпт запуска',
      previewKind: 'text',
      payload: {},
      lines: ['Сгенерируй тест-кейсы без PII'],
    },
  ],
  liveRun: {
    runId: 'run-1',
    status: 'COMPLETED',
    statusLabel: 'Проверен',
    progress: 100,
    currentStage: 'Завершение',
    running: false,
    stages: [
      { code: 'prompt', label: 'Подготовка промпта', status: 'COMPLETED', progress: 100, message: 'Промпт собран' },
      { code: 'scoring', label: 'Расчет оценочной карты', status: 'COMPLETED', progress: 100, message: 'Оценка рассчитана' },
    ],
    logs: [
      { level: 'info', source: 'Оценочная карта', message: 'Оценка рассчитана' },
    ],
    scorecard: {
      totalScore: 0.82,
      verdict: 'PASS',
      verdictLabel: 'Пройден',
      criteria: [{ code: 'quality', label: 'Качество', score: 82, weight: 30, status: 'PASS', explanation: 'Достаточно' }],
    },
    failedAssertions: [],
    artifacts: [],
  },
  versions: [
    {
      versionId: 'version-2',
      version: '1.3.0',
      active: true,
      promptVersion: '2.1.0',
      model: 'gpt-4o-2024-05-13',
      temperature: 0.2,
      payloadFingerprint: 'ab12',
      expectedFingerprint: 'cd34',
      criteriaCount: 3,
    },
    {
      versionId: 'version-1',
      version: '1.2.0',
      active: false,
      promptVersion: '2.0.0',
      model: 'gpt-4o-2024-05-13',
      temperature: 0.2,
      payloadFingerprint: 'aa11',
      expectedFingerprint: 'bb22',
      criteriaCount: 2,
    },
  ],
  versionDiff: {
    leftVersion: '1.2.0',
    rightVersion: '1.3.0',
    items: [
      {
        section: 'expected',
        label: 'Ожидаемый результат',
        changeType: 'changed',
        leftValue: '2 полей · aa11',
        rightValue: '3 полей · cd34',
        impact: 'Изменение влияет на эталон',
      },
    ],
  },
  reviewReadiness: {
    status: 'review',
    blockerCount: 0,
    warningCount: 1,
    checks: [
      { code: 'expected_result', label: 'Ожидаемый результат заполнен', status: 'passed', severity: 'blocker', message: 'Проверка пройдена' },
      { code: 'baseline', label: 'Эталон доступен', status: 'failed', severity: 'warning', message: 'Назначьте эталон' },
    ],
    recommendations: ['Назначьте эталон'],
  },
  actions: [
    { code: 'run', label: 'Запустить сценарий', tone: 'primary', enabled: true },
    { code: 'compare', label: 'Сравнить с базовым', tone: 'neutral', enabled: true, path: '/ai-agent-testing/compare?leftRunId=baseline-run&rightRunId=run-1' },
    { code: 'delete', label: 'Удалить сценарий', tone: 'danger', enabled: false },
  ],
  tags: ['авторизация', 'ru-RU'],
  additional: {
    packageTitle: 'QAE Platform',
    environment: 'Тестовая среда',
    priority: 'Средний',
    createdAt: '2026-05-12T11:22:00Z',
    updatedAt: '2026-05-15T10:43:00Z',
  },
  generatedAt: '2026-05-18T10:43:00Z',
};

function renderPage() {
  const queryClient = new QueryClient({
    defaultOptions: { queries: { retry: false }, mutations: { retry: false } },
  });
  return render(
    <QueryClientProvider client={queryClient}>
      <AIAgentTestingScenarioDetailPage scenarioId="scenario-1" />
    </QueryClientProvider>
  );
}

afterEach(() => {
  cleanup();
  vi.clearAllMocks();
});

describe('AIAgentTestingScenarioDetailPage', () => {
  it('renders scenario detail without import or export actions', async () => {
    vi.mocked(api.getAIAgentTestingScenarioDetail).mockResolvedValue(detail);

    renderPage();

    expect(await screen.findByText(/Сценарий: Проверка генерации черновика тест-кейса/i)).toBeTruthy();
    expect(await screen.findByText('Входные данные сценария')).toBeTruthy();
    expect(await screen.findByText('Ожидаемый результат (JSON-схема)')).toBeTruthy();
    expect(await screen.findByText('Чек-лист утверждения')).toBeTruthy();
    expect(await screen.findByText('Live-прогон')).toBeTruthy();
    expect(await screen.findByText('Умное ревью')).toBeTruthy();
    expect(await screen.findByText('Готовность к запуску')).toBeTruthy();

    fireEvent.click(screen.getByRole('button', { name: 'Аудит' }));
    expect(await screen.findByText('Превью артефактов')).toBeTruthy();
    expect(await screen.findByText('История версий и различия')).toBeTruthy();
    expect(await screen.findByText('2 / 6')).toBeTruthy();
    expect(screen.queryByText(/Импорт|Экспорт|Export|Import|Download|Upload/i)).toBeNull();
  });

  it('launches scenario and updates approval checklist', async () => {
    vi.mocked(api.getAIAgentTestingScenarioDetail).mockResolvedValue(detail);
    vi.mocked(api.launchAIAgentTestingScenario).mockResolvedValue({
      runId: 'run-2',
      scenarioId: 'scenario-1',
      status: 'QUEUED',
      progress: 0,
      runDetailPath: '/ai-agent-testing/runs/run-2',
    });
    vi.mocked(api.updateAIAgentTestingScenarioChecklistItem).mockResolvedValue({
      ...detail.approvalChecklist,
      completed: 3,
      progressPercent: 50,
      items: detail.approvalChecklist.items.map((item) => item.code === 'requirements_coverage_enough'
        ? { ...item, checked: true }
        : item),
    });

    renderPage();

    const launchButtons = await screen.findAllByRole('button', { name: /^Запустить сценарий$/i });
    fireEvent.click(launchButtons[0]);
    await waitFor(() => {
      expect(api.launchAIAgentTestingScenario).toHaveBeenCalledWith('scenario-1');
    });
    expect(navigateMock).toHaveBeenCalledWith('/ai-agent-testing/runs/run-2');

    const checkbox = await screen.findByLabelText('Покрытие требований достаточное');
    fireEvent.click(checkbox);

    await waitFor(() => {
      expect(api.updateAIAgentTestingScenarioChecklistItem).toHaveBeenCalledWith(
        'scenario-1',
        'requirements_coverage_enough',
        true
      );
    });
    expect(await screen.findByText('3 / 6')).toBeTruthy();
  });
});
