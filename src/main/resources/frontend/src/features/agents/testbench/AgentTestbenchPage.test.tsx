import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { cleanup, fireEvent, render, screen, waitFor } from '@testing-library/react';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { AgentTestbenchPage } from './AgentTestbenchPage';
import * as api from './api';

const navigateMock = vi.hoisted(() => vi.fn());

vi.mock('../../../hooks/useRouter', () => ({
  useRouter: () => ({
    pathname: '/agents/test-case-draft-generator/testbench',
    search: '',
    sessionId: null,
    navigate: navigateMock,
  }),
}));

vi.mock('./hooks/useTestbenchRunEvents', () => ({
  useTestbenchRunEvents: () => ({ progressEvent: null, streamError: false }),
}));

vi.mock('./api', () => ({
  getAgentTestbenchCatalog: vi.fn(),
  getTestbenchScenarioPackages: vi.fn(),
  getTestbenchScenarios: vi.fn(),
  getTestbenchScenarioVersions: vi.fn(),
  getTestbenchRuns: vi.fn(),
  getTestbenchRun: vi.fn(),
  createTestbenchRun: vi.fn(),
  createTestbenchRunSet: vi.fn(),
  compareTestbenchRuns: vi.fn(),
  approveTestbenchBaseline: vi.fn(),
}));

const catalog = [
  {
    level: 'L3',
    title: 'L3 Специалисты',
    count: 2,
    agents: [
      {
        name: 'test-case-draft-generator',
        title: 'Генератор черновиков тест-кейсов',
        level: 'L3',
        category: 'TMS',
        status: 'READY',
        active: true,
      },
      {
        name: 'coverage-assessor',
        title: 'Оценщик покрытия',
        level: 'L3',
        category: 'Тестирование',
        status: 'READY',
        active: false,
      },
    ],
  },
];

const packageItem = {
  id: 'package-1',
  code: 'software-testing-pack',
  title: 'Пакет тестирования ПО',
  version: 'v2.1',
  description: 'Пакет',
  status: 'ACTIVE',
};

const scenario = {
  id: 'scenario-1',
  packageId: 'package-1',
  agentName: 'test-case-draft-generator',
  code: 'TCG-002',
  title: 'API управления заказами - позитивные кейсы',
  description: 'Сценарий',
  status: 'ACTIVE',
};

const version = {
  id: 'version-1',
  scenarioId: 'scenario-1',
  version: '1.3',
  active: true,
  inputPayload: {
    feature: 'API управления заказами',
    scope: 'Сервис заказов',
    requirements: ['Создание заказа'],
  },
  expectedBehavior: {},
  policyConstraints: {},
  qualityProfile: { confidenceThreshold: 0.75, defaultTokenBudget: 4000 },
  modelConfig: { model: 'gpt-4o-2024-05-13', environment: 'prod-like (eu-central-1)' },
};

const run = {
  runId: 'run-1',
  agentName: 'test-case-draft-generator',
  scenarioVersionId: 'version-1',
  scenarioId: 'scenario-1',
  status: 'COMPLETED',
  verdict: 'PASS',
  progress: 100,
  currentStage: 'FINALIZE',
  inputPayload: version.inputPayload,
  renderedPrompt: 'Промпт',
  rawModelOutput: 'Сырой ответ',
  parsedOutput: { testCases: [{ id: 'TC-001', title: 'Создание заказа', priority: 'Высокий', category: 'Функциональные', preconditions: [], steps: [] }] },
  trace: [],
  metrics: { totalTokens: 1842, durationMs: 3210, confidence: 0.92, determinism: 0.92, generated: 1 },
  qualityChecks: [
    { code: 'JSON_SCHEMA', title: 'Валидность JSON-схемы', status: 'PASS', blocking: true, summary: 'Все в порядке', details: {}, sortOrder: 1 },
  ],
  artifacts: [],
  baseline: null,
  startedAt: '2026-05-09T12:00:00Z',
  completedAt: '2026-05-09T12:00:03Z',
};

function renderPage() {
  const queryClient = new QueryClient({
    defaultOptions: { queries: { retry: false }, mutations: { retry: false } },
  });
  return render(
    <QueryClientProvider client={queryClient}>
      <AgentTestbenchPage agentName="test-case-draft-generator" />
    </QueryClientProvider>
  );
}

function mockHappyPath() {
  vi.mocked(api.getAgentTestbenchCatalog).mockResolvedValue(catalog);
  vi.mocked(api.getTestbenchScenarioPackages).mockResolvedValue([packageItem]);
  vi.mocked(api.getTestbenchScenarios).mockResolvedValue([scenario]);
  vi.mocked(api.getTestbenchScenarioVersions).mockResolvedValue([version]);
  vi.mocked(api.getTestbenchRuns).mockResolvedValue([run]);
  vi.mocked(api.getTestbenchRun).mockResolvedValue(run);
  vi.mocked(api.createTestbenchRun).mockResolvedValue(run);
}

afterEach(() => {
  cleanup();
  vi.clearAllMocks();
});

describe('AgentTestbenchPage', () => {
  it('отрисовывает стенд без действий импорта и экспорта', async () => {
    mockHappyPath();

    renderPage();

    expect(await screen.findByText('Платформа ИИ-агентов')).toBeTruthy();
    expect(await screen.findByText('Стенд')).toBeTruthy();
    expect(await screen.findByText(/TCG-002/)).toBeTruthy();
    expect(screen.queryByText(/Импорт|Экспорт|Скачать|Загрузить|Upload|Download/i)).toBeNull();

    const runButton = screen.getByRole('button', { name: /Запустить тест/i }) as HTMLButtonElement;
    await waitFor(() => expect(runButton.disabled).toBe(false));
    fireEvent.click(runButton);

    await waitFor(() => {
      expect(api.createTestbenchRun).toHaveBeenCalledWith(expect.objectContaining({
        agentName: 'test-case-draft-generator',
        scenarioVersionId: 'version-1',
      }));
    });
  });

  it('переходит из каталога агентов к стенду выбранного агента', async () => {
    mockHappyPath();

    renderPage();

    fireEvent.click(await screen.findByRole('button', { name: /coverage-assessor/i }));

    expect(navigateMock).toHaveBeenCalledWith('/agents/coverage-assessor/testbench');
  });
});
