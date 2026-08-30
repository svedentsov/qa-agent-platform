import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { cleanup, fireEvent, render, screen, waitFor } from '@testing-library/react';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { AgentDraftTestbenchPage } from './AgentDraftTestbenchPage';
import {
  compareDraftGenerationRuns,
  createDraftGenerationRun,
  getDraftGenerationRuns,
  retryDraftGenerationRun,
} from './api';
import { DraftGenerationRunResponse } from './types';
import { useDraftGenerationRun } from './useDraftGenerationRun';
import { getProjectRequirements } from '../../tms/api/requirementsApi';
import { getProjects, testCaseExists } from '../../tms/api/testCaseApi';

const navigateMock = vi.hoisted(() => vi.fn());
const storeState = vi.hoisted(() => ({
  selectedProjectId: 'project-1' as string | null,
  setSelectedProjectId: vi.fn((id: string | null) => {
    storeState.selectedProjectId = id;
  }),
}));

vi.mock('../../../hooks/useRouter', () => ({
  useRouter: () => ({
    pathname: '/agents/test-case-draft-generator/testbench',
    search: '',
    sessionId: null,
    navigate: navigateMock,
  }),
}));

vi.mock('../../tms/useTestCasesStore', () => ({
  useTestCasesStore: (selector: (state: typeof storeState) => unknown) => selector(storeState),
}));

vi.mock('../../tms/api/testCaseApi', () => ({
  getProjects: vi.fn(),
  testCaseExists: vi.fn(),
}));

vi.mock('../../tms/api/requirementsApi', () => ({
  getProjectRequirements: vi.fn(),
}));

vi.mock('./useDraftGenerationRun', () => ({
  useDraftGenerationRun: vi.fn(),
}));

vi.mock('./api', () => ({
  createDraftGenerationRun: vi.fn(),
  getDraftGenerationRuns: vi.fn(),
  retryDraftGenerationRun: vi.fn(),
  compareDraftGenerationRuns: vi.fn(),
}));

const project = {
  id: 'project-1',
  name: 'Авторизация',
  status: 'ACTIVE',
  createdBy: 'qa',
  createdAt: '2026-05-09T10:00:00Z',
  updatedAt: '2026-05-09T10:00:00Z',
  totalTestCases: 16,
  activeTestCases: 0,
  draftTestCases: 16,
};

const requirements = [
  {
    id: 'req-101',
    projectId: 'project-1',
    title: 'Авторизация пользователя',
    description: 'Система должна позволять пользователю входить с помощью email и пароля.',
    type: 'FUNCTIONAL',
    priority: 'HIGH',
    status: 'APPROVED',
    createdBy: 'qa',
    createdAt: '2026-05-09T10:00:00Z',
  },
  {
    id: 'req-102',
    projectId: 'project-1',
    title: 'Восстановление пароля',
    description: 'Пользователь должен иметь возможность восстановить пароль по email.',
    type: 'FUNCTIONAL',
    priority: 'MEDIUM',
    status: 'APPROVED',
    createdBy: 'qa',
    createdAt: '2026-05-09T10:10:00Z',
  },
];

const completedRun: DraftGenerationRunResponse = {
  runId: 'RUN-2026-05-23-00127',
  agentName: 'test-case-draft-generator',
  projectId: 'project-1',
  status: 'COMPLETED',
  verdict: 'PASS',
  progress: 100,
  currentStage: 'FINALIZE',
  startedAt: '2026-05-23T11:42:00Z',
  completedAt: '2026-05-23T11:42:09Z',
  durationMs: 9842,
  result: {
    rawLlmResponse: 'Audit snapshot прогона генерации черновиков тест-кейсов',
    extractedJson: {
      draftItems: [
        {
          testCaseId: 'tc-001',
          title: 'Успешная авторизация с валидными учетными данными',
          type: 'POSITIVE',
          priority: 'HIGH',
        },
      ],
      summary: { totalDrafts: 1 },
    },
    draftItems: [
      {
        id: 'DRAFT-tc-001',
        testCaseId: 'tc-001',
        title: 'Успешная авторизация с валидными учетными данными',
        description: 'Проверка входа в систему с корректными email и паролем.',
        type: 'POSITIVE',
        priority: 'HIGH',
        sourceRequirementIds: ['req-101'],
        tags: ['auth', 'login'],
      },
    ],
    qualityChecks: [
      { code: 'JSON_SCHEMA', title: 'Схема JSON', status: 'PASS', blocking: true },
      { code: 'TRACEABILITY_CREATED', title: 'Связи трассируемости созданы', status: 'PASS', blocking: true },
    ],
    metrics: {
      inputTokens: 4512,
      outputTokens: 6842,
      totalTokens: 11354,
      durationMs: 9842,
      estimatedCostUsd: 0.0231,
      generated: 16,
      filtered: 0,
    },
    traceabilityLinks: [
      {
        requirementId: 'req-101',
        requirementTitle: 'Авторизация пользователя',
        testCaseId: 'tc-001',
        testCaseTitle: 'Успешная авторизация с валидными учетными данными',
        linkType: 'COVERS',
        confidence: 0.95,
      },
    ],
    testCaseIds: ['tc-001'],
    summary: { totalDrafts: 1 },
  },
};

