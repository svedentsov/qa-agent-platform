import { QueryClientProvider } from '@tanstack/react-query';
import { cleanup, fireEvent, render, screen, waitFor } from '@testing-library/react';
import type { ReactNode } from 'react';
import {
  afterEach,
  beforeEach,
  describe,
  expect,
  it,
  vi,
} from 'vitest';
import { createQueryClient } from '../../queryClient';
import * as pushApi from './api';
import type {
  PushEvaluationHistoryItem,
  PushEvaluationHistoryResponse,
  PushEvaluatorResultSummary,
} from './types';
import { PushCheckRunMatrixWorkspace } from './PushCheckRunMatrixWorkspace';

const { replaceMock, setSelectedProjectIdMock } = vi.hoisted(() => ({
  replaceMock: vi.fn(),
  setSelectedProjectIdMock: vi.fn(),
}));

vi.mock('../../hooks/useRouter', () => ({
  useRouter: () => ({
    pathname: '/ai-agent-testing/push-quality/check-matrix',
    search: '?projectId=project-1',
    replace: replaceMock,
  }),
}));

vi.mock('../tms/useTestCasesStore', () => ({
  useTestCasesStore: (selector: (state: {
    selectedProjectId: string;
    setSelectedProjectId: typeof setSelectedProjectIdMock;
  }) => unknown) => selector({
    selectedProjectId: 'project-1',
    setSelectedProjectId: setSelectedProjectIdMock,
  }),
}));

vi.mock('./PushQualitySectionShell', () => ({
  PushQualitySectionShell: ({ children }: { children: ReactNode }) => <>{children}</>,
}));

vi.mock('./api', () => ({
  getPushEvaluationStatus: vi.fn(),
  getPushEvaluatorResultsSummary: vi.fn(),
  getPushEvaluatorRows: vi.fn(),
  getPushMetricTrends: vi.fn(),
  getPushScoreExplanation: vi.fn(),
  listPushEvaluationHistory: vi.fn(),
  listPushEvaluationProjects: vi.fn(),
}));

const occurredAt = new Date(Date.now() - 24 * 60 * 60 * 1000).toISOString();
const runId = 'matrix-run-1';
const evaluatorCode = 'NUMBER-EXCEPTION-01';
const evaluatorName = 'Проверка исключения номера';

const historyItem = {
  runId,
  projectId: 'project-1',
  status: 'COMPLETED',
  runType: 'FULL',
  totalRows: 1,
  processedRows: 1,
  completedChecks: 1,
  totalChecks: 1,
  totalScore: 94,
  verdict: 'PASS',
  createdAt: occurredAt,
  updatedAt: occurredAt,
  completedAt: occurredAt,
} as unknown as PushEvaluationHistoryItem;

const historyResponse = {
  projectId: 'project-1',
  page: 0,
  size: 200,
  totalItems: 1,
  totalPages: 1,
  items: [historyItem],
} as PushEvaluationHistoryResponse;

const summary: PushEvaluatorResultSummary = {
  runId,
  totalRows: 1,
  totalEvaluators: 1,
  blockedRowsCompleteness: 'COMPLETE',
  items: [{
    evaluatorCode,
    evaluatorName,
    evaluatorDescription: null,
    familyCode: 'NUMBERS',
    scoreGroupId: 'number-exception',
    expectedRows: 1,
    observedRows: 1,
    scoredRows: 1,
    notApplicableRows: 0,
    failedRows: 0,
    missingRows: 0,
    coveragePercent: 100,
    averageScore: 94,
    inputTokens: 0,
    outputTokens: 0,
    processingDurationMillis: 0,
    blockedRows: null,
    usageAvailable: true,
    status: 'COMPLETED',
  }],
};

let compactViewport = false;

const renderWorkspace = () => render(
  <QueryClientProvider client={createQueryClient({
    defaultOptions: { queries: { retry: false } },
  })}>
    <PushCheckRunMatrixWorkspace />
  </QueryClientProvider>,
);

const openMatrixCell = async () => {
  const cell = await screen.findByRole('button', {
    name: new RegExp(`${evaluatorName}.*coverage 100%`),
  });
  cell.focus();
  fireEvent.click(cell);
  return cell;
};

