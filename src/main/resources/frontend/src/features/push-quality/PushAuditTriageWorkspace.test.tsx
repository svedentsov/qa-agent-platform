import { QueryClientProvider } from '@tanstack/react-query';
import type { ReactNode } from 'react';
import {
  cleanup,
  fireEvent,
  render,
  screen,
  waitFor,
  within,
} from '@testing-library/react';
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
import type { PushEvaluatorTriageMatrixPage } from './types';
import type { PushEvaluationResponse, PushRowDetail } from './types';
import { PushAuditTriageWorkspace } from './PushAuditTriageWorkspace';

const { navigateMock, replaceMock } = vi.hoisted(() => ({
  navigateMock: vi.fn(),
  replaceMock: vi.fn(),
}));

vi.mock('../../hooks/useRouter', () => ({
  useRouter: () => ({
    navigate: navigateMock,
    pathname: window.location.pathname,
    replace: replaceMock,
    search: window.location.search,
  }),
}));

vi.mock('./PushQualitySectionShell', () => ({
  PushQualitySectionShell: ({
    children,
    hideSectionNavigation,
  }: {
    children: ReactNode;
    hideSectionNavigation?: boolean;
  }) => (
    <div>
      {!hideSectionNavigation && (
        <div
          data-section-navigation="true"
          data-push-quality-navigation-row="true"
        />
      )}
      {children}
    </div>
  ),
}));

vi.mock('./PushQualityResizableRailLayout', () => ({
  PushQualityResizableRailLayout: ({
    main,
    rail,
  }: {
    main: ReactNode;
    rail: ReactNode;
  }) => <div><div>{main}</div><aside>{rail}</aside></div>,
}));

vi.mock('./api', () => ({
  getPushEvaluationStatus: vi.fn(),
  getPushEvaluatorTriageMatrix: vi.fn(),
  getPushRowDetail: vi.fn(),
}));

const run = {
  runId: 'run-1',
  projectId: 'project-1',
  status: 'COMPLETED',
  sourceFilename: 'push-audit.csv',
  totalRows: 1,
  processedRows: 1,
  totalScore: 91.5,
  verdict: 'REVIEW',
  evaluatorPlan: {
    bindings: [
      { evaluatorCode: 'STRUCT_01', evaluatorVersion: 2 },
      { evaluatorCode: 'STYLE-01', evaluatorVersion: 4 },
    ],
  },
} as unknown as PushEvaluationResponse;

