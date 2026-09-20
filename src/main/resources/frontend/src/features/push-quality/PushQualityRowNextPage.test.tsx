import { QueryClientProvider } from '@tanstack/react-query';
import type { ReactNode } from 'react';
import toast from 'react-hot-toast';
import {
  cleanup,
  createEvent,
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
import { useUserStore } from '../../state/useUserStore';
import * as pushApi from './api';
import * as globalEvaluatorApi from './pushGlobalEvaluatorApi';
import * as profilePublicationApi from './pushEvaluatorProfileV1Api';
import { PushQualityRowNextPage } from './PushQualityRowNextPage';
import type { PushEvaluatorRow, PushRowDetail } from './types';

vi.mock('../../hooks/useRouter', () => ({
  useRouter: () => ({
    navigate: vi.fn(),
    pathname: window.location.pathname,
    search: window.location.search,
  }),
}));

vi.mock('react-hot-toast', () => ({
  default: {
    error: vi.fn(),
    success: vi.fn(),
  },
}));

vi.mock('./PushQualitySectionShell', () => ({
  PushQualitySectionShell: ({
    children,
    title,
    breadcrumbTitleMeta,
    breadcrumbTitleTooltip,
    breadcrumbTitleAction,
    breadcrumbTitleMetaAction,
    hideSectionNavigation,
  }: {
    children: ReactNode;
    title: string;
    breadcrumbTitleMeta?: string | null;
    breadcrumbTitleTooltip?: ReactNode;
    breadcrumbTitleAction?: {
      ariaLabel: string;
      onClick: () => void;
    };
    breadcrumbTitleMetaAction?: {
      ariaLabel: string;
      expanded: boolean;
      onClick: () => void;
    };
    hideSectionNavigation?: boolean;
  }) => (
    <div>
      {!hideSectionNavigation && (
        <div
          data-section-navigation="true"
          data-push-quality-navigation-row="true"
        />
      )}
      <div data-testid="section-shell-title">
        {breadcrumbTitleAction ? (
          <button
            type="button"
            data-push-quality-breadcrumb-title-action="true"
            aria-label={breadcrumbTitleAction.ariaLabel}
            onClick={breadcrumbTitleAction.onClick}
          >
            {title}
          </button>
        ) : title}
        {breadcrumbTitleMeta ? ' ' : null}
        {breadcrumbTitleMeta && breadcrumbTitleMetaAction ? (
          <button
            type="button"
            data-push-quality-breadcrumb-title-meta-action="true"
            aria-label={breadcrumbTitleMetaAction.ariaLabel}
            aria-haspopup="dialog"
            aria-expanded={breadcrumbTitleMetaAction.expanded}
            onClick={breadcrumbTitleMetaAction.onClick}
          >
            {breadcrumbTitleMeta}
          </button>
        ) : breadcrumbTitleMeta}
      </div>
      {breadcrumbTitleTooltip && (
        <div data-testid="breadcrumb-title-tooltip-content">
          {breadcrumbTitleTooltip}
        </div>
      )}
      {children}
    </div>
  ),
}));

vi.mock('./api', () => ({
  cancelPushRowEvaluation: vi.fn(),
  createPushRowEvaluation: vi.fn(),
  getPushEvaluationStatus: vi.fn(),
  getPushEvaluatorRows: vi.fn(),
  getPushRowDetail: vi.fn(),
  getPushSemanticExchange: vi.fn(),
  retryPushRowEvaluation: vi.fn(),
}));

vi.mock('./pushGlobalEvaluatorApi', () => ({
  listGlobalPushEvaluators: vi.fn(),
}));

const clipboardWriteText = vi.fn<(value: string) => Promise<void>>();

vi.mock('./pushEvaluatorProfileV1Api', () => ({
  getPushEvaluatorProfileV1Publication: vi.fn(),
}));

vi.mock('./PushGlobalEvaluatorCatalogPage', () => ({
  PushGlobalEvaluatorEditor: ({
    evaluatorCode,
    evaluatorVersionId,
  }: {
    evaluatorCode: string;
    evaluatorVersionId: string;
  }) => (
    <div data-testid="global-evaluator-editor">
      Редактор {evaluatorCode} · {evaluatorVersionId}
    </div>
  ),
}));

const detail: PushRowDetail = {
  runId: 'run-1',
  rowId: 'row-1',
  rowEvaluationId: 'evaluation-1',
  revisionNumber: 1,
  trigger: 'INITIAL',
  evaluationStatus: 'COMPLETED',
  contributesToBatchVerdict: true,
  rowVersion: 1,
  etag: 'etag-1',
  reviewVersion: 1,
  semanticCachePolicy: 'DEFAULT',
  cacheStatus: 'MISS',
  semanticExecutionRef: null,
  rowNumber: 4,
  id: 'user-42',
  contentHash: 'content-hash',
  sourceState: 'AVAILABLE',
  contentVisibility: 'VISIBLE',
  systemVerdict: 'WARN',
  effectiveVerdict: 'WARN',
  qualityScore: 86.875,
  maxSeverity: null,
  requiresManualReview: false,
  semanticState: 'COMPLETED',
  semanticStages: [{
    stageAttemptId: 'stage-attempt-1',
    taskType: 'CONFIGURABLE_EVALUATOR',
    itemRef: 'evaluator:item-1:tov_user_benefit',
    evaluatorCode: 'TOV_USER_BENEFIT',
    evaluatorVersionId: '11111111-1111-4111-8111-111111111111',
    evaluatorVersion: 3,
    evaluatorPromptVersion: 'prompt-v3',
    attemptNumber: 1,
    status: 'COMPLETED',
    modelFingerprint: 'model-fingerprint',
    promptVersion: 'prompt-v3',
    rubricVersion: 'rubric-v2',
    outputSchemaVersion: 'push-configurable-evaluator-score-v2',
    semanticExecutionId: 'semantic-execution-1',
    failureReasonCode: null,
    inputTokens: 120,
    outputTokens: 24,
    latencyMillis: 900,
    startedAt: '2026-08-14T12:00:00Z',
    completedAt: '2026-08-14T12:00:01Z',
  }],
  reviewState: 'NOT_REQUIRED',
  content: {
    title: 'Сладкая минутка 🍦',
    description: 'Мороженое и шоколад из приложения привезём',
    insightTitle: 'Интерес к десертам',
    insightDescription: 'Пользователь трижды открывал категорию мороженого',
  },
  displayMetrics: {
    subjectCandidateCount: 3,
    subjectEffectiveVariantCount: 1.42,
    userPushFindingCodes: [
      'USER_PUSH_NEAR_DUPLICATE',
      'USER_EFFECTIVE_VARIANT_COUNT_LOW',
    ],
    evaluatorResults: [{
      evaluatorCode: 'TOV_USER_BENEFIT',
      evaluatorVersionId: '11111111-1111-4111-8111-111111111111',
      evaluatorVersion: 3,
      definitionDigest: 'd'.repeat(64),
      familyCode: 'STYLE',
      taskType: 'CONFIGURABLE_EVALUATOR',
      status: 'COMPLETED',
      applicable: true,
      resultSchemaVersion: 'push-evaluator-result-envelope-v2',
      outcomeCode: null,
      safeSummaryCode: 'NUMERIC_SCORE_OBSERVED',
      score: 86.875,
      scoreContribution: 86.875,
      penaltyContribution: 0,
      decisionAuthority: 'ADVISORY',
      rawScore: 0.86875,
      reason: 'Польза для пользователя сформулирована недостаточно явно.',
      evidence: [{ field: 'DESCRIPTION', quote: 'из приложения привезём', occurrence: 1 }],
      scoreScaleVersion: 'score-scale-v1',
      applicability: 'APPLICABLE',
      executionStatus: 'COMPLETED',
      scoreGroupId: 'STYLE',
      configuredFormulaWeight: 0.2,
      effectiveFormulaWeight: 0.2,
      weightedFormulaContribution: 0.05,
    }],
  },
  dimensions: {},
  findings: [],
  corpus: {
    status: 'CALCULATED',
    basisRunId: null,
    duplicateType: null,
    clusterId: null,
    clusterSize: 0,
    semanticNearDuplicate: false,
    canonicalForBatchVerdict: true,
  },
  lineage: {
    initialRowEvaluationId: 'evaluation-1',
    latestRowEvaluationId: 'evaluation-1',
    profileVersion: 'profile-v1',
    ruleVersion: 'rule-v1',
    promptVersion: 'prompt-v1',
    rubricVersion: 'rubric-v1',
    modelCapabilityProfileVersion: 'model-profile-v1',
    modelFingerprint: 'model-fingerprint',
    sourceSha256: 'source-sha',
    configFingerprint: 'config-fingerprint',
    evaluatedAt: '2026-08-14T12:00:00Z',
  },
  revisionHistory: [],
  allowedActions: [],
};

beforeEach(() => {
  const tooltipRoot = document.createElement('div');
  tooltipRoot.id = 'tooltip-root';
  document.body.appendChild(tooltipRoot);
  clipboardWriteText.mockReset().mockResolvedValue(undefined);
  vi.mocked(toast.error).mockReset();
  vi.mocked(toast.success).mockReset();
  Object.defineProperty(navigator, 'clipboard', {
    configurable: true,
    value: { writeText: clipboardWriteText },
  });
  useUserStore.getState().setAuthenticatedUser({
    id: 'admin-1',
    username: 'admin',
    name: 'Администратор',
    email: 'admin@example.invalid',
    initials: 'А',
    roles: ['ADMIN'],
    permissions: ['PUSH_QUALITY_PROMPT_EDIT'],
  });
  vi.mocked(pushApi.getPushSemanticExchange).mockImplementation(async (
    runId,
    rowId,
    rowEvaluationId,
    stageAttemptId,
  ) => ({
    contractVersion: 'push-score-explanation-v1',
    runId,
    rowId,
    rowEvaluationId,
    stageAttemptId,
    taskType: 'CONFIGURABLE_EVALUATOR',
    attemptNumber: 1,
    attemptStatus: 'COMPLETED',
    failureReasonCode: null,
    startedAt: '2026-08-14T12:00:00Z',
    completedAt: '2026-08-14T12:00:01Z',
    retentionDeadline: '2026-08-15T12:00:00Z',
    requestState: 'AVAILABLE',
    requestReasonCode: null,
    request: null,
    llmRequestText: '[system]\nПроверь сообщение\n[user]\n{"title":"Сладкая минутка"}',
    responseState: 'AVAILABLE',
    responseReasonCode: null,
    response: {
      representation: 'NORMALIZED_ACCEPTED_TYPED_RESULT',
      schemaVersion: 'test-v1',
      payload: { score: 25, reason: 'Недостаточно явно' },
      outputFingerprint: 'output-fingerprint',
    },
    llmResponseText: '{"score":25,"reason":"Недостаточно явно"}',
    llmResponseUnavailableReason: null,
    rawProviderResponseStored: false,
    reasoningStored: false,
  }));
});

afterEach(() => {
  cleanup();
  document.getElementById('tooltip-root')?.remove();
  window.history.replaceState({}, '', '/');
  useUserStore.getState().markAnonymous();
  window.localStorage.removeItem('push-quality-row-evidence-height-v1');
  window.localStorage.removeItem('push-quality-row-decision-rail-width-v1');
  window.localStorage.removeItem('push-quality-row-llm-payload-split-v1');
  window.localStorage.removeItem('push-quality-row-llm-payload-preferences-v1');
  window.localStorage.removeItem('push-quality-row-next-display-preferences-v1');
  window.localStorage.removeItem(
    'table-settings-push-quality-row-evidence-matrix-v3',
  );
  window.localStorage.removeItem(
    'table-settings-push-quality-evaluator-message-matrix-v1',
  );
  vi.restoreAllMocks();
});

describe('PushQualityRowNextPage', () => {
  const prepareExactEvaluatorRoute = () => {
    window.history.replaceState(
      {},
      '',
      '/ai-agent-testing/push-quality/run-1/rows/row-1/next'
      + '/evaluations/evaluation-1?projectId=project-1'
      + '&evaluatorCode=TOV_USER_BENEFIT',
    );
    vi.mocked(pushApi.getPushEvaluatorRows).mockResolvedValue({
      runId: 'run-1',
      page: 0,
      size: 20,
      totalItems: 1,
      totalPages: 1,
      items: [{
        rowId: 'row-1',
        rowEvaluationId: 'evaluation-1',
        rowNumber: 4,
        id: 'user-42',
        content: detail.content,
        status: 'COMPLETED',
        score: 86.875,
        reason: 'Проверка выполнена.',
        inputTokens: 120,
        outputTokens: 24,
        processingDurationMillis: 900,
        usageAvailable: true,
        detailUrl: '/api/v1/push-evaluations/run-1/rows/row-1',
      }],
    });
    vi.mocked(pushApi.getPushRowDetail).mockResolvedValue(detail);
    vi.mocked(pushApi.getPushEvaluationStatus).mockResolvedValue({
      projectId: 'project-1',
      sourceFilename: 'input.csv',
    } as Awaited<ReturnType<typeof pushApi.getPushEvaluationStatus>>);
    vi.mocked(globalEvaluatorApi.listGlobalPushEvaluators).mockResolvedValue({
      contractVersion: 'push-global-evaluator-contract-v1',
      evaluators: [{
        evaluatorCode: 'TOV_USER_BENEFIT',
        familyCode: 'STYLE',
        label: 'Польза для пользователя',
        description: '',
        lifecycleState: 'ACTIVE',
        definitionRevision: 1,
        currentVersionId: '11111111-1111-4111-8111-111111111111',
        productionVersionId: '11111111-1111-4111-8111-111111111111',
        updatedAt: '2026-08-14T12:00:00Z',
      }],
    });
  };

  const renderExactEvaluatorRoute = () => render(
    <QueryClientProvider client={createQueryClient()}>
      <PushQualityRowNextPage
        runId="run-1"
        rowId="row-1"
        rowEvaluationId="evaluation-1"
      />
    </QueryClientProvider>,
  );

  it('preserves an exact row revision from the route in evaluator mode', async () => {
    prepareExactEvaluatorRoute();
    renderExactEvaluatorRoute();

    await waitFor(() => expect(pushApi.getPushRowDetail).toHaveBeenCalledWith(
      'run-1',
      'row-1',
      'evaluation-1',
    ));
  });

  it('retries the selected exchange without displaying stale exchange data', async () => {
    prepareExactEvaluatorRoute();
    const getExchange = vi.mocked(pushApi.getPushSemanticExchange);
    const defaultGetExchange = getExchange.getMockImplementation();
    if (!defaultGetExchange) throw new Error('Missing exchange mock implementation');
    const retryResponse = 'Ответ сохранён после повтора';
    getExchange
      .mockRejectedValueOnce(new Error('Сохранённый обмен временно недоступен.'))
      .mockImplementationOnce(async (...args) => ({
        ...await defaultGetExchange(...args),
        llmResponseText: retryResponse,
      }));

    renderExactEvaluatorRoute();

    expect(await screen.findByText(
      'Не удалось загрузить сохранённые запрос и ответ модели.',
    )).toBeTruthy();
    expect(screen.queryByRole('region', {
      name: 'Ответ языковой модели',
    })).toBeNull();
    const retry = screen.getByRole('button', { name: 'Повторить загрузку' });
    const callsBeforeRetry = getExchange.mock.calls.length;
    fireEvent.click(retry);

    const response = await screen.findByRole('region', {
      name: 'Ответ языковой модели',
    });
    expect(response.textContent).toContain(retryResponse);
    expect(getExchange.mock.calls.length).toBe(callsBeforeRetry + 1);
    expect(getExchange).toHaveBeenCalledWith(
      'run-1',
      'row-1',
      'evaluation-1',
      'stage-attempt-1',
    );
  });

  it('does not infer an LLM exchange when the row route has no evaluator coordinate', async () => {
    window.history.replaceState(
      {},
      '',
      '/ai-agent-testing/push-quality/run-1/rows/row-1/next?projectId=project-1',
    );
    const evaluatedResult = detail.displayMetrics.evaluatorResults[0];
    vi.mocked(pushApi.getPushRowDetail).mockResolvedValue({
      ...detail,
      displayMetrics: {
        ...detail.displayMetrics,
        evaluatorResults: [{
          ...evaluatedResult,
          evaluatorCode: 'TOV_PRODUCT_SCENARIO_FIT',
          evaluatorVersionId: '22222222-2222-4222-8222-222222222222',
          evaluatorVersion: 6,
          status: 'SKIPPED',
          applicable: false,
          score: null,
          scoreContribution: null,
          rawScore: null,
          reason: 'Не применялась',
          applicability: 'NOT_APPLICABLE',
          executionStatus: 'NOT_CALLED',
        }, evaluatedResult],
      },
    });
    vi.mocked(pushApi.getPushEvaluationStatus).mockResolvedValue({
      projectId: 'project-1',
      sourceFilename: 'input.csv',
    } as Awaited<ReturnType<typeof pushApi.getPushEvaluationStatus>>);
    vi.mocked(globalEvaluatorApi.listGlobalPushEvaluators).mockResolvedValue({
      contractVersion: 'push-global-evaluator-contract-v1',
      evaluators: [{
        evaluatorCode: 'TOV_USER_BENEFIT',
        familyCode: 'STYLE',
        label: 'Польза для пользователя',
        description: '',
        lifecycleState: 'ACTIVE',
        definitionRevision: 1,
        currentVersionId: '11111111-1111-4111-8111-111111111111',
        productionVersionId: '11111111-1111-4111-8111-111111111111',
        updatedAt: '2026-08-14T12:00:00Z',
      }],
    });
    render(
      <QueryClientProvider client={createQueryClient()}>
        <PushQualityRowNextPage runId="run-1" rowId="row-1" />
      </QueryClientProvider>,
    );

    expect(await screen.findByText(
      'Проверка не зафиксирована в ссылке. Выберите её в матрице, чтобы открыть точное доказательство.',
    )).not.toBeNull();
    expect(pushApi.getPushSemanticExchange).not.toHaveBeenCalled();

    const matrix = screen.getByRole('table', {
      name: 'Все проверки для строки',
    });
    expect(getComputedStyle(within(matrix).getAllByRole('row')[0]).gridTemplateColumns)
      .toContain('minmax(240px, max-content) minmax(240px, 1fr)');
    const selectedRow = screen.getByRole('link', {
      name: 'Польза для пользователя',
    }).closest('[role="row"]');
    expect(selectedRow).not.toBeNull();
    fireEvent.click(within(selectedRow!).getByText('Рассчитано'));
    await waitFor(() => expect(pushApi.getPushSemanticExchange).toHaveBeenCalledWith(
      'run-1',
      'row-1',
      'evaluation-1',
      'stage-attempt-1',
    ));
    expect(within(matrix).getByRole('link', {
      name: 'Польза для пользователя',
    })).not.toBeNull();
  });

  it('renders retained row metadata when the message content is unavailable', async () => {
    vi.mocked(pushApi.getPushRowDetail).mockResolvedValue({
      ...detail,
      content: null,
    });
    vi.mocked(pushApi.getPushEvaluationStatus).mockResolvedValue({
      projectId: 'project-1',
      sourceFilename: 'input.csv',
    } as Awaited<ReturnType<typeof pushApi.getPushEvaluationStatus>>);
    vi.mocked(globalEvaluatorApi.listGlobalPushEvaluators).mockResolvedValue({
      contractVersion: 'push-global-evaluator-contract-v1',
      evaluators: [],
    });

    const { container } = render(
      <QueryClientProvider client={createQueryClient()}>
        <PushQualityRowNextPage runId="run-1" rowId="row-1" />
      </QueryClientProvider>,
    );

    expect((await screen.findByTestId('section-shell-title')).textContent)
      .toBe('user-42 (строка)');
    expect(screen.queryByTestId('breadcrumb-title-tooltip-content')).toBeNull();
    expect(container.querySelector('[data-push-quality-row-next-page]')
      ?.hasAttribute('data-button-depth')).toBe(false);
    expect(screen.getByText('Содержимое недоступно.')).toBeTruthy();
  });

  it('resets table controls when another row page opens', async () => {
    window.history.replaceState(
      {},
      '',
      '/ai-agent-testing/push-quality/run-1/rows/row-1/next?projectId=project-1',
    );
    vi.mocked(pushApi.getPushRowDetail).mockImplementation(async (
      _runId,
      targetRowId,
    ) => ({
      ...detail,
      rowId: targetRowId,
      rowEvaluationId: targetRowId === 'row-2'
        ? 'evaluation-2'
        : detail.rowEvaluationId,
      content: {
        ...detail.content!,
        title: targetRowId === 'row-2' ? 'Вторая строка' : detail.content!.title,
      },
    }));
    vi.mocked(pushApi.getPushEvaluationStatus).mockResolvedValue({
      projectId: 'project-1',
      sourceFilename: 'input.csv',
    } as Awaited<ReturnType<typeof pushApi.getPushEvaluationStatus>>);
    vi.mocked(globalEvaluatorApi.listGlobalPushEvaluators).mockResolvedValue({
      contractVersion: 'push-global-evaluator-contract-v1',
      evaluators: [{
        evaluatorCode: 'TOV_USER_BENEFIT',
        familyCode: 'STYLE',
        label: 'Польза для пользователя',
        description: 'Проверяет, сформулирована ли польза для пользователя.',
        lifecycleState: 'ACTIVE',
        definitionRevision: 1,
        currentVersionId: '11111111-1111-4111-8111-111111111111',
        productionVersionId: '11111111-1111-4111-8111-111111111111',
        updatedAt: '2026-08-14T12:00:00Z',
      }],
    });
    const client = createQueryClient();
    const page = (rowId: string) => (
      <QueryClientProvider client={client}>
        <PushQualityRowNextPage runId="run-1" rowId={rowId} />
      </QueryClientProvider>
    );
    const { rerender } = render(page('row-1'));

    await screen.findByRole('heading', { name: 'Все проверки для строки' });
    expect(screen.getByRole('tab', { name: 'Все 1' }).getAttribute('aria-selected'))
      .toBe('true');
    expect(screen.queryByRole('button', { name: /^Группировка:/ })).toBeNull();
    fireEvent.click(screen.getByRole('tab', { name: 'Требуют внимания 1' }));
    fireEvent.change(screen.getByRole('searchbox', {
      name: 'Поиск результатов матрицы',
    }), { target: { value: 'Польза' } });
    fireEvent.click(within(screen.getByRole('columnheader', {
      name: 'Оценка',
    })).getByRole('button', { name: 'Оценка' }));
    expect(window.localStorage.getItem(
      'push-quality-row-next-display-preferences-v1',
    )).toBeNull();

    window.history.replaceState(
      {},
      '',
      '/ai-agent-testing/push-quality/run-1/rows/row-2/next?projectId=project-1',
    );
    rerender(page('row-2'));

    await waitFor(() => {
      expect(screen.getByTestId('section-shell-title').textContent)
        .toBe('Вторая строка (строка)');
      expect(screen.queryByRole('button', { name: /^Группировка:/ })).toBeNull();
      expect(screen.getByRole('tab', {
        name: 'Все 1',
      }).getAttribute('aria-selected')).toBe('true');
      expect((screen.getByRole('searchbox', {
        name: 'Поиск результатов матрицы',
      }) as HTMLInputElement).value).toBe('');
      expect(screen.getByRole('columnheader', { name: 'Название проверки' })
        .getAttribute('aria-sort')).toBe('ascending');
    });
  });

  it('sorts the complete evidence matrix and keeps the selected numbered page', async () => {
    window.history.replaceState(
      {},
      '',
      '/ai-agent-testing/push-quality/run-1/rows/row-1/next?projectId=project-1',
    );
    const baseResult = detail.displayMetrics.evaluatorResults[0];
    const matrixResults = Array.from({ length: 42 }, (_, index) => ({
      ...baseResult,
      evaluatorCode: `TEST_CHECK_${String(index).padStart(2, '0')}`,
      evaluatorVersionId: `${String(index + 1).padStart(8, '0')}`
        + '-1111-4111-8111-111111111111',
      evaluatorVersion: index + 1,
      score: index >= 10 ? 100 : 50,
      scoreContribution: index >= 10 ? 100 : 50,
      rawScore: index >= 10 ? 1 : 0.5,
      reason: `Результат проверки ${index}`,
    }));
    vi.mocked(pushApi.getPushRowDetail).mockResolvedValue({
      ...detail,
      displayMetrics: {
        ...detail.displayMetrics,
        evaluatorResults: matrixResults,
      },
    });
    vi.mocked(pushApi.getPushEvaluationStatus).mockResolvedValue({
      projectId: 'project-1',
      sourceFilename: 'input.csv',
    } as Awaited<ReturnType<typeof pushApi.getPushEvaluationStatus>>);
    vi.mocked(globalEvaluatorApi.listGlobalPushEvaluators).mockResolvedValue({
      contractVersion: 'push-global-evaluator-contract-v1',
      evaluators: matrixResults.map((result, index) => ({
        evaluatorCode: result.evaluatorCode,
        familyCode: 'STYLE',
        label: index === 11
          ? 'Актуальное начало полного списка'
          : index === 10
            ? 'Явный конец полного списка'
            : `Проверка ${String(index).padStart(2, '0')}`,
        description: '',
        lifecycleState: 'ACTIVE',
        definitionRevision: 1,
        currentVersionId: result.evaluatorVersionId,
        productionVersionId: result.evaluatorVersionId,
        updatedAt: '2026-08-14T12:00:00Z',
      })),
    });

    render(
      <QueryClientProvider client={createQueryClient()}>
        <PushQualityRowNextPage runId="run-1" rowId="row-1" />
      </QueryClientProvider>,
    );

    const matrix = await screen.findByRole('table', {
      name: 'Все проверки для строки',
    });
    const pageSizeButton = await screen.findByRole('button', {
      name: 'Изменить количество отображаемых строк: 1-20 из 42',
    });
    fireEvent.click(pageSizeButton);
    fireEvent.click(screen.getByRole('menuitem', { name: '10 строк' }));
    await waitFor(() => {
      const rows = within(matrix).getAllByRole('row').slice(1)
        .filter(row => within(row).queryByRole('rowheader') === null);
      expect(rows).toHaveLength(10);
      expect(within(rows[0]).getByText('Актуальное начало полного списка'))
        .toBeTruthy();
      expect(screen.getByRole('button', {
        name: 'Изменить количество отображаемых строк: 1-10 из 42',
      })).toBeTruthy();
    });

    fireEvent.click(screen.getByRole('button', { name: 'Страница 5' }));

    await waitFor(() => {
      expect(screen.getByRole('button', { name: 'Страница 5' })
        .getAttribute('aria-current')).toBe('page');
      const rows = within(matrix).getAllByRole('row').slice(1)
        .filter(row => within(row).queryByRole('rowheader') === null);
      expect(rows).toHaveLength(2);
      expect(within(rows[0]).getByText('Проверка 41')).toBeTruthy();
      expect(within(rows[1]).getByText('Явный конец полного списка')).toBeTruthy();
      expect(screen.getByRole('button', {
        name: 'Изменить количество отображаемых строк: 41-42 из 42',
      })).toBeTruthy();
    });
  });

  it('focuses the evaluator requested by the aggregate results table', async () => {
    window.history.replaceState(
      {},
      '',
      '/ai-agent-testing/push-quality/run-1/rows/row-1/next'
      + '?projectId=project-1&evaluatorCode=TOV_TITLE_LENGTH'
      + '#push-row-next-evidence',
    );
    const focusedDetail: PushRowDetail = {
      ...detail,
      displayMetrics: {
        ...detail.displayMetrics,
        evaluatorResults: [
          ...detail.displayMetrics.evaluatorResults,
          {
            ...detail.displayMetrics.evaluatorResults[0],
            evaluatorCode: 'TOV_TITLE_LENGTH',
            evaluatorVersionId: '22222222-2222-4222-8222-222222222222',
            evaluatorVersion: 4,
            score: 100,
            scoreContribution: 100,
            rawScore: 1,
            reason: 'Длина заголовка соответствует ограничению.',
            evidence: [{ field: 'TITLE', quote: 'Сладкая минутка', occurrence: 1 }],
            effectiveFormulaWeight: 0.1,
            weightedFormulaContribution: 0.1,
          },
        ],
      },
    };
    const secondDetail: PushRowDetail = {
      ...focusedDetail,
      rowId: 'row-2',
      rowEvaluationId: 'evaluation-2',
      rowNumber: 5,
      content: {
        title: 'Кофе к завтраку',
        description: 'Свежая обжарка уже в приложении',
        insightTitle: 'Интерес к кофе',
        insightDescription: 'Два просмотра категории',
      },
    };
    vi.mocked(pushApi.getPushEvaluatorRows).mockResolvedValue({
      runId: 'run-1',
      page: 0,
      size: 20,
      totalItems: 2,
      totalPages: 1,
      items: [
        {
          rowId: 'row-1',
          rowEvaluationId: 'evaluation-1',
          rowNumber: 4,
          id: 'user-42',
          content: focusedDetail.content,
          status: 'COMPLETED',
          score: 100,
          reason: 'Длина заголовка соответствует ограничению.',
          inputTokens: 120,
          outputTokens: 24,
          processingDurationMillis: 900,
          usageAvailable: true,
          detailUrl: '/api/v1/push-evaluations/run-1/rows/row-1',
        },
        {
          rowId: 'row-2',
          rowEvaluationId: 'evaluation-2',
          rowNumber: 5,
          id: 'user-43',
          content: secondDetail.content,
          status: 'COMPLETED',
          score: 50,
          reason: 'Заголовок близок к предельной длине.',
          inputTokens: 80,
          outputTokens: 20,
          processingDurationMillis: 1_500,
          usageAvailable: true,
          detailUrl: '/api/v1/push-evaluations/run-1/rows/row-2',
        },
      ],
    });
    vi.mocked(pushApi.getPushRowDetail).mockImplementation(async (_runId, rowId) => (
      rowId === 'row-2' ? secondDetail : focusedDetail
    ));
    vi.mocked(pushApi.getPushEvaluationStatus).mockResolvedValue({
      projectId: 'project-1',
      sourceFilename: 'input.csv',
    } as Awaited<ReturnType<typeof pushApi.getPushEvaluationStatus>>);
    vi.mocked(globalEvaluatorApi.listGlobalPushEvaluators).mockResolvedValue({
      contractVersion: 'push-global-evaluator-contract-v1',
      evaluators: [
        {
          evaluatorCode: 'TOV_USER_BENEFIT',
          familyCode: 'STYLE',
          label: 'Польза для пользователя',
          description: '',
          lifecycleState: 'ACTIVE',
          definitionRevision: 1,
          currentVersionId: '11111111-1111-4111-8111-111111111111',
          productionVersionId: '11111111-1111-4111-8111-111111111111',
          updatedAt: '2026-08-14T12:00:00Z',
        },
        {
          evaluatorCode: 'TOV_TITLE_LENGTH',
          familyCode: 'STYLE',
          label: 'Длина заголовка',
          description: '',
          lifecycleState: 'ACTIVE',
          definitionRevision: 1,
          currentVersionId: '22222222-2222-4222-8222-222222222222',
          productionVersionId: '22222222-2222-4222-8222-222222222222',
          updatedAt: '2026-08-14T12:00:00Z',
        },
      ],
    });
    window.localStorage.setItem(
      'table-settings-push-quality-evaluator-message-matrix-v1',
      JSON.stringify({
        columnOrderRevision: 2,
        columnVisibilityRevision: 1,
        columns: [
          { key: 'tokens', order: 5, visible: true },
          { key: 'processingDurationMillis', order: 6, visible: true },
        ],
      }),
    );

    render(
      <QueryClientProvider client={createQueryClient()}>
        <PushQualityRowNextPage runId="run-1" rowId="row-1" />
      </QueryClientProvider>,
    );

    expect(await screen.findByRole('heading', { name: 'Все проверяемые строки' }))
      .toBeTruthy();
    await waitFor(() => {
      expect(screen.getByTestId('section-shell-title').textContent)
        .toBe('Длина заголовка (проверка)');
    });
    const evaluatorTitleCopy = screen.getByRole('button', {
      name: 'Копировать название проверки «Длина заголовка»',
    });
    fireEvent.click(evaluatorTitleCopy);
    await waitFor(() => {
      expect(clipboardWriteText).toHaveBeenCalledWith('Длина заголовка');
      expect(toast.success).toHaveBeenCalledWith(
        'Название проверки скопировано.',
      );
    });
    expect(screen.queryByRole('dialog', { name: 'Длина заголовка' })).toBeNull();
    const evaluatorBreadcrumbTrigger = screen.getByRole('button', {
      name: 'Открыть проверку «Длина заголовка»',
    });
    expect(evaluatorBreadcrumbTrigger.getAttribute('aria-expanded')).toBe('false');
    fireEvent.click(evaluatorBreadcrumbTrigger);
    const evaluatorDrawer = await screen.findByRole('dialog', {
      name: 'Длина заголовка',
    });
    expect(evaluatorBreadcrumbTrigger.getAttribute('aria-expanded')).toBe('true');
    expect(within(evaluatorDrawer).getByText(
      'Редактор TOV_TITLE_LENGTH · 22222222-2222-4222-8222-222222222222',
    )).toBeTruthy();
    const previousMessageButton = within(evaluatorDrawer).getByRole('button', {
      name: 'Предыдущее сообщение',
    }) as HTMLButtonElement;
    const nextMessageButton = within(evaluatorDrawer).getByRole('button', {
      name: 'Следующее сообщение',
    }) as HTMLButtonElement;
    expect(previousMessageButton.disabled).toBe(true);
    expect(nextMessageButton.disabled).toBe(false);
    fireEvent.click(nextMessageButton);
    await waitFor(() => {
      expect(within(screen.getByRole('complementary', {
        name: 'Итог и сообщение',
      })).getByText('Строка 5')).toBeTruthy();
    });
    fireEvent.click(within(evaluatorDrawer).getByRole('button', {
      name: 'Предыдущее сообщение',
    }));
    await waitFor(() => {
      expect(within(screen.getByRole('complementary', {
        name: 'Итог и сообщение',
      })).getByText('Строка 4')).toBeTruthy();
    });
    expect(evaluatorBreadcrumbTrigger.getAttribute('aria-label'))
      .toBe('Закрыть проверку «Длина заголовка»');
    fireEvent.click(evaluatorBreadcrumbTrigger);
    await waitFor(() => {
      expect(screen.queryByRole('dialog', { name: 'Длина заголовка' })).toBeNull();
      expect(evaluatorBreadcrumbTrigger.getAttribute('aria-expanded')).toBe('false');
    });
    const reopenedEvaluatorBreadcrumbTrigger = screen.getByRole('button', {
      name: 'Открыть проверку «Длина заголовка»',
    });
    fireEvent.click(reopenedEvaluatorBreadcrumbTrigger);
    await screen.findByRole('dialog', { name: 'Длина заголовка' });
    fireEvent.keyDown(document, { key: 'Escape' });
    await waitFor(() => {
      expect(screen.queryByRole('dialog', { name: 'Длина заголовка' })).toBeNull();
      expect(document.activeElement).toBe(reopenedEvaluatorBreadcrumbTrigger);
    });
    const messageSection = screen.getByRole('region', {
      name: 'Все проверяемые строки',
    });
    const globalMessageSearch = within(messageSection).getByRole('searchbox', {
      name: 'Поиск по всем сообщениям проверки',
    });
    const evaluatorFilterTabs = within(messageSection).getByRole('tablist', {
      name: 'Фильтр сообщений выбранной проверки',
    });
    expect(within(evaluatorFilterTabs).getByRole('tab', {
      name: 'Все 2',
    }).getAttribute('aria-selected')).toBe('true');
    const evaluatorFilterRoot = evaluatorFilterTabs.closest(
      '[data-table-status-filter="true"]',
    );
    expect(evaluatorFilterRoot).not.toBeNull();
    expect(evaluatorFilterRoot?.getAttribute('data-emphasis')).toBe('subtle');
    expect(evaluatorFilterTabs.closest('[data-toggle-group-nav="true"]'))
      .not.toBeNull();
    const messageSearchRoot = globalMessageSearch.closest(
      '[data-search-input-root="true"]',
    );
    expect(messageSearchRoot).not.toBeNull();
    expect(messageSearchRoot?.className).not.toContain('evaluatorRowSearch');
    const headerPagination = messageSection.querySelector(
      '[data-table-pagination-placement="header"]',
    );
    expect(headerPagination).not.toBeNull();
    expect(messageSection.querySelector('[data-table-pagination-placement="footer"]'))
      .toBeNull();
    expect(within(headerPagination as HTMLElement).getByRole('button', {
      name: /Изменить количество отображаемых строк/,
    })).toBeTruthy();
    expect(within(headerPagination as HTMLElement).getByRole('navigation', {
      name: 'Навигация по страницам таблицы',
    })).toBeTruthy();
    const messages = screen.getByRole('table', {
      name: 'Все проверяемые строки',
    });
    await waitFor(() => {
      const storedSettings = JSON.parse(window.localStorage.getItem(
        'table-settings-push-quality-evaluator-message-matrix-v1',
      ) ?? '{}') as {
        columnVisibilityRevision?: number;
        columns?: Array<{ key: string; visible: boolean }>;
      };
      expect(storedSettings.columnVisibilityRevision).toBe(2);
      expect(storedSettings.columns?.find(column => column.key === 'tokens')
        ?.visible).toBe(false);
      expect(storedSettings.columns?.find(
        column => column.key === 'processingDurationMillis',
      )?.visible).toBe(false);
    });
    expect(within(messages).queryByRole('columnheader', { name: '#' })).toBeNull();
    expect(within(messages).queryByRole('columnheader', { name: 'Строка' }))
      .toBeNull();
    for (const name of [
      'Заголовок пуша',
      'Текст пуша',
      'Статус',
      'Оценка',
      'Обоснование оценки',
    ]) {
      expect(within(messages).getByRole('columnheader', { name })
        .querySelector('[class*="tooltipContainer"]')).not.toBeNull();
    }
    expect(within(messages).queryByRole('columnheader', { name: 'Токены' }))
      .toBeNull();
    expect(within(messages).queryByRole('columnheader', { name: 'Время' }))
      .toBeNull();
    expect(within(messageSection).getByRole('button', {
      name: 'Столбец сортировки: Номер строки. Открыть список столбцов',
    })).toBeTruthy();
    const columnSettingsTrigger = within(messageSection).getByRole('button', {
      name: 'Настройка колонок: 5 из 10',
    });
    fireEvent.click(columnSettingsTrigger);
    const columnSettings = await screen.findByRole('dialog', {
      name: 'Видимость колонок',
    });
    const rowNumberSetting = within(columnSettings).getByRole('checkbox', {
      name: 'Номер строки',
    }) as HTMLInputElement;
    const tokensSetting = within(columnSettings).getByRole('checkbox', {
      name: 'Токены',
    }) as HTMLInputElement;
    const durationSetting = within(columnSettings).getByRole('checkbox', {
      name: 'Время',
    }) as HTMLInputElement;
    expect(rowNumberSetting.checked).toBe(false);
    expect(tokensSetting.checked).toBe(false);
    expect(durationSetting.checked).toBe(false);
    expect(columnSettings.querySelector('[data-column-key="rowNumber"]'))
      .toBe(columnSettings.querySelectorAll('[data-column-key]')[0]);
    fireEvent.click(tokensSetting);
    fireEvent.click(durationSetting);
    fireEvent.click(within(columnSettings).getByRole('button', {
      name: 'Закрыть настройки колонок',
    }));
    expect(within(messages).getByRole('columnheader', { name: 'Токены' }))
      .toBeTruthy();
    expect(within(messages).getByRole('columnheader', { name: 'Время' }))
      .toBeTruthy();
    for (const name of ['Токены', 'Время']) {
      expect(within(messages).getByRole('columnheader', { name })
        .querySelector('[class*="tooltipContainer"]')).not.toBeNull();
    }
    const messageRows = within(messages).getAllByRole('row').slice(1);
    expect(within(messageRows[0]).getByText('Сладкая минутка 🍦')).toBeTruthy();
    const firstTitle = within(messages).getByText('Сладкая минутка 🍦');
    expect(firstTitle.tagName).toBe('A');
    expect(firstTitle.className).toContain('summaryCell');
    expect(firstTitle.className).toContain('summaryCellLink');
    expect(firstTitle.getAttribute('href')).toBe(
      '/ai-agent-testing/push-quality/run-1/rows/row-1/next?projectId=project-1',
    );
    expect(within(messages).getByText('Кофе к завтраку')).toBeTruthy();
    const firstMessageRow = firstTitle.closest('[role="row"]');
    expect(firstMessageRow).not.toBeNull();
    const firstMessageCells = within(firstMessageRow!).getAllByRole('cell');
    expect(firstMessageCells).toHaveLength(7);
    firstMessageCells.forEach((cell) => {
      expect(cell.getAttribute('data-table-cell-tooltip-disabled')).toBeNull();
    });
    expect(firstMessageCells[4].textContent).toBe('144');
    expect(firstMessageCells[4].querySelector('[title]')?.getAttribute('title'))
      .toBe('Входные: 120 · выходные: 24');
    expect(firstMessageCells[5].textContent).toBe('00:00:01');
    expect(within(firstMessageRow!).queryByRole('button', {
      name: 'Действия: Сладкая минутка 🍦',
    })).toBeNull();
    fireEvent.contextMenu(firstMessageRow as HTMLElement, {
      clientX: 240,
      clientY: 180,
    });
    const pointReevaluation = await screen.findByRole('menuitem', {
      name: 'Точечно переоценить строку',
    });
    expect((pointReevaluation as HTMLButtonElement).disabled).toBe(false);
    expect(pointReevaluation.querySelector('svg')).not.toBeNull();
    const secondMessageRow = within(messages).getByText('Кофе к завтраку')
      .closest('[role="row"]');
    expect(secondMessageRow).not.toBeNull();
    fireEvent.keyDown(document.body, { key: 'ArrowDown' });
    await waitFor(() => {
      expect(secondMessageRow?.className).toMatch(/detailing/);
      expect(secondMessageRow?.contains(document.activeElement)).toBe(true);
    });
    fireEvent.keyDown(document.activeElement as HTMLElement, { key: 'ArrowUp' });
    await waitFor(() => {
      expect(firstMessageRow?.className).toMatch(/detailing/);
      expect(firstMessageRow?.contains(document.activeElement)).toBe(true);
    });
    const messageSearch = screen.getByRole('searchbox', {
      name: 'Поиск по всем сообщениям проверки',
    });
    messageSearch.focus();
    fireEvent.keyDown(messageSearch, { key: 'ArrowDown' });
    expect(firstMessageRow?.className).toMatch(/detailing/);
    const scoreHeader = within(messages).getByRole('columnheader', {
      name: 'Оценка',
    });
    fireEvent.click(within(scoreHeader).getByRole('button', { name: 'Оценка' }));
    fireEvent.keyDown(within(messages).getByText('Сладкая минутка 🍦'), {
      key: 'ArrowUp',
    });
    await waitFor(() => {
      expect(pushApi.getPushRowDetail)
        .toHaveBeenCalledWith('run-1', 'row-2', undefined);
    });
    const searchInput = messageSearch;
    fireEvent.change(searchInput, { target: { value: 'Кофе' } });
    expect(within(messages).queryByText('Сладкая минутка 🍦')).toBeNull();
    expect(within(messages).getByText('Кофе к завтраку')).toBeTruthy();
    fireEvent.change(searchInput, { target: { value: '' } });
    fireEvent.click(screen.getByRole('tab', { name: 'Требуют внимания 1' }));
    expect(within(messages).queryByText('Сладкая минутка 🍦')).toBeNull();
    expect(within(messages).getByText('Кофе к завтраку')).toBeTruthy();
    fireEvent.click(screen.getByRole('tab', { name: 'Все 2' }));
    fireEvent.click(within(messages).getByText('Свежая обжарка уже в приложении'));
    await waitFor(() => {
      expect(pushApi.getPushRowDetail).toHaveBeenCalledWith('run-1', 'row-2', undefined);
    });
    expect((await screen.findAllByText('Свежая обжарка уже в приложении')).length)
      .toBeGreaterThan(1);
  });

  it('keeps a paused audit usable when the selected check was never started', async () => {
    window.history.replaceState(
      {},
      '',
      '/ai-agent-testing/push-quality/run-1/rows/row-1/next'
      + '?projectId=project-1&evaluatorCode=TOV_USER_BENEFIT'
      + '#push-row-next-evidence',
    );
    const completedDetail: PushRowDetail = {
      ...detail,
      rowId: 'row-2',
      rowEvaluationId: 'evaluation-2',
      rowNumber: 5,
      content: {
        title: 'Готовый пуш',
        description: 'Проверка этой строки завершена',
        insightTitle: 'Готовый insight',
        insightDescription: 'Есть сохранённый результат',
      },
    };
    vi.mocked(pushApi.getPushEvaluatorRows).mockResolvedValue({
      runId: 'run-1',
      page: 0,
      size: 20,
      totalItems: 2,
      totalPages: 1,
      items: [
        {
          rowId: 'row-1',
          rowEvaluationId: null,
          rowNumber: 4,
          id: 'user-42',
          content: {
            title: 'Ожидающий пуш',
            description: 'Эта строка не дошла до проверки',
            insightTitle: 'Ожидающий insight',
            insightDescription: 'Результат ещё не создан',
          },
          status: 'NOT_CALCULATED',
          score: null,
          reason: null,
          inputTokens: 0,
          outputTokens: 0,
          processingDurationMillis: 0,
          usageAvailable: false,
          detailUrl: '/api/v1/push-evaluations/run-1/rows/row-1',
        },
        {
          rowId: 'row-2',
          rowEvaluationId: 'evaluation-2',
          rowNumber: 5,
          id: 'user-43',
          content: completedDetail.content,
          status: 'COMPLETED',
          score: 86.875,
          reason: 'Проверка выполнена.',
          inputTokens: 110,
          outputTokens: 18,
          processingDurationMillis: 1_200,
          usageAvailable: true,
          detailUrl: '/api/v1/push-evaluations/run-1/rows/row-2',
        },
      ],
    });
    vi.mocked(pushApi.getPushRowDetail).mockImplementation(async (_runId, rowId) => {
      if (rowId !== 'row-2') throw new Error('Детали невыполненной строки запрашивать нельзя.');
      return completedDetail;
    });
    vi.mocked(pushApi.getPushEvaluationStatus).mockResolvedValue({
      projectId: 'project-1',
      sourceFilename: 'paused.csv',
      status: 'PAUSED',
    } as Awaited<ReturnType<typeof pushApi.getPushEvaluationStatus>>);
    vi.mocked(globalEvaluatorApi.listGlobalPushEvaluators).mockResolvedValue({
      contractVersion: 'push-global-evaluator-contract-v1',
      evaluators: [{
        evaluatorCode: 'TOV_USER_BENEFIT',
        familyCode: 'STYLE',
        label: 'Польза для пользователя',
        description: '',
        lifecycleState: 'ACTIVE',
        definitionRevision: 1,
        currentVersionId: '11111111-1111-4111-8111-111111111111',
        productionVersionId: '11111111-1111-4111-8111-111111111111',
        updatedAt: '2026-08-14T12:00:00Z',
      }],
    });

    render(
      <QueryClientProvider client={createQueryClient()}>
        <PushQualityRowNextPage runId="run-1" rowId="row-1" />
      </QueryClientProvider>,
    );

    expect((await screen.findAllByText('Проверка не выполнена')).length)
      .toBeGreaterThan(0);
    expect(screen.getAllByText('Ожидающий пуш').length).toBeGreaterThan(0);
    expect(screen.queryByText('Запрошенный ресурс не найден.')).toBeNull();
    expect(screen.queryByRole('button', { name: 'Повторить загрузку' })).toBeNull();
    expect(vi.mocked(pushApi.getPushRowDetail).mock.calls.some(
      call => call[1] === 'row-1',
    )).toBe(false);

    const messages = screen.getByRole('table', { name: 'Все проверяемые строки' });
    expect(getComputedStyle(within(messages).getAllByRole('row')[0]).gridTemplateColumns)
      .toContain('minmax(240px, max-content) minmax(240px, 1fr)');
    fireEvent.click(within(messages).getByText('Проверка этой строки завершена'));
    await waitFor(() => {
      expect(pushApi.getPushRowDetail)
        .toHaveBeenCalledWith('run-1', 'row-2', undefined);
    });
    expect(vi.mocked(pushApi.getPushRowDetail).mock.calls.some(
      call => call[1] === 'row-1',
    )).toBe(false);
    expect(await screen.findByRole('heading', { name: 'Запрос к языковой модели' }))
      .toBeTruthy();
    expect(pushApi.getPushSemanticExchange).toHaveBeenCalledWith(
      'run-1',
      'row-2',
      'evaluation-2',
      'stage-attempt-1',
    );
  });

  it('explains an unfinished evaluator when the row revision already exists', async () => {
    window.history.replaceState(
      {},
      '',
      '/ai-agent-testing/push-quality/run-1/rows/row-1/next'
      + '?projectId=project-1&evaluatorCode=TOV_USER_BENEFIT',
    );
    const inProgressDetail: PushRowDetail = {
      ...detail,
      evaluationStatus: 'RUNNING',
      semanticState: 'RUNNING',
      semanticStages: [],
      displayMetrics: {
        ...detail.displayMetrics,
        evaluatorResults: [],
      },
    };
    vi.mocked(pushApi.getPushEvaluatorRows).mockResolvedValue({
      runId: 'run-1',
      page: 0,
      size: 20,
      totalItems: 1,
      totalPages: 1,
      items: [{
        rowId: 'row-1',
        rowEvaluationId: 'evaluation-1',
        rowNumber: 4,
        id: 'user-42',
        content: detail.content,
        status: 'NOT_CALCULATED',
        score: null,
        reason: null,
        inputTokens: 0,
        outputTokens: 0,
        processingDurationMillis: 0,
        usageAvailable: false,
        detailUrl: '/api/v1/push-evaluations/run-1/rows/row-1',
      }],
    });
    vi.mocked(pushApi.getPushRowDetail).mockResolvedValue(inProgressDetail);
    vi.mocked(pushApi.getPushEvaluationStatus).mockResolvedValue({
      projectId: 'project-1',
      sourceFilename: 'running.csv',
      status: 'RUNNING',
    } as Awaited<ReturnType<typeof pushApi.getPushEvaluationStatus>>);
    vi.mocked(globalEvaluatorApi.listGlobalPushEvaluators).mockResolvedValue({
      contractVersion: 'push-global-evaluator-contract-v1',
      evaluators: [],
    });

    render(
      <QueryClientProvider client={createQueryClient()}>
        <PushQualityRowNextPage runId="run-1" rowId="row-1" />
      </QueryClientProvider>,
    );

    expect((await screen.findAllByText('Проверка не выполнена')).length)
      .toBeGreaterThan(0);
    expect(screen.queryByText('Выберите проверку в матрице.')).toBeNull();
    expect(pushApi.getPushRowDetail)
      .toHaveBeenCalledWith('run-1', 'row-1', undefined);
    expect(pushApi.getPushSemanticExchange).not.toHaveBeenCalled();
  });

  it('keeps a genuine row-detail failure as a retryable error', async () => {
    window.history.replaceState(
      {},
      '',
      '/ai-agent-testing/push-quality/run-1/rows/row-1/next'
      + '?projectId=project-1&evaluatorCode=TOV_USER_BENEFIT',
    );
    vi.mocked(pushApi.getPushEvaluatorRows).mockResolvedValue({
      runId: 'run-1',
      page: 0,
      size: 20,
      totalItems: 1,
      totalPages: 1,
      items: [{
        rowId: 'row-1',
        rowEvaluationId: 'evaluation-1',
        rowNumber: 4,
        id: 'user-42',
        content: detail.content,
        status: 'COMPLETED',
        score: 86.875,
        reason: 'Проверка выполнена.',
        inputTokens: 110,
        outputTokens: 18,
        processingDurationMillis: 1_200,
        usageAvailable: true,
        detailUrl: '/api/v1/push-evaluations/run-1/rows/row-1',
      }],
    });
    vi.mocked(pushApi.getPushRowDetail)
      .mockRejectedValue(new Error('Транспорт временно недоступен.'));
    vi.mocked(pushApi.getPushEvaluationStatus).mockResolvedValue({
      projectId: 'project-1',
      sourceFilename: 'failed-request.csv',
    } as Awaited<ReturnType<typeof pushApi.getPushEvaluationStatus>>);
    vi.mocked(globalEvaluatorApi.listGlobalPushEvaluators).mockResolvedValue({
      contractVersion: 'push-global-evaluator-contract-v1',
      evaluators: [],
    });

    render(
      <QueryClientProvider client={createQueryClient()}>
        <PushQualityRowNextPage runId="run-1" rowId="row-1" />
      </QueryClientProvider>,
    );

    expect(await screen.findByText('Транспорт временно недоступен.')).toBeTruthy();
    expect(screen.queryByText('Проверка не выполнена')).toBeNull();
    const retry = screen.getByRole('button', { name: 'Повторить загрузку' });
    const callsBeforeRetry = vi.mocked(pushApi.getPushRowDetail).mock.calls.length;
    fireEvent.click(retry);
    await waitFor(() => {
      expect(vi.mocked(pushApi.getPushRowDetail).mock.calls.length)
        .toBeGreaterThan(callsBeforeRetry);
    });
  });

  it('keeps the requested failed row while sorting and filtering before pagination', async () => {
    window.history.replaceState(
      {},
      '',
      '/ai-agent-testing/push-quality/run-1/rows/row-0/next'
      + '?projectId=project-1&evaluatorCode=TOV_USER_BENEFIT',
    );
    const firstApiPage: PushEvaluatorRow[] = Array.from(
      { length: 200 },
      (_, index) => ({
        rowId: `row-${index}`,
        rowEvaluationId: `evaluation-${index}`,
        rowNumber: index + 1,
        id: `user-${index}`,
        content: {
          ...detail.content!,
          title: `Запись ${String(index).padStart(3, '0')}`,
        },
        status: index === 0 ? 'FAILED' : 'COMPLETED',
        score: index === 0 ? null : 100,
        reason: index === 0 ? 'Ошибка выполнения.' : 'Проверка пройдена.',
        inputTokens: 0,
        outputTokens: 0,
        processingDurationMillis: 0,
        usageAvailable: false,
        detailUrl: `/api/v1/push-evaluations/run-1/rows/row-${index}`,
      }),
    );
    const finalApiPage: PushEvaluatorRow[] = [1, 2].map(index => ({
      rowId: `true-tail-${index}`,
      rowEvaluationId: `true-tail-evaluation-${index}`,
      rowNumber: 200 + index,
      id: `true-tail-user-${index}`,
      content: {
        ...detail.content!,
        title: `Явный край полного списка ${index}`,
      },
      status: 'FAILED',
      score: null,
      reason: 'Ошибка проверки.',
      inputTokens: 0,
      outputTokens: 0,
      processingDurationMillis: 0,
      usageAvailable: false,
      detailUrl: `/api/v1/push-evaluations/run-1/rows/true-tail-${index}`,
    }));
    const allRows = [...firstApiPage, ...finalApiPage];
    vi.mocked(pushApi.getPushEvaluatorRows).mockImplementation(async (
      _runId,
      _evaluatorCode,
      page,
      size,
    ) => ({
      runId: 'run-1',
      page,
      size,
      totalItems: allRows.length,
      totalPages: 2,
      items: page === 0 ? firstApiPage : finalApiPage,
    }));
    vi.mocked(pushApi.getPushRowDetail).mockImplementation(async (_runId, rowId) => {
      const item = allRows.find(row => row.rowId === rowId) ?? allRows[0];
      return {
        ...detail,
        rowId: item.rowId,
        rowEvaluationId: item.rowEvaluationId ?? detail.rowEvaluationId,
        rowNumber: item.rowNumber,
        content: item.content,
      };
    });
    vi.mocked(pushApi.getPushEvaluationStatus).mockResolvedValue({
      projectId: 'project-1',
      sourceFilename: 'input.csv',
    } as Awaited<ReturnType<typeof pushApi.getPushEvaluationStatus>>);
    vi.mocked(globalEvaluatorApi.listGlobalPushEvaluators).mockResolvedValue({
      contractVersion: 'push-global-evaluator-contract-v1',
      evaluators: [{
        evaluatorCode: 'TOV_USER_BENEFIT',
        familyCode: 'STYLE',
        label: 'Польза для пользователя',
        description: '',
        lifecycleState: 'ACTIVE',
        definitionRevision: 1,
        currentVersionId: '11111111-1111-4111-8111-111111111111',
        productionVersionId: '11111111-1111-4111-8111-111111111111',
        updatedAt: '2026-08-14T12:00:00Z',
      }],
    });

    render(
      <QueryClientProvider client={createQueryClient()}>
        <PushQualityRowNextPage runId="run-1" rowId="row-0" />
      </QueryClientProvider>,
    );

    const messages = await screen.findByRole('table', {
      name: 'Все проверяемые строки',
    });
    await screen.findByRole('button', {
      name: 'Изменить количество отображаемых строк: 1-20 из 202',
    });
    fireEvent.click(screen.getByRole('button', {
      name: 'Направление сортировки: по возрастанию. Изменить на по убыванию',
    }));
    fireEvent.click(screen.getByRole('button', {
      name: /Изменить количество отображаемых строк:/,
    }));
    fireEvent.click(screen.getByRole('menuitem', { name: '10 строк' }));
    await waitFor(() => {
      const rows = within(messages).getAllByRole('row').slice(1);
      expect(rows).toHaveLength(2);
      const requestedRow = within(rows[1]).getByText('Запись 000')
        .closest('[role="row"]');
      expect(requestedRow?.className).toMatch(/detailing/);
      expect(screen.getAllByText('Запись 000').length).toBeGreaterThan(1);
      expect(screen.getByRole('button', {
        name: 'Изменить количество отображаемых строк: 201-202 из 202',
      })).toBeTruthy();
    });

    fireEvent.click(screen.getByRole('button', { name: 'Страница 1' }));
    await waitFor(() => {
      const rows = within(messages).getAllByRole('row').slice(1);
      expect(rows).toHaveLength(10);
      expect(within(rows[0]).getByText('Явный край полного списка 2'))
        .toBeTruthy();
      expect(within(rows[1]).getByText('Явный край полного списка 1'))
        .toBeTruthy();
      expect(screen.getByRole('button', {
        name: 'Изменить количество отображаемых строк: 1-10 из 202',
      })).toBeTruthy();
    });
    expect(pushApi.getPushEvaluatorRows)
      .toHaveBeenCalledWith('run-1', 'TOV_USER_BENEFIT', 0, 200);
    expect(pushApi.getPushEvaluatorRows)
      .toHaveBeenCalledWith('run-1', 'TOV_USER_BENEFIT', 1, 200);
    fireEvent.click(screen.getByRole('tab', { name: 'Требуют внимания 3' }));
    await waitFor(() => {
      expect(within(messages).getAllByRole('row').slice(1)).toHaveLength(3);
      expect(screen.getByRole('button', {
        name: 'Изменить количество отображаемых строк: 1-3 из 3',
      })).toBeTruthy();
    });
    fireEvent.change(screen.getByRole('searchbox', {
      name: 'Поиск по всем сообщениям проверки',
    }), { target: { value: 'полного списка 1' } });
    await waitFor(() => {
      expect(within(messages).getAllByRole('row').slice(1)).toHaveLength(1);
      expect(within(messages).getByText('Явный край полного списка 1'))
        .toBeTruthy();
    });
  });

  it('connects the source, evidence matrix, verdict and formula contribution', async () => {
    vi.mocked(pushApi.getPushRowDetail).mockResolvedValue(detail);
    vi.mocked(pushApi.getPushEvaluationStatus).mockResolvedValue({
      projectId: 'project-1',
      sourceFilename: 'input.csv',
      evaluatorPlan: {
        profileId: 'profile-1',
        profileVersion: 7,
      },
    } as Awaited<ReturnType<typeof pushApi.getPushEvaluationStatus>>);
    vi.mocked(globalEvaluatorApi.listGlobalPushEvaluators).mockResolvedValue({
      contractVersion: 'push-global-evaluator-contract-v1',
      evaluators: [{
        evaluatorCode: 'TOV_USER_BENEFIT',
        familyCode: 'STYLE',
        label: 'Польза для пользователя',
        description: 'Проверяет, сформулирована ли польза для пользователя.',
        lifecycleState: 'ACTIVE',
        definitionRevision: 1,
        currentVersionId: '11111111-1111-4111-8111-111111111111',
        productionVersionId: '11111111-1111-4111-8111-111111111111',
        updatedAt: '2026-08-14T12:00:00Z',
      }],
    });
    vi.mocked(profilePublicationApi.getPushEvaluatorProfileV1Publication)
      .mockResolvedValue({
        id: 'publication-1',
        publication: {
          publicationVersion: 'push-evaluator-profile-v1-publication-v1',
          projectId: 'project-1',
          profileId: 'profile-1',
          profileVersion: 7,
          executionPlanDigest: 'e'.repeat(64),
          publishedAt: '2026-08-14T12:00:00Z',
          bindings: [{
            evaluatorCode: 'TOV_USER_BENEFIT',
            familyCode: 'STYLE',
            taskType: 'CONFIGURABLE_EVALUATOR_EXECUTE',
            evaluatorVersionId: '11111111-1111-4111-8111-111111111111',
            evaluatorVersion: 3,
            definitionDigest: 'd'.repeat(64),
            executionConfiguration: {
              configurationVersion: 'push-configurable-evaluator-runtime-v2',
              mechanism: 'LLM',
              inputs: [
                { name: 'title', source: 'TITLE', required: true },
                { name: 'description', source: 'DESCRIPTION', required: true },
                {
                  name: 'reference_editorial_lexicon',
                  source: 'PROJECT_REFERENCE',
                  required: true,
                  referenceType: 'EDITORIAL_LEXICON',
                  referenceVersionId: '22222222-2222-4222-8222-222222222222',
                  referenceEntryIds: ['33333333-3333-4333-8333-333333333333'],
                },
              ],
              output: {
                schemaVersion: 'configurable-evaluator-score-v2',
                evidenceRequired: true,
              },
              failureAction: 'MARK_FAILED',
            },
          }],
        },
        publishedBy: 'admin',
        persistedAt: '2026-08-14T12:00:00Z',
      } as never);

    render(
      <QueryClientProvider client={createQueryClient()}>
        <PushQualityRowNextPage runId="run-1" rowId="row-1" />
      </QueryClientProvider>,
    );

    expect(await screen.findByRole('heading', { name: 'Все проверки для строки' }))
      .not.toBeNull();
    expect(screen.getByTestId('section-shell-title').textContent)
      .toBe('Сладкая минутка 🍦 (строка)');
    const rowTitleCopy = screen.getByRole('button', {
      name: 'Копировать заголовок пуша «Сладкая минутка 🍦»',
    });
    fireEvent.click(rowTitleCopy);
    await waitFor(() => {
      expect(clipboardWriteText).toHaveBeenCalledWith('Сладкая минутка 🍦');
      expect(toast.success).toHaveBeenCalledWith('Заголовок пуша скопирован.');
    });

    clipboardWriteText.mockRejectedValueOnce(new Error('Clipboard denied'));
    fireEvent.click(rowTitleCopy);
    await waitFor(() => {
      expect(toast.error).toHaveBeenCalledWith(
        'Не удалось скопировать заголовок пуша.',
      );
    });
    const breadcrumbTooltip = screen.getByTestId(
      'breadcrumb-title-tooltip-content',
    );
    for (const value of [
      'Пуш-сообщение',
      'Заголовок пуша:',
      'Сладкая минутка 🍦',
      'Текст пуша:',
      'Мороженое и шоколад из приложения привезём',
      'Инсайт',
      'Название инсайта:',
      'Интерес к десертам',
      'Описание инсайта:',
      'Пользователь трижды открывал категорию мороженого',
    ]) {
      expect(within(breadcrumbTooltip).getByText(value)).toBeTruthy();
    }
    expect(screen.getAllByText('Сладкая минутка 🍦').length)
      .toBeGreaterThanOrEqual(2);
    expect(screen.getByText('На основании чего')).not.toBeNull();
    expect(screen.getAllByText('Интерес к десертам').length)
      .toBeGreaterThanOrEqual(2);
    expect(screen.getByText('Вариативность для пользователя')).not.toBeNull();
    expect(screen.getByText('Есть семантически близкие варианты.')).not.toBeNull();
    const decisionRail = screen.getByRole('complementary', {
      name: 'Итог и сообщение',
    });
    const verdictPanel = within(decisionRail).getByText('Балл качества').closest('section');
    const sourcePanel = within(decisionRail).getByRole('heading', {
      name: 'Сообщение',
    }).closest('section');
    expect(verdictPanel?.textContent).toContain('86,9/100');
    expect(verdictPanel?.nextElementSibling).toBe(sourcePanel);
    expect(within(decisionRail).queryByRole('region', { name: 'Доказательство' })).toBeNull();
    const evidenceRegion = screen.getByRole('region', { name: 'Доказательство' });
    expect(evidenceRegion).not.toBeNull();
    expect(evidenceRegion.closest('#push-row-next-matrix')).not.toBeNull();
    expect(within(evidenceRegion).queryByRole('heading', { name: 'Доказательство' }))
      .toBeNull();
    expect(within(evidenceRegion).queryByText('Числовая оценка')).toBeNull();
    expect(screen.queryByText('Покрытие')).toBeNull();
    expect(screen.queryByText('результатов evaluators')).toBeNull();
    expect(document.querySelector('[data-push-quality-navigation-row="true"]'))
      .not.toBeNull();
    expect(screen.getByRole('searchbox', {
      name: 'Поиск результатов матрицы',
    })).not.toBeNull();
    const filterTabs = screen.getByRole('tablist', {
      name: 'Фильтр результатов матрицы',
    });
    const matrixFilterRoot = filterTabs.closest(
      '[data-table-status-filter="true"]',
    );
    expect(matrixFilterRoot).not.toBeNull();
    expect(matrixFilterRoot?.getAttribute('data-emphasis')).toBe('subtle');
    const attentionTab = within(filterTabs).getByRole('tab', {
      name: 'Требуют внимания 1',
    });
    const allResultsTab = within(filterTabs).getByRole('tab', { name: 'Все 1' });
    expect(allResultsTab.getAttribute('aria-selected')).toBe('true');
    expect(attentionTab.getAttribute('aria-selected')).toBe('false');
    expect(within(attentionTab).getByText('1').getAttribute('data-count-positive'))
      .toBe('true');
    const violationsTab = within(filterTabs).getByRole('tab', {
      name: 'Нарушения 0',
    });
    expect(within(violationsTab).getByText('0').getAttribute('data-count-positive'))
      .toBe('false');
    const filterScroller = filterTabs.closest<HTMLElement>(
      '[data-toggle-group-nav-scroller="true"]',
    );
    const filterStrip = filterTabs.closest<HTMLElement>('[data-toggle-group-nav="true"]');
    expect(filterScroller).not.toBeNull();
    expect(filterStrip).not.toBeNull();
    expect(filterStrip?.getAttribute('data-toggle-group-nav')).toBe('true');
    expect(filterScroller?.getAttribute('data-toggle-group-nav-scroller')).toBe('true');
    Object.defineProperties(filterScroller!, {
      clientWidth: { configurable: true, value: 400 },
      scrollLeft: { configurable: true, value: 0, writable: true },
      scrollWidth: { configurable: true, value: 900 },
      scrollTo: {
        configurable: true,
        value: vi.fn((options: ScrollToOptions) => {
          filterScroller!.scrollLeft = Number(options.left ?? 0);
          fireEvent.scroll(filterScroller!);
        }),
      },
      setPointerCapture: {
        configurable: true,
        value: vi.fn(),
      },
      hasPointerCapture: {
        configurable: true,
        value: vi.fn(() => true),
      },
      releasePointerCapture: {
        configurable: true,
        value: vi.fn(),
      },
    });
    const filterButtons = within(filterTabs).getAllByRole('tab');
    filterButtons.forEach((tab, index) => {
      Object.defineProperties(tab, {
        offsetLeft: { configurable: true, value: index * 130 },
        offsetWidth: { configurable: true, value: 120 },
      });
    });
    fireEvent.scroll(filterScroller!);
    await waitFor(() => {
      expect(filterStrip?.getAttribute('data-overflow-end')).toBe('true');
      expect(filterStrip?.getAttribute('data-overflow-start')).toBeNull();
    });
    filterScroller!.scrollLeft = 500;
    fireEvent.scroll(filterScroller!);
    await waitFor(() => {
      expect(filterStrip?.getAttribute('data-overflow-start')).toBe('true');
      expect(filterStrip?.getAttribute('data-overflow-end')).toBeNull();
    });

    filterScroller!.scrollLeft = 0;
    fireEvent.click(within(filterTabs).getByRole('tab', {
      name: 'Ручная проверка 0',
    }));
    await waitFor(() => {
      expect(filterScroller!.scrollLeft).toBeGreaterThan(0);
    });
    const reviewTab = within(filterTabs).getByRole('tab', {
      name: 'Ручная проверка 0',
    });
    fireEvent.keyDown(reviewTab, { key: 'End' });
    const compliantTab = within(filterTabs).getByRole('tab', {
      name: 'Соответствуют 0',
    });
    expect(compliantTab.getAttribute('aria-selected')).toBe('true');
    expect(document.activeElement).toBe(compliantTab);

    filterScroller!.scrollLeft = 0;
    fireEvent.wheel(filterScroller!, { deltaY: 120 });
    expect(filterScroller!.scrollLeft).toBe(120);
    fireEvent.wheel(filterScroller!, { deltaX: 120 });
    expect(filterScroller!.scrollLeft).toBe(240);

    filterScroller!.scrollLeft = 500;
    const edgeWheel = createEvent.wheel(filterScroller!, {
      bubbles: true,
      cancelable: true,
      deltaY: 120,
    });
    fireEvent(filterScroller!, edgeWheel);
    expect(filterScroller!.scrollLeft).toBe(500);
    expect(edgeWheel.defaultPrevented).toBe(false);

    filterScroller!.scrollLeft = 100;
    const filterPointerDown = createEvent.pointerDown(filterScroller!, {
      bubbles: true,
      cancelable: true,
    });
    Object.defineProperties(filterPointerDown, {
      button: { value: 0 },
      clientX: { value: 300 },
      pointerId: { value: 11 },
    });
    fireEvent(filterScroller!, filterPointerDown);
    expect(filterScroller!.setPointerCapture).not.toHaveBeenCalled();
    const filterPointerMove = createEvent.pointerMove(filterScroller!, {
      bubbles: true,
      cancelable: true,
    });
    Object.defineProperties(filterPointerMove, {
      buttons: { value: 1 },
      clientX: { value: 200 },
      pointerId: { value: 11 },
    });
    fireEvent(filterScroller!, filterPointerMove);
    expect(filterScroller!.setPointerCapture).toHaveBeenCalledWith(11);
    expect(filterScroller!.scrollLeft).toBe(200);
    const filterPointerUp = createEvent.pointerUp(filterScroller!, {
      bubbles: true,
      cancelable: true,
    });
    Object.defineProperty(filterPointerUp, 'pointerId', { value: 11 });
    fireEvent(filterScroller!, filterPointerUp);
    await new Promise(resolve => window.setTimeout(resolve, 0));
    fireEvent.click(attentionTab);
    expect(attentionTab.getAttribute('aria-selected')).toBe('true');

    const columnSettingsButton = await screen.findByRole('button', {
      name: 'Настройка колонок: 5 из 9',
    });
    expect(columnSettingsButton.textContent).toBe('');
    expect(screen.queryByText('Технические данные и происхождение')).toBeNull();
    for (const name of [
      'Название проверки',
      'Описание проверки',
      'Статус',
      'Оценка',
      'Обоснование оценки',
    ]) {
      expect(screen.getByRole('columnheader', { name })).not.toBeNull();
    }
    for (const name of [
      'Код',
      'Вес',
      'Запусков',
    ]) {
      expect(screen.queryByRole('columnheader', { name })).toBeNull();
    }
    const labelHeader = screen.getByRole('columnheader', {
      name: 'Название проверки',
    });
    expect(labelHeader.getAttribute('aria-sort')).toBe('ascending');
    fireEvent.click(within(labelHeader).getByRole('button', {
      name: 'Название проверки',
    }));
    expect(labelHeader.getAttribute('aria-sort')).toBe('descending');
    fireEvent.click(within(labelHeader).getByRole('button', {
      name: 'Название проверки',
    }));
    expect(labelHeader.getAttribute('aria-sort')).toBe('ascending');
    const resultLink = await screen.findByRole('link', {
      name: 'Польза для пользователя',
    });
    expect(within(resultLink).getByText('Польза для пользователя').className)
      .toMatch(/resultTriggerLabel/);
    expect(resultLink.getAttribute('href')).toBe(
      '/ai-agent-testing/push-quality/run-1/rows/row-1/next'
      + '?projectId=project-1&evaluatorCode=TOV_USER_BENEFIT'
      + '#push-row-next-evidence',
    );
    const resultRow = resultLink.closest('[role="row"]');
    expect(resultRow).not.toBeNull();
    expect(within(resultRow!).getByText('86.88')).not.toBeNull();
    expect(within(resultRow!).queryByText(/86,9\s*\/\s*100/)).toBeNull();
    expect(within(resultRow!).queryByText('Стиль')).toBeNull();
    expect(within(resultRow!).getByText(
      'Польза для пользователя сформулирована недостаточно явно.',
    )).not.toBeNull();
    const statusBadge = within(resultRow!).getByText('Рассчитано')
      .closest('[data-table-status-badge="true"]');
    expect(statusBadge).not.toBeNull();
    expect(statusBadge?.getAttribute('data-tone')).toBe('success');
    expect(screen.queryByRole('rowheader')).toBeNull();
    expect(screen.queryByText(/Средний балл группы:/)).toBeNull();
    expect(screen.queryByRole('button', { name: /^Группировка:/ })).toBeNull();
    expect(screen.queryByRole('columnheader', { name: 'Группа' })).toBeNull();
    expect(columnSettingsButton.getAttribute('aria-label'))
      .toBe('Настройка колонок: 5 из 9');
    fireEvent.click(within(resultRow!).getByText('Рассчитано'));
    expect(screen.queryByRole('dialog')).toBeNull();
    expect(resultLink.getAttribute('href')).toContain(
      'evaluatorCode=TOV_USER_BENEFIT#push-row-next-evidence',
    );
    expect(within(evidenceRegion).queryByText(
      'Польза для пользователя сформулирована недостаточно явно.',
    )).toBeNull();
    expect(within(evidenceRegion).queryByText(
      'Проверяет, сформулирована ли польза для пользователя.',
    )).toBeNull();
    expect(within(evidenceRegion).queryByRole('button', {
      name: 'Открыть проверку «Польза для пользователя»',
    })).toBeNull();
    const inputDisclosure = await within(decisionRail).findByRole('region', {
      name: 'Использованные входы',
    });
    expect(within(evidenceRegion).queryByRole('region', {
      name: 'Использованные входы',
    })).toBeNull();
    const metadata = within(decisionRail).getByLabelText(
      'Метаданные, 3 параметра',
    ).closest('details');
    expect(metadata).not.toBeNull();
    expect(metadata!.compareDocumentPosition(inputDisclosure)
      & Node.DOCUMENT_POSITION_FOLLOWING).not.toBe(0);
    expect(within(inputDisclosure).getByText('Заголовок пуша')
      .closest('li')?.getAttribute('data-used')).toBe('true');
    expect(within(inputDisclosure).getByText('Название инсайта')
      .closest('li')?.getAttribute('data-used')).toBe('false');
    expect(within(inputDisclosure).getByText('Справочник проекта')
      .closest('li')?.getAttribute('data-used')).toBe('true');
    expect(inputDisclosure.textContent)
      .toContain('ID пользователя и внутренний идентификатор группы');
    const requestBody = await within(evidenceRegion).findByRole('region', {
      name: 'Запрос к языковой модели',
    });
    expect(within(evidenceRegion).queryByText('Запрос и ответ LLM')).toBeNull();
    expect(within(evidenceRegion).queryByText('Попытка №1')).toBeNull();
    expect(within(requestBody).getByRole('heading', {
      name: 'СИСТЕМНАЯ ИНСТРУКЦИЯ',
    })).not.toBeNull();
    expect(within(requestBody).getByText('Проверь сообщение')).not.toBeNull();
    expect(within(requestBody).getByRole('heading', {
      name: 'СООБЩЕНИЕ ПОЛЬЗОВАТЕЛЯ',
    })).not.toBeNull();
    expect(requestBody.textContent).toContain('"title": "Сладкая минутка"');
    const requestPanel = requestBody.closest('section');
    expect(requestPanel).not.toBeNull();
    const requestDetailsTrigger = within(requestPanel!).getByRole('button', {
      name: 'Запрос к языковой модели: открыть инструкцию проверки',
    });
    expect(requestDetailsTrigger.textContent).toBe('Запрос к языковой модели');
    expect(requestDetailsTrigger.getAttribute('aria-expanded')).toBe('false');
    fireEvent.click(requestDetailsTrigger);
    const evaluatorDrawer = await screen.findByRole('dialog', {
      name: 'Польза для пользователя',
    });
    expect(within(evaluatorDrawer).getByTestId('global-evaluator-editor'))
      .not.toBeNull();
    expect(requestDetailsTrigger.getAttribute('aria-expanded')).toBe('true');
    fireEvent.keyDown(document, { key: 'Escape' });
    await waitFor(() => {
      expect(screen.queryByRole('dialog', { name: 'Польза для пользователя' })).toBeNull();
      expect(document.activeElement).toBe(requestDetailsTrigger);
    });
    expect(within(requestPanel!).getByRole('button', {
      name: 'Текущий вид: С форматированием (Markdown). Переключить на исходный текст',
    }).getAttribute('data-view-mode')).toBe('list');
    const wrapRequestButton = within(requestPanel!).getByRole('button', {
      name: 'Включить перенос строк: Запрос к языковой модели',
    });
    expect(wrapRequestButton.getAttribute('aria-pressed')).toBe('false');
    fireEvent.click(wrapRequestButton);
    expect(requestBody.getAttribute('data-wrap-lines')).toBe('true');
    expect(within(requestPanel!).getByRole('button', {
      name: 'Выключить перенос строк: Запрос к языковой модели',
    }).getAttribute('aria-pressed')).toBe('true');
    fireEvent.click(within(requestPanel!).getByRole('button', {
      name: 'Текущий вид: С форматированием (Markdown). Переключить на исходный текст',
    }));
    expect(within(requestPanel!).getByRole('button', {
      name: 'Текущий вид: Исходный текст. Переключить на форматированный текст (Markdown)',
    }).getAttribute('data-view-mode')).toBe('grid');
    const rawRequestBody = within(requestPanel!).getByRole('region', {
      name: 'Запрос к языковой модели',
    });
    expect(rawRequestBody.textContent).toBe(
      '[system]\nПроверь сообщение\n[user]\n{"title":"Сладкая минутка"}',
    );
    const responseBody = within(evidenceRegion).getByRole('region', {
      name: 'Ответ языковой модели',
    });
    expect(responseBody.textContent).toContain('\n  "score": 25');
    const responsePanel = responseBody.closest('section');
    expect(responsePanel).not.toBeNull();
    const llmPayloadResizeHandle = screen.getByRole('separator', {
      name: 'Изменить соотношение ширины запроса и ответа модели',
    });
    expect(llmPayloadResizeHandle.getAttribute('aria-orientation')).toBe('vertical');
    expect(llmPayloadResizeHandle.getAttribute('aria-valuenow')).toBe('50');
    expect(requestPanel!.compareDocumentPosition(llmPayloadResizeHandle)
      & Node.DOCUMENT_POSITION_FOLLOWING).not.toBe(0);
    expect(llmPayloadResizeHandle.compareDocumentPosition(responsePanel!)
      & Node.DOCUMENT_POSITION_FOLLOWING).not.toBe(0);
    fireEvent.keyDown(llmPayloadResizeHandle, { key: 'ArrowRight' });
    expect(llmPayloadResizeHandle.getAttribute('aria-valuenow')).toBe('55');
    fireEvent.keyDown(llmPayloadResizeHandle, { key: 'Home' });
    expect(llmPayloadResizeHandle.getAttribute('aria-valuenow')).toBe('25');
    fireEvent.keyDown(llmPayloadResizeHandle, { key: 'End' });
    expect(llmPayloadResizeHandle.getAttribute('aria-valuenow')).toBe('75');
    fireEvent.doubleClick(llmPayloadResizeHandle);
    expect(llmPayloadResizeHandle.getAttribute('aria-valuenow')).toBe('50');
    const llmPayloadList = llmPayloadResizeHandle.parentElement;
    expect(llmPayloadList).not.toBeNull();
    vi.spyOn(llmPayloadList!, 'getBoundingClientRect').mockReturnValue({
      left: 0,
      right: 1000,
      top: 0,
      bottom: 400,
      width: 1000,
      height: 400,
      x: 0,
      y: 0,
      toJSON: () => ({}),
    });
    const llmPointerDown = createEvent.pointerDown(llmPayloadResizeHandle, {
      bubbles: true,
      cancelable: true,
    });
    Object.defineProperties(llmPointerDown, {
      button: { value: 0 },
      clientX: { value: 500 },
      detail: { value: 1 },
      pointerId: { value: 9 },
    });
    fireEvent(llmPayloadResizeHandle, llmPointerDown);
    const llmPointerMove = createEvent.pointerMove(llmPayloadResizeHandle, {
      bubbles: true,
      cancelable: true,
    });
    Object.defineProperties(llmPointerMove, {
      buttons: { value: 1 },
      clientX: { value: 650 },
      pointerId: { value: 9 },
    });
    fireEvent(llmPayloadResizeHandle, llmPointerMove);
    expect(llmPayloadResizeHandle.getAttribute('aria-valuenow')).toBe('65');
    const llmPointerUp = createEvent.pointerUp(llmPayloadResizeHandle, {
      bubbles: true,
      cancelable: true,
    });
    Object.defineProperty(llmPointerUp, 'pointerId', { value: 9 });
    fireEvent(llmPayloadResizeHandle, llmPointerUp);
    fireEvent.click(within(responsePanel!).getByRole('button', {
      name: 'Текущий вид: С форматированием. Переключить на исходный текст',
    }));
    expect(responseBody.textContent)
      .toBe('{"score":25,"reason":"Недостаточно явно"}');
    const wrapResponseButton = within(responsePanel!).getByRole('button', {
      name: 'Включить перенос строк: Ответ языковой модели',
    });
    fireEvent.click(wrapResponseButton);
    expect(responseBody.getAttribute('data-wrap-lines')).toBe('true');
    expect(JSON.parse(
      window.localStorage.getItem('push-quality-row-llm-payload-preferences-v1')
        ?? '{}',
    )).toEqual({
      request: { viewMode: 'raw', wrapLines: true },
      response: { viewMode: 'raw', wrapLines: true },
    });
    expect(attentionTab.getAttribute('aria-selected')).toBe('true');

    const evidenceResizeHandle = screen.getByRole('separator', {
      name: 'Изменить высоту области доказательства',
    });
    expect(evidenceResizeHandle.getAttribute('aria-orientation')).toBe('horizontal');
    expect(evidenceResizeHandle.getAttribute('aria-valuenow')).toBe('248');
    fireEvent.keyDown(evidenceResizeHandle, { key: 'ArrowUp' });
    expect(evidenceResizeHandle.getAttribute('aria-valuenow')).toBe('272');
    fireEvent.keyDown(evidenceResizeHandle, { key: 'Home' });
    expect(evidenceResizeHandle.getAttribute('aria-valuenow')).toBe('176');
    fireEvent.keyDown(evidenceResizeHandle, { key: 'End' });
    expect(evidenceResizeHandle.getAttribute('aria-valuenow')).toBe('640');
    fireEvent.doubleClick(evidenceResizeHandle);
    expect(evidenceResizeHandle.getAttribute('aria-valuenow')).toBe('248');
    const pointerDown = createEvent.pointerDown(evidenceResizeHandle, {
      bubbles: true,
      cancelable: true,
    });
    Object.defineProperties(pointerDown, {
      button: { value: 0 },
      clientY: { value: 400 },
      detail: { value: 1 },
      pointerId: { value: 7 },
    });
    fireEvent(evidenceResizeHandle, pointerDown);
    const pointerMove = createEvent.pointerMove(evidenceResizeHandle, {
      bubbles: true,
      cancelable: true,
    });
    Object.defineProperties(pointerMove, {
      buttons: { value: 1 },
      clientY: { value: 360 },
      pointerId: { value: 7 },
    });
    fireEvent(evidenceResizeHandle, pointerMove);
    expect(evidenceResizeHandle.getAttribute('aria-valuenow')).toBe('288');
    const pointerUp = createEvent.pointerUp(evidenceResizeHandle, {
      bubbles: true,
      cancelable: true,
    });
    Object.defineProperty(pointerUp, 'pointerId', { value: 7 });
    fireEvent(evidenceResizeHandle, pointerUp);

    const decisionRailResizeHandle = screen.getByRole('separator', {
      name: 'Изменить ширину правой области',
    });
    expect(decisionRailResizeHandle.getAttribute('aria-orientation')).toBe('vertical');
    expect(decisionRailResizeHandle.getAttribute('aria-valuenow')).toBe('260');
    fireEvent.keyDown(decisionRailResizeHandle, { key: 'ArrowLeft' });
    expect(decisionRailResizeHandle.getAttribute('aria-valuenow')).toBe('284');
    fireEvent.keyDown(decisionRailResizeHandle, { key: 'Home' });
    expect(decisionRailResizeHandle.getAttribute('aria-valuenow')).toBe('260');
    fireEvent.keyDown(decisionRailResizeHandle, { key: 'End' });
    expect(decisionRailResizeHandle.getAttribute('aria-valuenow')).toBe('520');
    fireEvent.doubleClick(decisionRailResizeHandle);
    expect(decisionRailResizeHandle.getAttribute('aria-valuenow')).toBe('260');
    const railPointerDown = createEvent.pointerDown(decisionRailResizeHandle, {
      bubbles: true,
      cancelable: true,
    });
    Object.defineProperties(railPointerDown, {
      button: { value: 0 },
      clientX: { value: 700 },
      detail: { value: 1 },
      pointerId: { value: 8 },
    });
    fireEvent(decisionRailResizeHandle, railPointerDown);
    expect(document.documentElement.classList.contains(
      'push-row-decision-rail-resizing',
    )).toBe(true);
    const railPointerMove = createEvent.pointerMove(window, {
      bubbles: true,
      cancelable: true,
    });
    Object.defineProperties(railPointerMove, {
      buttons: { value: 1 },
      clientX: { value: 660 },
      pointerId: { value: 8 },
    });
    fireEvent(window, railPointerMove);
    expect(decisionRailResizeHandle.getAttribute('aria-valuenow')).toBe('300');
    const railPointerUp = createEvent.pointerUp(window, {
      bubbles: true,
      cancelable: true,
    });
    Object.defineProperty(railPointerUp, 'pointerId', { value: 8 });
    fireEvent(window, railPointerUp);
    expect(document.documentElement.classList.contains(
      'push-row-decision-rail-resizing',
    )).toBe(false);
  });

  it('does not inherit project references from another evaluator version', async () => {
    vi.mocked(pushApi.getPushRowDetail).mockResolvedValue(detail);
    vi.mocked(pushApi.getPushEvaluationStatus).mockResolvedValue({
      projectId: 'project-1',
      sourceFilename: 'input.csv',
      evaluatorPlan: {
        profileId: 'profile-1',
        profileVersion: 7,
      },
    } as Awaited<ReturnType<typeof pushApi.getPushEvaluationStatus>>);
    vi.mocked(globalEvaluatorApi.listGlobalPushEvaluators).mockResolvedValue({
      contractVersion: 'push-global-evaluator-contract-v1',
      evaluators: [{
        evaluatorCode: 'TOV_USER_BENEFIT',
        familyCode: 'STYLE',
        label: 'Польза для пользователя',
        description: '',
        lifecycleState: 'ACTIVE',
        definitionRevision: 1,
        currentVersionId: '11111111-1111-4111-8111-111111111111',
        productionVersionId: '11111111-1111-4111-8111-111111111111',
        updatedAt: '2026-08-14T12:00:00Z',
      }],
    });
    const binding = (evaluatorVersion: number, inputs: Array<{
      name: string;
      source: 'TITLE' | 'PROJECT_REFERENCE';
      required: boolean;
      referenceType?: 'EDITORIAL_LEXICON';
      referenceVersionId?: string;
    }>) => ({
      evaluatorCode: 'TOV_USER_BENEFIT',
      familyCode: 'STYLE',
      taskType: 'CONFIGURABLE_EVALUATOR_EXECUTE',
      evaluatorVersionId: '11111111-1111-4111-8111-111111111111',
      evaluatorVersion,
      definitionDigest: 'd'.repeat(64),
      executionConfiguration: {
        configurationVersion: 'push-configurable-evaluator-runtime-v2',
        mechanism: 'LLM',
        inputs,
        output: {
          schemaVersion: 'configurable-evaluator-score-v2',
          evidenceRequired: true,
        },
        failureAction: 'MARK_FAILED',
      },
    });
    vi.mocked(profilePublicationApi.getPushEvaluatorProfileV1Publication)
      .mockResolvedValue({
        id: 'publication-1',
        publication: {
          publicationVersion: 'push-evaluator-profile-v1-publication-v1',
          projectId: 'project-1',
          profileId: 'profile-1',
          profileVersion: 7,
          executionPlanDigest: 'e'.repeat(64),
          publishedAt: '2026-08-14T12:00:00Z',
          bindings: [
            binding(3, [{ name: 'title', source: 'TITLE', required: true }]),
            binding(4, [{
              name: 'reference_editorial_lexicon',
              source: 'PROJECT_REFERENCE',
              required: true,
              referenceType: 'EDITORIAL_LEXICON',
              referenceVersionId: '22222222-2222-4222-8222-222222222222',
            }]),
          ],
        },
        publishedBy: 'admin',
        persistedAt: '2026-08-14T12:00:00Z',
      } as never);

    render(
      <QueryClientProvider client={createQueryClient()}>
        <PushQualityRowNextPage runId="run-1" rowId="row-1" />
      </QueryClientProvider>,
    );

    await screen.findByRole('table', {
      name: 'Все проверки для строки',
    });
    const resultRow = screen.getByRole('link', {
      name: 'Польза для пользователя',
    }).closest('[role="row"]');
    expect(resultRow).not.toBeNull();
    fireEvent.click(within(resultRow!).getByText('Рассчитано'));

    const disclosure = await screen.findByRole('region', {
      name: 'Использованные входы',
    });
    expect(within(disclosure).getByText('Заголовок пуша')
      .closest('li')?.getAttribute('data-used')).toBe('true');
    expect(within(disclosure).getByText('Справочник проекта')
      .closest('li')?.getAttribute('data-used')).toBe('false');
  });

  it('does not show false input statuses without an exact publication binding', async () => {
    vi.mocked(pushApi.getPushRowDetail).mockResolvedValue(detail);
    vi.mocked(pushApi.getPushEvaluationStatus).mockResolvedValue({
      projectId: 'project-1',
      sourceFilename: 'input.csv',
      evaluatorPlan: {
        profileId: 'profile-1',
        profileVersion: 7,
      },
    } as Awaited<ReturnType<typeof pushApi.getPushEvaluationStatus>>);
    vi.mocked(globalEvaluatorApi.listGlobalPushEvaluators).mockResolvedValue({
      contractVersion: 'push-global-evaluator-contract-v1',
      evaluators: [{
        evaluatorCode: 'TOV_USER_BENEFIT',
        familyCode: 'STYLE',
        label: 'Польза для пользователя',
        description: '',
        lifecycleState: 'ACTIVE',
        definitionRevision: 1,
        currentVersionId: '11111111-1111-4111-8111-111111111111',
        productionVersionId: '11111111-1111-4111-8111-111111111111',
        updatedAt: '2026-08-14T12:00:00Z',
      }],
    });
    vi.mocked(profilePublicationApi.getPushEvaluatorProfileV1Publication)
      .mockResolvedValue({
        id: 'publication-1',
        publication: {
          publicationVersion: 'push-evaluator-profile-v1-publication-v1',
          projectId: 'project-1',
          profileId: 'profile-1',
          profileVersion: 7,
          executionPlanDigest: 'e'.repeat(64),
          publishedAt: '2026-08-14T12:00:00Z',
          bindings: [],
        },
        publishedBy: 'admin',
        persistedAt: '2026-08-14T12:00:00Z',
      });

    render(
      <QueryClientProvider client={createQueryClient()}>
        <PushQualityRowNextPage runId="run-1" rowId="row-1" />
      </QueryClientProvider>,
    );

    await screen.findByRole('table', {
      name: 'Все проверки для строки',
    });
    const resultRow = screen.getByRole('link', {
      name: 'Польза для пользователя',
    }).closest('[role="row"]');
    expect(resultRow).not.toBeNull();
    fireEvent.click(within(resultRow!).getByText('Рассчитано'));

    const disclosure = await screen.findByRole('region', {
      name: 'Использованные входы',
    });
    expect(within(disclosure).getByText(
      'Точная декларация входов этой версии недоступна.',
    )).not.toBeNull();
    expect(within(disclosure).queryByText('Справочник проекта')).toBeNull();
    expect(within(disclosure).queryByText('не используется')).toBeNull();
  });

  it('orders evaluator details and marks deterministic checks without an LLM count', async () => {
    const llmResult = detail.displayMetrics.evaluatorResults[0];
    const deterministicResult = {
      ...llmResult,
      evaluatorCode: 'TOV_TITLE_LENGTH',
      evaluatorVersionId: '22222222-2222-4222-8222-222222222222',
      evaluatorVersion: 1,
      reason: 'Заголовок укладывается в лимит.',
    };
    vi.mocked(pushApi.getPushRowDetail).mockResolvedValue({
      ...detail,
      semanticStages: [],
      displayMetrics: {
        ...detail.displayMetrics,
        evaluatorResults: [deterministicResult, llmResult],
      },
    });
    vi.mocked(pushApi.getPushEvaluationStatus).mockResolvedValue({
      projectId: 'project-1',
      sourceFilename: 'input.csv',
      evaluatorPlan: {
        profileId: 'profile-1',
        profileVersion: 7,
      },
    } as Awaited<ReturnType<typeof pushApi.getPushEvaluationStatus>>);
    vi.mocked(globalEvaluatorApi.listGlobalPushEvaluators).mockResolvedValue({
      contractVersion: 'push-global-evaluator-contract-v1',
      evaluators: [
        {
          evaluatorCode: 'TOV_TITLE_LENGTH',
          familyCode: 'STYLE',
          label: 'Длина заголовка',
          description: 'Проверяет допустимую длину заголовка.',
          lifecycleState: 'ACTIVE',
          definitionRevision: 1,
          currentVersionId: deterministicResult.evaluatorVersionId,
          productionVersionId: deterministicResult.evaluatorVersionId,
          updatedAt: '2026-08-14T12:00:00Z',
        },
        {
          evaluatorCode: llmResult.evaluatorCode,
          familyCode: 'STYLE',
          label: 'Польза для пользователя',
          description: 'Проверяет, сформулирована ли польза для пользователя.',
          lifecycleState: 'ACTIVE',
          definitionRevision: 1,
          currentVersionId: llmResult.evaluatorVersionId,
          productionVersionId: llmResult.evaluatorVersionId,
          updatedAt: '2026-08-14T12:00:00Z',
        },
      ],
    });
    vi.mocked(profilePublicationApi.getPushEvaluatorProfileV1Publication)
      .mockResolvedValue({
        id: 'publication-1',
        publication: {
          publicationVersion: 'push-evaluator-profile-v1-publication-v1',
          projectId: 'project-1',
          profileId: 'profile-1',
          profileVersion: 7,
          executionPlanDigest: 'e'.repeat(64),
          publishedAt: '2026-08-14T12:00:00Z',
          bindings: [
            {
              evaluatorCode: deterministicResult.evaluatorCode,
              familyCode: deterministicResult.familyCode,
              taskType: 'CONFIGURABLE_EVALUATOR_EXECUTE',
              evaluatorVersionId: deterministicResult.evaluatorVersionId,
              evaluatorVersion: deterministicResult.evaluatorVersion,
              definitionDigest: deterministicResult.definitionDigest,
              executionConfiguration: {
                configurationVersion: 'push-configurable-evaluator-runtime-v2',
                mechanism: 'DETERMINISTIC',
                inputs: [],
                output: {
                  schemaVersion: 'configurable-evaluator-score-v2',
                  evidenceRequired: true,
                },
                failureAction: 'MARK_FAILED',
                deterministicConfiguration: {
                  configurationVersion: 'push-deterministic-evaluator-v1',
                  algorithm: 'TITLE_CODE_POINT_LIMIT',
                  parameters: { max: 32 },
                },
              },
            },
            {
              evaluatorCode: llmResult.evaluatorCode,
              familyCode: llmResult.familyCode,
              taskType: 'CONFIGURABLE_EVALUATOR_EXECUTE',
              evaluatorVersionId: llmResult.evaluatorVersionId,
              evaluatorVersion: llmResult.evaluatorVersion,
              definitionDigest: llmResult.definitionDigest,
              executionConfiguration: {
                configurationVersion: 'push-configurable-evaluator-runtime-v2',
                mechanism: 'LLM',
                inputs: [],
                output: {
                  schemaVersion: 'configurable-evaluator-score-v2',
                  evidenceRequired: true,
                },
                failureAction: 'MARK_FAILED',
              },
            },
          ],
        },
        publishedBy: 'admin',
        persistedAt: '2026-08-14T12:00:00Z',
      });

    render(
      <QueryClientProvider client={createQueryClient()}>
        <PushQualityRowNextPage runId="run-1" rowId="row-1" />
      </QueryClientProvider>,
    );

    const columnSettingsButton = await screen.findByRole('button', {
      name: 'Настройка колонок: 5 из 9',
    });
    expect(screen.queryByRole('columnheader', {
      name: 'Описание проверки',
    })).not.toBeNull();
    expect(screen.queryByRole('columnheader', { name: 'Код', exact: true })).toBeNull();
    for (const name of [
      'Название проверки',
      'Описание проверки',
      'Статус',
      'Оценка',
      'Обоснование оценки',
    ]) {
      expect(screen.getByRole('columnheader', { name })
        .querySelector('[class*="tooltipContainer"]')).not.toBeNull();
    }
    fireEvent.click(columnSettingsButton);
    expect(screen.queryByRole('checkbox', { name: 'Группа' })).toBeNull();
    for (const name of ['Вес', 'Запусков']) {
      fireEvent.click(screen.getByRole('checkbox', { name }));
    }

    const table = screen.getByRole('table', {
      name: 'Все проверки для строки',
    });
    expect(within(table).getAllByRole('columnheader').map(header => (
      header.textContent?.trim()
    ))).toEqual([
      'Название проверки',
      'Описание проверки',
      'Статус',
      'Оценка',
      'Вес',
      'Запусков',
      'Обоснование оценки',
    ]);
    expect(screen.queryByRole('checkbox', { name: 'Код', exact: true })).toBeNull();
    expect(within(table).queryByRole('columnheader', {
      name: 'Код',
      exact: true,
    })).toBeNull();
    expect(table.querySelector('[data-column-key="evaluatorCode"]')).toBeNull();
    const deterministicRow = within(table).getByRole('link', {
      name: 'Длина заголовка',
    }).closest('[role="row"]');
    expect(deterministicRow).not.toBeNull();
    expect(within(deterministicRow!).getByText(
      'Проверяет допустимую длину заголовка.',
    )).not.toBeNull();
    expect(within(deterministicRow!).getByRole('img', {
      name: 'Проверка выполнена без LLM',
    })).not.toBeNull();
    const llmRow = within(table).getByRole('link', {
      name: 'Польза для пользователя',
    }).closest('[role="row"]');
    expect(llmRow).not.toBeNull();
    expect(within(llmRow!).getByText('0')).not.toBeNull();
    expect(within(llmRow!).queryByRole('img', {
      name: 'Проверка выполнена без LLM',
    })).toBeNull();
  });

  it('distills a compliant verdict and reveals secondary metadata on demand', async () => {
    vi.mocked(pushApi.getPushRowDetail).mockResolvedValue({
      ...detail,
      systemVerdict: 'PASS',
      effectiveVerdict: 'PASS',
      qualityScore: 99.5,
    });
    vi.mocked(pushApi.getPushEvaluationStatus).mockResolvedValue({
      projectId: 'project-1',
      sourceFilename: 'input.csv',
    } as Awaited<ReturnType<typeof pushApi.getPushEvaluationStatus>>);
    vi.mocked(globalEvaluatorApi.listGlobalPushEvaluators).mockResolvedValue({
      contractVersion: 'push-global-evaluator-contract-v1',
      evaluators: [],
    });

    render(
      <QueryClientProvider client={createQueryClient()}>
        <PushQualityRowNextPage runId="run-1" rowId="row-1" />
      </QueryClientProvider>,
    );

    expect(await screen.findByRole('heading', {
      name: 'Строка прошла проверку',
    })).not.toBeNull();
    const decisionRail = screen.getByRole('complementary', {
      name: 'Итог и сообщение',
    });
    expect(within(decisionRail).getByText(
      'Без блокирующих нарушений · учтено в оценке файла.',
    )).not.toBeNull();
    expect(within(decisionRail).queryByText(
      'Дополнительных действий по этой версии не требуется.',
    )).toBeNull();

    const metadataSummary = within(decisionRail).getByLabelText(
      'Метаданные, 3 параметра',
    );
    const metadata = metadataSummary.closest('details') as HTMLDetailsElement;
    expect(metadata.open).toBe(false);
    fireEvent.click(metadataSummary);
    expect(metadata.open).toBe(true);

    const viewport = decisionRail.closest(
      '[data-push-row-decision-rail-viewport="true"]',
    );
    expect(viewport).not.toBeNull();
    expect(viewport?.querySelector(
      '[data-push-row-decision-rail-fade="true"]',
    )).not.toBeNull();
    Object.defineProperties(decisionRail, {
      clientHeight: { configurable: true, value: 200 },
      scrollHeight: { configurable: true, value: 400 },
      scrollTop: { configurable: true, value: 0, writable: true },
    });
    fireEvent.scroll(decisionRail);
    await waitFor(() => {
      expect(viewport?.getAttribute('data-has-overflow')).toBe('true');
      expect(viewport?.getAttribute('data-at-end')).toBe('false');
      expect(decisionRail.getAttribute('tabindex')).toBe('0');
    });

    decisionRail.scrollTop = 200;
    fireEvent.scroll(decisionRail);
    await waitFor(() => {
      expect(viewport?.getAttribute('data-at-end')).toBe('true');
    });
  });

  it('moves evidence selection through adjacent visible rows with arrow keys', async () => {
    const baseResult = (
      detail.displayMetrics.evaluatorResults as Array<Record<string, unknown>>
    )[0];
    const keyboardDetail: PushRowDetail = {
      ...detail,
      semanticStages: [
        ...detail.semanticStages,
        {
          ...detail.semanticStages[0],
          stageAttemptId: 'stage-attempt-2',
          itemRef: 'evaluator:item-2:tov_title_length',
          evaluatorCode: 'TOV_TITLE_LENGTH',
          evaluatorVersionId: '22222222-2222-4222-8222-222222222222',
          evaluatorVersion: 4,
          semanticExecutionId: 'semantic-execution-2',
        },
      ],
      displayMetrics: {
        evaluatorResults: [
          baseResult,
          {
            ...baseResult,
            evaluatorCode: 'TOV_TITLE_LENGTH',
            evaluatorVersionId: '22222222-2222-4222-8222-222222222222',
            evaluatorVersion: 4,
            score: 40,
            scoreContribution: 40,
            rawScore: 0.4,
            reason: 'Заголовок длиннее рекомендуемого значения.',
            evidence: [{
              field: 'TITLE',
              quote: 'Сладкая минутка 🍦',
              occurrence: 1,
            }],
            weightedFormulaContribution: 0.08,
          },
        ],
      },
    };
    vi.mocked(pushApi.getPushRowDetail).mockResolvedValue(keyboardDetail);
    vi.mocked(pushApi.getPushEvaluationStatus).mockResolvedValue({
      projectId: 'project-1',
      sourceFilename: 'input.csv',
    } as Awaited<ReturnType<typeof pushApi.getPushEvaluationStatus>>);
    vi.mocked(globalEvaluatorApi.listGlobalPushEvaluators).mockResolvedValue({
      contractVersion: 'push-global-evaluator-contract-v1',
      evaluators: [
        {
          evaluatorCode: 'TOV_USER_BENEFIT',
          familyCode: 'STYLE',
          label: 'Польза для пользователя',
          description: 'Проверяет, сформулирована ли польза для пользователя.',
          lifecycleState: 'ACTIVE',
          definitionRevision: 1,
          currentVersionId: '11111111-1111-4111-8111-111111111111',
          productionVersionId: '11111111-1111-4111-8111-111111111111',
          updatedAt: '2026-08-14T12:00:00Z',
        },
        {
          evaluatorCode: 'TOV_TITLE_LENGTH',
          familyCode: 'STYLE',
          label: 'Длина заголовка',
          description: 'Проверяет длину заголовка сообщения.',
          lifecycleState: 'ACTIVE',
          definitionRevision: 1,
          currentVersionId: '22222222-2222-4222-8222-222222222222',
          productionVersionId: '22222222-2222-4222-8222-222222222222',
          updatedAt: '2026-08-14T12:00:00Z',
        },
      ],
    });

    render(
      <QueryClientProvider client={createQueryClient()}>
        <PushQualityRowNextPage runId="run-1" rowId="row-1" />
      </QueryClientProvider>,
    );

    const matrix = await screen.findByRole('table', {
      name: 'Все проверки для строки',
    });
    let resultLinks = within(matrix).getAllByRole('link');
    expect(resultLinks).toHaveLength(2);

    const secondRow = resultLinks[1].closest('[role="row"]');
    expect(secondRow).not.toBeNull();
    fireEvent.click(within(secondRow!).getByRole('cell', {
      name: 'Рассчитано',
    }));
    await waitFor(() => {
      resultLinks = within(matrix).getAllByRole('link');
      expect(resultLinks[1].closest('[role="row"]')?.className).toMatch(/detailing/);
    });
    await waitFor(() => expect(document.activeElement).toBe(resultLinks[1]));
    expect(screen.getByRole('region', { name: 'Доказательство' })).not.toBeNull();

    fireEvent.keyDown(resultLinks[1], { key: 'ArrowUp' });
    await waitFor(() => {
      resultLinks = within(matrix).getAllByRole('link');
      expect(resultLinks[0].closest('[role="row"]')?.className).toMatch(/detailing/);
    });
    await waitFor(() => expect(document.activeElement).toBe(resultLinks[0]));

    fireEvent.keyDown(resultLinks[0], { key: 'ArrowDown' });
    await waitFor(() => {
      resultLinks = within(matrix).getAllByRole('link');
      expect(resultLinks[1].closest('[role="row"]')?.className).toMatch(/detailing/);
    });
    await waitFor(() => expect(document.activeElement).toBe(resultLinks[1]));

    fireEvent.click(screen.getByRole('button', { name: 'Предыдущая проверка' }));
    await waitFor(() => {
      resultLinks = within(matrix).getAllByRole('link');
      expect(resultLinks[0].closest('[role="row"]')?.className).toMatch(/detailing/);
    });
    fireEvent.click(screen.getByRole('button', { name: 'Следующая проверка' }));
    await waitFor(() => {
      resultLinks = within(matrix).getAllByRole('link');
      expect(resultLinks[1].closest('[role="row"]')?.className).toMatch(/detailing/);
    });

    const matrixSearch = screen.getByRole('searchbox', {
      name: 'Поиск результатов матрицы',
    });
    fireEvent.change(matrixSearch, { target: { value: 'Длина заголовка' } });
    await waitFor(() => {
      const filteredLinks = within(matrix).getAllByRole('link');
      expect(filteredLinks).toHaveLength(1);
      expect(filteredLinks[0].getAttribute('href')).toContain(
        'evaluatorCode=TOV_TITLE_LENGTH#push-row-next-evidence',
      );
    });

    const detailCallsBeforeRefresh = vi.mocked(pushApi.getPushRowDetail).mock.calls.length;
    fireEvent.click(screen.getByRole('button', { name: 'Обновить результаты' }));
    await waitFor(() => {
      expect(vi.mocked(pushApi.getPushRowDetail).mock.calls.length)
        .toBeGreaterThan(detailCallsBeforeRefresh);
    });
  });
});