describe('PushCheckRunMatrixWorkspace details drawer', () => {
  beforeEach(() => {
    compactViewport = false;
    Object.defineProperty(window, 'matchMedia', {
      configurable: true,
      value: vi.fn((query: string) => ({
        matches: query.includes('767px') ? compactViewport : compactViewport,
        media: query,
        onchange: null,
        addEventListener: vi.fn(),
        removeEventListener: vi.fn(),
        addListener: vi.fn(),
        removeListener: vi.fn(),
        dispatchEvent: vi.fn(),
      })),
    });
    Object.defineProperty(window, 'requestAnimationFrame', {
      configurable: true,
      value: (callback: FrameRequestCallback) => window.setTimeout(() => callback(0), 0),
    });
    Object.defineProperty(window, 'cancelAnimationFrame', {
      configurable: true,
      value: (handle: number) => window.clearTimeout(handle),
    });

    vi.mocked(pushApi.listPushEvaluationProjects).mockResolvedValue([
      { id: 'project-1', name: 'Project' },
    ]);
    vi.mocked(pushApi.listPushEvaluationHistory).mockResolvedValue(historyResponse);
    vi.mocked(pushApi.getPushMetricTrends).mockResolvedValue({ points: [] } as never);
    vi.mocked(pushApi.getPushEvaluatorResultsSummary).mockResolvedValue(summary);
    vi.mocked(pushApi.getPushEvaluationStatus).mockResolvedValue({
      evaluatorPlan: { bindings: [{ evaluatorCode, evaluatorVersion: 1 }] },
    } as never);
    vi.mocked(pushApi.getPushScoreExplanation).mockResolvedValue(null as never);
    vi.mocked(pushApi.getPushEvaluatorRows).mockResolvedValue({
      runId,
      page: 0,
      size: 200,
      totalItems: 0,
      totalPages: 0,
      items: [],
    });
  });

  afterEach(() => {
    cleanup();
    vi.clearAllMocks();
  });

  it('keeps the desktop detail surface inline and complementary', async () => {
    renderWorkspace();

    const drawer = await screen.findByRole('complementary', {
      name: 'Детали выбранной ячейки',
    });
    expect(drawer.getAttribute('data-inline')).toBe('true');
    expect(drawer.getAttribute('aria-modal')).toBeNull();

    const cell = await openMatrixCell();
    expect(await screen.findByText(evaluatorCode)).toBeTruthy();
    expect(document.activeElement).toBe(cell);

    const detailsToggle = screen.getByRole('button', { name: 'Детали' });
    fireEvent.click(detailsToggle);
    await waitFor(() => {
      expect(screen.queryByTestId('check-run-matrix-detail')).toBeNull();
    });
    expect(document.activeElement).toBe(detailsToggle);
  });

  it('opens a compact modal from a cell and restores focus after Escape and X', async () => {
    compactViewport = true;
    renderWorkspace();

    expect(screen.queryByTestId('check-run-matrix-detail')).toBeNull();
    const cell = await openMatrixCell();
    const dialog = await screen.findByRole('dialog', {
      name: 'Детали выбранной ячейки',
    });
    expect(dialog.getAttribute('aria-modal')).toBe('true');
    expect(dialog.getAttribute('data-inline')).toBeNull();
    expect(screen.getByTestId('check-run-matrix-detail')).toBeTruthy();
    const backdrop = document.querySelector('[data-details-drawer-backdrop="true"]');
    expect(backdrop).toBeTruthy();
    await waitFor(() => {
      expect(document.activeElement).toBe(screen.getByRole('button', { name: 'Закрыть детали' }));
    });

    fireEvent.click(backdrop!);
    await waitFor(() => {
      expect(screen.queryByRole('dialog', { name: 'Детали выбранной ячейки' }))
        .toBeNull();
      expect(document.activeElement).toBe(cell);
    });

    fireEvent.click(cell);
    await screen.findByRole('dialog', { name: 'Детали выбранной ячейки' });
    fireEvent.keyDown(document, { key: 'Escape' });
    await waitFor(() => {
      expect(screen.queryByRole('dialog', { name: 'Детали выбранной ячейки' }))
        .toBeNull();
      expect(document.activeElement).toBe(cell);
    });

    fireEvent.click(cell);
    await screen.findByRole('dialog', { name: 'Детали выбранной ячейки' });
    fireEvent.click(screen.getByRole('button', { name: 'Закрыть детали' }));
    await waitFor(() => {
      expect(screen.queryByRole('dialog', { name: 'Детали выбранной ячейки' }))
        .toBeNull();
      expect(document.activeElement).toBe(cell);
    });
  });
});