const matrix: PushEvaluatorTriageMatrixPage = {
  runId: 'run-1',
  page: 0,
  size: 25,
  totalItems: 1,
  totalPages: 1,
  statusCountScope: 'PAGE_VISIBLE_EVALUATORS',
  attentionPolicyVersion: 'push-triage-attention-v1',
  attentionScoreBelow: 95,
  statusCounts: [
    { status: 'COMPLETED', count: 1 },
    { status: 'ABSTAINED', count: 0 },
    { status: 'SKIPPED', count: 0 },
    { status: 'UNAVAILABLE', count: 0 },
    { status: 'FAILED', count: 1 },
    { status: 'NOT_CALCULATED', count: 0 },
  ],
  columns: [
    {
      evaluatorOrdinal: 1,
      evaluatorCode: 'STRUCT_01',
      evaluatorName: 'Проверка структуры',
      evaluatorDescription: 'Проверяет структуру сообщения',
      familyCode: 'LENGTH',
      scoreGroupId: 'structure',
      expectedRows: 1,
      observedRows: 1,
      scoredRows: 1,
      notApplicableRows: 0,
      failedRows: 0,
      missingRows: 0,
      coveragePercent: 100,
      averageScore: 98,
      status: 'COMPLETED',
    },
    {
      evaluatorOrdinal: 2,
      evaluatorCode: 'STYLE-01',
      evaluatorName: 'Проверка пользы',
      evaluatorDescription: 'Проверяет пользу для пользователя',
      familyCode: 'STYLE',
      scoreGroupId: 'style',
      expectedRows: 1,
      observedRows: 1,
      scoredRows: 0,
      notApplicableRows: 0,
      failedRows: 1,
      missingRows: 0,
      coveragePercent: 50,
      averageScore: null,
      status: 'PARTIAL',
    },
  ],
  items: [{
    row: {
      rowId: 'row-1',
      rowNumber: 1,
      systemVerdict: 'REVIEW',
      effectiveVerdict: 'REVIEW',
      qualityScore: 91.5,
      maxSeverity: 'MAJOR',
      requiresHumanReview: true,
      clusterId: null,
      clusterSize: 0,
      semanticNearDuplicate: false,
      semanticState: 'COMPLETED',
      reviewState: 'PENDING',
      sourceState: 'AVAILABLE',
      contentVisibility: 'FULL',
      id: 'push-1',
      content: {
        title: 'Кешбэк за ЖКХ',
        description: 'Оплатите коммунальные услуги',
        insightTitle: 'Платит за ЖКХ',
        insightDescription: 'Регулярно оплачивает счета',
      },
      rowVersion: 1,
      reviewVersion: 0,
      initialRowEvaluationId: 'row-evaluation-1',
      latestRowEvaluationId: 'row-evaluation-1',
      latestRevisionNumber: 1,
      latestRevisionStatus: 'COMPLETED',
      inputTokens: 120,
      outputTokens: 20,
      processingDurationMillis: 800,
      completedChecks: 2,
      totalChecks: 2,
      updatedAt: '2026-08-28T12:00:00Z',
      detailUrl: '/api/v1/push-evaluations/run-1/rows/row-1',
    },
    attentionCount: 1,
    worstNumericScore: 98,
    cells: [
      {
        evaluatorOrdinal: 1,
        evaluatorCode: 'STRUCT_01',
        resultPresence: 'PRESENT',
        status: 'COMPLETED',
        score: 98,
        hasEvidence: true,
      },
      {
        evaluatorOrdinal: 2,
        evaluatorCode: 'STYLE-01',
        resultPresence: 'PRESENT',
        status: 'FAILED',
        score: null,
        hasEvidence: false,
      },
    ],
  }],
};

const detail = {
  runId: 'run-1',
  rowId: 'row-1',
  rowEvaluationId: 'row-evaluation-1',
  content: matrix.items[0].row.content,
  sourceState: 'AVAILABLE',
  contentVisibility: 'FULL',
  displayMetrics: {
    evaluatorResults: [{
      evaluatorCode: 'STRUCT_01',
      evaluatorVersionId: '40000000-0000-4000-8000-000000000001',
      evaluatorVersion: 2,
      definitionDigest: 'a'.repeat(64),
      familyCode: 'CONTENT_QUALITY',
      taskType: 'CONFIGURABLE_EVALUATOR_EXECUTE',
      status: 'COMPLETED',
      applicable: true,
      resultSchemaVersion: 'push-evaluator-result-envelope-v2',
      outcomeCode: null,
      safeSummaryCode: 'NUMERIC_SCORE_AVAILABLE',
      score: 98,
      scoreContribution: 30,
      penaltyContribution: null,
      decisionAuthority: 'ADVISORY_ONLY',
      rawScore: 0.98,
      reason: 'Структура сообщения соответствует требованиям.',
      evidence: [{ field: 'description', quote: 'Оплатите коммунальные услуги', occurrence: 1 }],
      scoreScaleVersion: 'push-evaluator-score-scale-v1',
      applicability: 'APPLICABLE',
      executionStatus: 'COMPLETED',
      scoreGroupId: 'QUALITY',
      configuredFormulaWeight: 0.4,
      effectiveFormulaWeight: 0.4,
      weightedFormulaContribution: 0.3,
    }],
  },
  semanticStages: [{
    stageAttemptId: 'stage-1',
    taskType: 'CONFIGURABLE_EVALUATOR_EXECUTE',
    itemRef: 'STRUCT_01',
    evaluatorCode: 'STRUCT_01',
    evaluatorVersionId: '40000000-0000-4000-8000-000000000001',
    evaluatorVersion: 2,
    evaluatorPromptVersion: 'prompt-v2',
    attemptNumber: 1,
    status: 'COMPLETED',
    modelFingerprint: 'model-test',
    promptVersion: 'prompt-v2',
    rubricVersion: 'rubric-v1',
    outputSchemaVersion: 'push-evaluator-result-envelope-v2',
    semanticExecutionId: 'execution-1',
    failureReasonCode: null,
    inputTokens: 100,
    outputTokens: 20,
    latencyMillis: 840,
    startedAt: '2026-08-28T11:59:58Z',
    completedAt: '2026-08-28T12:00:00Z',
  }],
  semanticExecutionRef: 'execution-1',
  lineage: {
    modelFingerprint: 'model-test',
    profileVersion: 'profile-v2',
    promptVersion: 'prompt-v2',
    rubricVersion: 'rubric-v1',
  },
} as unknown as PushRowDetail;