const previousRun: DraftGenerationRunResponse = {
  ...completedRun,
  runId: 'RUN-2026-05-23-00118',
  verdict: 'WARNING',
};

const failedRun: DraftGenerationRunResponse = {
  ...completedRun,
  runId: 'RUN-2026-05-23-00199',
  status: 'FAILED',
  verdict: 'FAIL',
  progress: 100,
  currentStage: 'FAILED',
  errorMessage: 'Модель недоступна',
  result: {
    ...completedRun.result!,
    rawLlmResponse: '',
    draftItems: [],
    qualityChecks: [
      { code: 'RUN_EXECUTION', title: 'Выполнение прогона', status: 'FAIL', blocking: true, details: 'Модель недоступна' },
    ],
    traceabilityLinks: [],
    testCaseIds: [],
    summary: { totalDrafts: 0 },
  },
};

function renderPage() {
  const queryClient = new QueryClient({
    defaultOptions: { queries: { retry: false }, mutations: { retry: false } },
  });
  return render(
    <QueryClientProvider client={queryClient}>
      <AgentDraftTestbenchPage />
    </QueryClientProvider>
  );
}

beforeEach(() => {
  storeState.selectedProjectId = 'project-1';
  vi.mocked(getProjects).mockResolvedValue([project] as never);
  vi.mocked(getProjectRequirements).mockResolvedValue(requirements as never);
  vi.mocked(getDraftGenerationRuns).mockResolvedValue([completedRun, previousRun]);
  vi.mocked(useDraftGenerationRun).mockReturnValue({
    run: completedRun,
    progressEvent: null,
    isLoading: false,
  } as never);
  vi.mocked(createDraftGenerationRun).mockResolvedValue({ ...completedRun, runId: 'RUN-NEW' });
  vi.mocked(retryDraftGenerationRun).mockResolvedValue({ ...completedRun, runId: 'RUN-RETRY' });
  vi.mocked(compareDraftGenerationRuns).mockResolvedValue({
    leftRunId: completedRun.runId,
    rightRunId: previousRun.runId,
    differences: { verdict: { left: 'PASS', right: 'WARNING' } },
  });
  vi.mocked(testCaseExists).mockResolvedValue(true);
});

afterEach(() => {
  cleanup();
  vi.clearAllMocks();
});

describe('AgentDraftTestbenchPage', () => {
  it('отрисовывает стенд черновиков без импорт/экспорт-действий и копирует JSON', async () => {
    Object.defineProperty(navigator, 'clipboard', {
      value: { writeText: vi.fn().mockResolvedValue(undefined) },
      configurable: true,
    });

    renderPage();

    expect(await screen.findByText('Входные требования')).toBeTruthy();
    expect(await screen.findByText('Авторизация пользователя')).toBeTruthy();
    expect((await screen.findAllByText('Извлеченный JSON')).length).toBeGreaterThan(0);
    expect(await screen.findByText('Проверки качества')).toBeTruthy();
    expect(screen.getAllByText('ПРОЙДЕНО').length).toBeGreaterThan(0);
    expect(screen.queryByText(/Импорт|Экспорт|Скачать|Загрузить|Upload|Download/i)).toBeNull();

    fireEvent.click(screen.getByRole('button', { name: /Копировать/i }));

    await waitFor(() => {
      expect(navigator.clipboard.writeText).toHaveBeenCalledWith(expect.stringContaining('"draftItems"'));
    });
  });

  it('создает прогон по выбранным требованиям и текущим настройкам', async () => {
    renderPage();

    fireEvent.click(await screen.findByRole('checkbox', { name: /Авторизация пользователя/i }));
    const runButton = screen.getByRole('button', { name: /Запустить/i }) as HTMLButtonElement;

    await waitFor(() => expect(runButton.disabled).toBe(false));
    fireEvent.click(runButton);

    await waitFor(() => {
      expect(createDraftGenerationRun).toHaveBeenCalledWith(expect.objectContaining({
        projectId: 'project-1',
        requirementIds: ['req-101'],
        testTypes: ['POSITIVE', 'NEGATIVE', 'EDGE_CASE'],
        maxCount: 20,
        priority: 'AUTO',
      }));
    });
  });

  it('показывает progress event, ошибку прогона и linked node графа', async () => {
    vi.mocked(getDraftGenerationRuns).mockResolvedValue([failedRun, previousRun]);
    vi.mocked(useDraftGenerationRun).mockReturnValue({
      run: failedRun,
      progressEvent: {
        runId: failedRun.runId,
        status: 'RUNNING',
        stage: 'CALL_LLM',
        progress: 75,
        message: 'Генерируем черновики тест-кейсов',
      },
      isLoading: false,
    } as never);

    renderPage();

    expect((await screen.findByRole('progressbar', { name: 'Ход генерации черновиков' })).getAttribute('value')).toBe('75');
    expect(await screen.findByText('Генерируем черновики тест-кейсов')).toBeTruthy();
    expect(await screen.findByText('Модель недоступна')).toBeTruthy();

    vi.mocked(useDraftGenerationRun).mockReturnValue({
      run: completedRun,
      progressEvent: null,
      isLoading: false,
    } as never);
    cleanup();
    renderPage();

    expect(await screen.findByTitle('Авторизация пользователя')).toBeTruthy();
  });
});