const renderWorkspace = () => render(
  <QueryClientProvider client={createQueryClient()}>
    <PushAuditTriageWorkspace runId="run-1" />
  </QueryClientProvider>,
);

const setViewportMatch = (matches: boolean) => {
  Object.defineProperty(window, 'matchMedia', {
    configurable: true,
    writable: true,
    value: vi.fn().mockReturnValue({
      matches,
      media: '(max-width: 767px)',
      onchange: null,
      addEventListener: vi.fn(),
      removeEventListener: vi.fn(),
      addListener: vi.fn(),
      removeListener: vi.fn(),
      dispatchEvent: vi.fn(),
    }),
  });
};

describe('PushAuditTriageWorkspace', () => {
  beforeEach(() => {
    navigateMock.mockReset();
    replaceMock.mockReset();
    setViewportMatch(false);
    window.history.replaceState({}, '', '/ai-agent-testing/push-quality/run-1/triage?projectId=project-1');
    vi.mocked(pushApi.getPushEvaluationStatus).mockResolvedValue(run);
    vi.mocked(pushApi.getPushEvaluatorTriageMatrix).mockResolvedValue(matrix);
    vi.mocked(pushApi.getPushRowDetail).mockResolvedValue(detail);
  });

  afterEach(() => {
    cleanup();
  });

  it('renders an accessible row-by-evaluator matrix and deep-links a selected cell', async () => {
    renderWorkspace();

    const matchingCells = await screen.findAllByRole('button', {
      name: /Строка 1, проверка STRUCT_01.*оценка 98 из 100.*Выполнено/u,
    });
    const cell = matchingCells.find(candidate => candidate.hasAttribute('data-cell-key'));
    expect(cell).toBeTruthy();
    expect(screen.getByRole('heading', { name: 'Карта результатов «строки × проверки»' }))
      .toBeTruthy();
    expect(document.querySelector('[data-push-quality-navigation-row="true"]'))
      .not.toBeNull();

    fireEvent.click(cell!);

    expect(replaceMock).toHaveBeenCalledWith(expect.stringContaining(
      'rowId=row-1&evaluatorCode=STRUCT_01',
    ));
  });

  it('loads only the selected row detail and opens the evidence rail from URL state', async () => {
    window.history.replaceState(
      {},
      '',
      '/ai-agent-testing/push-quality/run-1/triage?projectId=project-1&rowId=row-1&evaluatorCode=STRUCT_01',
    );

    renderWorkspace();

    const heading = await screen.findByRole('heading', {
      name: 'Строка 1 × STRUCT_01',
    });
    expect(heading).toBeTruthy();
    expect(screen.getAllByText('Кешбэк за ЖКХ').length).toBeGreaterThan(0);
    await waitFor(() => expect(pushApi.getPushRowDetail).toHaveBeenCalledTimes(1));
    expect(pushApi.getPushRowDetail).toHaveBeenCalledWith(
      'run-1',
      'row-1',
      'row-evaluation-1',
    );

    fireEvent.keyDown(heading, { key: 'Escape' });
    expect(replaceMock).toHaveBeenCalledWith(
      '/ai-agent-testing/push-quality/run-1/triage?projectId=project-1',
    );
  });

  it('keeps nonmatching cells visible but explicitly dimmed for cell filters', async () => {
    window.history.replaceState(
      {},
      '',
      '/ai-agent-testing/push-quality/run-1/triage?projectId=project-1&cellStatus=FAILED',
    );

    renderWorkspace();

    const completedMatches = await screen.findAllByRole('button', {
      name: /Строка 1, проверка STRUCT_01/u,
    });
    const failedMatches = screen.getAllByRole('button', {
      name: /Строка 1, проверка STYLE-01/u,
    });
    const completed = completedMatches.find(candidate => candidate.hasAttribute('data-cell-key'));
    const failed = failedMatches.find(candidate => candidate.hasAttribute('data-cell-key'));
    expect(completed?.getAttribute('data-filter-match')).toBe('false');
    expect(failed?.getAttribute('data-filter-match')).toBe('true');
  });

  it('treats the mobile evidence sheet as a modal and traps forward focus', async () => {
    setViewportMatch(true);
    window.history.replaceState(
      {},
      '',
      '/ai-agent-testing/push-quality/run-1/triage?projectId=project-1&rowId=row-1&evaluatorCode=STRUCT_01',
    );

    renderWorkspace();

    const dialog = await screen.findByRole('dialog', {
      name: 'Строка 1 × STRUCT_01',
    });
    const links = within(dialog).getAllByRole('link');
    links.at(-1)?.focus();
    fireEvent.keyDown(links.at(-1)!, { key: 'Tab' });

    expect(document.activeElement).toBe(within(dialog).getByRole('button', {
      name: 'Закрыть панель доказательств',
    }));
  });

  it('clears URL selection when page-scoped filters hide its row', async () => {
    window.history.replaceState(
      {},
      '',
      '/ai-agent-testing/push-quality/run-1/triage?projectId=project-1&q=нет-совпадений&rowId=row-1&evaluatorCode=STRUCT_01',
    );

    renderWorkspace();

    await waitFor(() => expect(replaceMock).toHaveBeenCalledWith(
      '/ai-agent-testing/push-quality/run-1/triage?projectId=project-1&q=%D0%BD%D0%B5%D1%82-%D1%81%D0%BE%D0%B2%D0%BF%D0%B0%D0%B4%D0%B5%D0%BD%D0%B8%D0%B9',
    ));
    expect(screen.getByText(
      'Панель доказательств закрыта: выбранная ячейка больше не видна в текущем срезе.',
    )).toBeTruthy();
  });

  it('debounces search and writes the canonical page-scoped query parameter', async () => {
    renderWorkspace();

    const searchInput = await screen.findByPlaceholderText('Текст или номер строки');
    fireEvent.change(searchInput, { target: { value: 'ЖКХ' } });

    expect(replaceMock).not.toHaveBeenCalled();
    await waitFor(() => expect(replaceMock).toHaveBeenCalledWith(
      '/ai-agent-testing/push-quality/run-1/triage?projectId=project-1&q=%D0%96%D0%9A%D0%A5',
    ), { timeout: 1_000 });
  });

  it('supports page keyboard navigation and opens evidence with Enter', async () => {
    renderWorkspace();

    const first = (await screen.findAllByRole('button', {
      name: /Строка 1, проверка STRUCT_01/u,
    })).find(candidate => candidate.hasAttribute('data-cell-row'))!;
    const last = screen.getAllByRole('button', {
      name: /Строка 1, проверка STYLE-01/u,
    }).find(candidate => candidate.hasAttribute('data-cell-row'))!;

    first.focus();
    fireEvent.keyDown(first, { key: 'End', ctrlKey: true });
    expect(document.activeElement).toBe(last);

    fireEvent.keyDown(last, { key: 'Home', ctrlKey: true });
    expect(document.activeElement).toBe(first);

    fireEvent.keyDown(first, { key: 'Enter' });
    expect(replaceMock).toHaveBeenCalledWith(expect.stringContaining(
      'rowId=row-1&evaluatorCode=STRUCT_01',
    ));
  });

  it('exposes applicability, outcome, lineage and execution timing in evidence', async () => {
    window.history.replaceState(
      {},
      '',
      '/ai-agent-testing/push-quality/run-1/triage?projectId=project-1&rowId=row-1&evaluatorCode=STRUCT_01',
    );

    renderWorkspace();

    const evidence = await screen.findByTestId('push-triage-evidence');
    await waitFor(() => expect(within(evidence).getByText('APPLICABLE')).toBeTruthy());
    expect(within(evidence).getByText('Результат обработки')).toBeTruthy();
    expect(within(evidence).getByText('execution-1')).toBeTruthy();
    expect(within(evidence).getByText(/профиль profile-v2 · запрос prompt-v2 · правила rubric-v1/u)).toBeTruthy();
    expect(within(evidence).getByText('Структура сообщения соответствует требованиям.')).toBeTruthy();
  });
});
