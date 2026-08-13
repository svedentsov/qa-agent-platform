import { QueryClientProvider } from '@tanstack/react-query';
import {
  cleanup,
  fireEvent,
  render,
  screen,
  waitFor,
  within,
} from '@testing-library/react';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { ApiError } from '../../api';
import { createQueryClient } from '../../queryClient';
import * as pushApi from './api';
import { PushQualityRowPage } from './PushQualityRowPage';
import { readPushOperation } from './pushOperationJournal';
import { pushQualityKeys } from './pushQualityQueryKeys';
import type { PushRowDetail } from './types';

const navigateMock = vi.hoisted(() => vi.fn());

vi.mock('../../hooks/useRouter', () => ({
  useRouter: () => ({
    navigate: navigateMock,
    search: '?projectId=project-1&windowDays=7&compare=prevPeriod&granularity=day',
  }),
}));

vi.mock('./api', () => ({
  createCorrectedPushExport: vi.fn(),
  createCorrectedPushRun: vi.fn(),
  createPushRowEvaluation: vi.fn(),
  downloadPushExport: vi.fn(),
  getPushEvaluationStatus: vi.fn(),
  getPushExportStatus: vi.fn(),
  getPushRowDetail: vi.fn(),
  getPushSemanticExchange: vi.fn(),
  listPushEvaluationProjects: vi.fn(),
  reviewPushRow: vi.fn(),
  retryPushRowEvaluation: vi.fn(),
}));

const detail: PushRowDetail = {
  runId: '20000000-0000-0000-0000-000000000001',
  rowId: '40000000-0000-0000-0000-000000000001',
  rowEvaluationId: '50000000-0000-0000-0000-000000000001',
  revisionNumber: 1,
  trigger: 'BATCH_INITIAL',
  evaluationStatus: 'COMPLETED',
  contributesToBatchVerdict: true,
  rowVersion: 2,
  etag: '"push-row-2"',
  reviewVersion: 4,
  semanticCachePolicy: 'ALLOW_REUSE',
  cacheStatus: 'MISS',
  semanticExecutionRef: null,
  rowNumber: 7,
  maskedUserId: 'u-***-a42f',
  contentHash: 'a'.repeat(64),
  platform: 'ANDROID',
  provider: 'FCM',
  providerProfileVersion: 'fcm-v1',
  sourceState: 'AVAILABLE',
  contentVisibility: 'FULL',
  systemVerdict: 'BLOCK',
  effectiveVerdict: 'BLOCK',
  qualityScore: 92,
  maxSeverity: 'CRITICAL',
  requiresManualReview: true,
  semanticState: 'COMPLETED',
  semanticStages: [{
    stageAttemptId: '52000000-0000-0000-0000-000000000001',
    taskType: 'CLAIM_EXTRACT',
    itemRef: null,
    evaluatorCode: null,
    evaluatorVersionId: null,
    evaluatorVersion: null,
    evaluatorPromptVersion: null,
    attemptNumber: 1,
    status: 'ABSTAINED',
    modelFingerprint: 'd'.repeat(64),
    promptVersion: 'prompt-v1',
    rubricVersion: 'rubric-v1',
    outputSchemaVersion: 'claim-extract-v1',
    semanticExecutionId: '51000000-0000-0000-0000-000000000001',
    failureReasonCode: 'INSUFFICIENT_CONTEXT',
    inputTokens: 42,
    outputTokens: 0,
    latencyMillis: 125,
    startedAt: '2026-07-28T00:04:10Z',
    completedAt: '2026-07-28T00:04:11Z',
  }],
  reviewState: 'OPEN',
  content: {
    title: 'Скидка для клиента',
    description: 'Ваш персональный код: 123-45-6789',
  },
  displayMetrics: {
    titleGraphemes: 19,
    descriptionUtf8Bytes: 55,
    scoreDefinitionVersion: 'push-profile-soft-score-v1',
  },
  dimensions: {
    clarity: { value: 80, status: 'AVAILABLE' },
  },
  findings: [{
    id: '60000000-0000-0000-0000-000000000001',
    ruleCode: 'PII_CONFIRMED',
    severity: 'CRITICAL',
    source: 'DETERMINISTIC',
    blocksRelease: true,
    evidence: [{
      field: 'DESCRIPTION',
      startCodePoint: 22,
      endCodePoint: 33,
    }],
    details: { types: ['NATIONAL_ID'] },
    rationaleCode: 'CONFIRMED_PERSONAL_IDENTIFIER',
    verificationStatus: 'DETERMINISTIC',
    resolution: 'OPEN',
  }],
  corpus: {
    status: 'BATCH_COMPUTED',
    basisRunId: '20000000-0000-0000-0000-000000000001',
    duplicateType: 'SEMANTIC',
    clusterId: 'cluster-1',
    clusterSize: 2,
    semanticNearDuplicate: true,
    canonicalForBatchVerdict: true,
  },
  lineage: {
    initialRowEvaluationId: '50000000-0000-0000-0000-000000000001',
    latestRowEvaluationId: '50000000-0000-0000-0000-000000000001',
    profileVersion: 'profile-v1',
    ruleVersion: 'rules-v1',
    promptVersion: 'prompt-v1',
    rubricVersion: 'rubric-v1',
    modelCapabilityProfileVersion: 'model-cap-v1',
    modelFingerprint: 'model-fingerprint-1',
    sourceSha256: 'b'.repeat(64),
    configFingerprint: 'c'.repeat(64),
    evaluatedAt: '2026-07-28T00:05:00Z',
  },
  revisionHistory: [{
    rowEvaluationId: '50000000-0000-0000-0000-000000000001',
    revisionNumber: 1,
    parentRowEvaluationId: null,
    trigger: 'BATCH_INITIAL',
    status: 'COMPLETED',
    contributesToBatchVerdict: true,
    systemVerdict: 'BLOCK',
    effectiveVerdict: 'BLOCK',
    reviewVersion: 4,
    qualityScore: 92,
    cacheStatus: 'MISS',
    createdBy: 'worker',
    createdAt: '2026-07-28T00:04:00Z',
    completedAt: '2026-07-28T00:05:00Z',
  }],
  allowedActions: [
    { code: 'ACCEPT_FINDING', enabled: true, disabledReason: null },
    {
      code: 'DISMISS_FINDING',
      enabled: false,
      disabledReason: 'DETERMINISTIC_BLOCK_IMMUTABLE',
    },
    {
      code: 'APPROVE_ROW',
      enabled: false,
      disabledReason: 'DETERMINISTIC_BLOCK_IMMUTABLE',
    },
    {
      code: 'BLOCK_ROW',
      enabled: false,
      disabledReason: 'ALREADY_BLOCKED',
    },
  ],
};
const projectId = '10000000-0000-0000-0000-000000000001';

const detailWithEvaluationActions: PushRowDetail = {
  ...detail,
  allowedActions: [
    ...detail.allowedActions,
    {
      code: 'REEVALUATE_SAME_CONTENT',
      enabled: true,
      disabledReason: null,
    },
    {
      code: 'EDIT_AND_REEVALUATE',
      enabled: true,
      disabledReason: null,
    },
    {
      code: 'CREATE_CORRECTED_RUN',
      enabled: false,
      disabledReason: 'CORRECTED_RUN_UI_NOT_AVAILABLE',
    },
  ],
};

const renderPage = () => {
  const client = createQueryClient({
    defaultOptions: {
      queries: { retry: false },
      mutations: { retry: false },
    },
  });
  return {
    ...render(
      <QueryClientProvider client={client}>
        <PushQualityRowPage
          runId={detail.runId}
          rowId={detail.rowId}
        />
      </QueryClientProvider>,
    ),
    queryClient: client,
  };
};

beforeEach(() => {
  window.sessionStorage.clear();
  window.localStorage.removeItem(
    'qa-agent-platform:sidebar-visibility:push-quality-row-project-list',
  );
  vi.mocked(pushApi.listPushEvaluationProjects).mockResolvedValue([]);
  vi.mocked(pushApi.getPushRowDetail).mockResolvedValue(detail);
  vi.mocked(pushApi.getPushEvaluationStatus).mockResolvedValue({
    runId: detail.runId,
    projectId,
    decisionVersion: 7,
    status: 'COMPLETED',
  } as never);
  vi.mocked(pushApi.getPushSemanticExchange).mockResolvedValue({
    contractVersion: 'push-score-explanation-v1',
    runId: detail.runId,
    rowId: detail.rowId,
    rowEvaluationId: detail.rowEvaluationId,
    stageAttemptId: detail.semanticStages[0].stageAttemptId,
    taskType: 'CLAIM_EXTRACT',
    attemptNumber: 1,
    attemptStatus: 'COMPLETED',
    failureReasonCode: null,
    startedAt: '2026-07-28T00:04:10Z',
    completedAt: '2026-07-28T00:04:11Z',
    retentionDeadline: '2026-08-04T00:04:10Z',
    requestState: 'AVAILABLE',
    requestReasonCode: null,
    request: {
      provider: 'OLLAMA',
      model: 'gpt-oss-20b',
      messages: [{
        role: 'system',
        content: 'Проверь push-сообщение по заданной рубрике.',
      }, {
        role: 'user',
        content: '{"title":"Скидка для клиента"}',
      }],
      body: {
        model: 'gpt-oss-20b',
        messages: [{
          role: 'system',
          content: 'Проверь push-сообщение по заданной рубрике.',
        }, {
          role: 'user',
          content: '{"title":"Скидка для клиента"}',
        }],
        stream: false,
        format: { type: 'object' },
        options: { temperature: 0, num_predict: 512 },
        think: 'low',
      },
      maximumOutputTokens: 512,
      responseSchemaName: 'claim-extract-v1',
      responseSchema: { type: 'object' },
      runtimeOptions: { temperature: 0 },
      toolsEnabled: false,
      providerStorageEnabled: false,
      inputDigest: 'a'.repeat(64),
      envelopeDigest: 'b'.repeat(64),
      securedRequestDigest: 'c'.repeat(64),
    },
    llmRequestText: '[system]\nПроверь push-сообщение по заданной рубрике.'
      + '\n\n[user]\n{"title":"Скидка для клиента"}',
    responseState: 'AVAILABLE',
    responseReasonCode: null,
    response: {
      representation: 'NORMALIZED_ACCEPTED_TYPED_RESULT',
      schemaVersion: 'claim-extract-v1',
      payload: {
        schemaVersion: 'claim-extract-v1',
        claims: [],
      },
      outputFingerprint: 'd'.repeat(64),
    },
    llmResponseText: '{"schemaVersion":"claim-extract-v1","claims":[]}',
    llmResponseUnavailableReason: null,
    rawProviderResponseStored: false,
    reasoningStored: false,
  });
  vi.mocked(pushApi.createCorrectedPushRun).mockResolvedValue({
    runId: '20000000-0000-0000-0000-000000000099',
    parentRunId: detail.runId,
    rootRunId: detail.runId,
    runType: 'ROW_CORRECTION',
    evaluationScope: 'FULL_BATCH_SNAPSHOT',
    changedOriginRowId: detail.rowId,
    status: 'VALIDATING',
    statusUrl: '/api/v1/push-evaluations/'
      + '20000000-0000-0000-0000-000000000099',
  });
  vi.mocked(pushApi.createPushRowEvaluation).mockResolvedValue({
    rowEvaluationId: '50000000-0000-0000-0000-000000000002',
    sourceRunId: detail.runId,
    sourceRowId: detail.rowId,
    originRowId: detail.rowId,
    parentRowEvaluationId: detail.rowEvaluationId,
    revisionNumber: 2,
    status: 'QUEUED',
    contributesToBatchVerdict: false,
    semanticCachePolicy: 'ALLOW_REUSE',
    cacheStatus: null,
    statusUrl: `/api/v1/push-evaluations/${detail.runId}`
      + `/rows/${detail.rowId}/evaluations/`
      + '50000000-0000-0000-0000-000000000002',
    etag: '"push-row-3"',
  });
  vi.mocked(pushApi.retryPushRowEvaluation).mockResolvedValue({
    rowEvaluationId: detail.rowEvaluationId,
    sourceRunId: detail.runId,
    sourceRowId: detail.rowId,
    originRowId: detail.rowId,
    parentRowEvaluationId: null,
    revisionNumber: 1,
    status: 'QUEUED',
    contributesToBatchVerdict: false,
    semanticCachePolicy: 'ALLOW_REUSE',
    cacheStatus: 'MISS',
    statusUrl: `/api/v1/push-evaluations/${detail.runId}`
      + `/rows/${detail.rowId}/evaluations/${detail.rowEvaluationId}`,
    etag: '"push-row-3"',
  });
  vi.mocked(pushApi.reviewPushRow).mockResolvedValue({
    rowEvaluationId: detail.rowEvaluationId,
    action: 'ACCEPT_FINDING',
    findingId: detail.findings[0].id,
    previousEffectiveVerdict: 'BLOCK',
    effectiveVerdict: 'BLOCK',
    reviewState: 'OPEN',
    reviewVersion: 5,
    occurredAt: '2026-07-28T00:06:00Z',
  });
  vi.mocked(pushApi.createCorrectedPushExport).mockResolvedValue({
    exportId: '70000000-0000-0000-0000-000000000001',
    status: 'QUEUED',
    downloadToken: 'private-download-token',
    statusUrl: '/api/v1/push-evaluations/run-1/exports/export-1',
    downloadUrl: '/api/v1/push-evaluations/run-1/exports/export-1/download',
  });
  vi.mocked(pushApi.getPushExportStatus).mockResolvedValue({
    exportId: '70000000-0000-0000-0000-000000000001',
    runId: detail.runId,
    exportType: 'CORRECTED_CSV',
    status: 'QUEUED',
    selectionFingerprint: 'selection-fingerprint',
    reportFingerprint: null,
    artifactBytes: 0,
    rowCount: 0,
    failureCode: null,
    manifestMetadata: {},
    attemptCount: 0,
    createdAt: '2026-07-28T00:06:00Z',
    completedAt: null,
    expiresAt: '2026-08-04T00:06:00Z',
    downloadUrl: null,
  });
});

afterEach(() => {
  cleanup();
  window.sessionStorage.clear();
  window.localStorage.removeItem(
    'qa-agent-platform:sidebar-visibility:push-quality-row-project-list',
  );
  vi.clearAllMocks();
});

describe('PushQualityRowPage', () => {
  it('preserves project context when the file breadcrumb opens the audit', async () => {
    vi.mocked(pushApi.getPushEvaluationStatus).mockResolvedValue({
      runId: detail.runId,
      projectId,
      decisionVersion: 7,
      sourceFilename: 'push_ver_2.csv',
      status: 'COMPLETED',
    } as never);
    renderPage();

    fireEvent.click(await screen.findByRole('button', {
      name: 'push_ver_2.csv',
    }));

    expect(navigateMock).toHaveBeenCalledWith(
      `/ai-agent-testing/push-quality/${detail.runId}`
      + `?view=overview&projectId=${projectId}`,
    );
  });

  it('shows current page sections in the navigation row', async () => {
    const { container } = renderPage();

    const navigation = await screen.findByRole('tablist', {
      name: 'Разделы строки аудита',
    });
    expect(navigation).toBeTruthy();
    const shell = container.querySelector(
      '[data-push-quality-section-shell="true"]',
    );
    expect(shell?.getAttribute('data-push-quality-layout'))
      .toBe('detail-first');
    expect(shell?.getAttribute('data-sidebar-layout-persistence-key'))
      .toBe('push-quality-row-project-list');
    expect(shell?.getAttribute('data-sidebar-layout-sidebar-visible'))
      .toBe('false');
    const sidebarToggle = container.querySelector(
      '[data-sidebar-layout-toggle="true"]',
    );
    expect(sidebarToggle).toBeTruthy();
    fireEvent.click(sidebarToggle as HTMLElement);
    expect(shell?.getAttribute('data-sidebar-layout-sidebar-visible'))
      .toBe('true');
    expect(window.localStorage.getItem(
      'qa-agent-platform:sidebar-visibility:push-quality-row-project-list',
    )).toBe('true');
    expect(window.localStorage.getItem(
      'qa-agent-platform:sidebar-visibility:push-quality-project-list',
    )).toBeNull();
    expect(within(navigation).getByRole('tab', { name: 'Решение' })
      .getAttribute('aria-selected')).toBe('true');
    expect(within(navigation).getByRole('tab', {
      name: 'Результаты проверок',
    })).toBeTruthy();
    expect(within(navigation).getByRole('tab', {
      name: 'Действия и замечания',
    })).toBeTruthy();
    expect(within(navigation).getByRole('tab', {
      name: 'Технические данные',
    })).toBeTruthy();
    expect(within(navigation).getByRole('tab', { name: 'Версии' })).toBeTruthy();

    expect(container.querySelector('#push-quality-row-section-overview'))
      .toBeTruthy();
    expect(container.querySelector('#push-quality-row-section-checks'))
      .toBeTruthy();
    expect(container.querySelector('#push-quality-row-section-review'))
      .toBeTruthy();
    expect(container.querySelector('#llm-exchanges')).toBeTruthy();
    expect(container.querySelector('#push-quality-row-section-versions'))
      .toBeTruthy();

    navigateMock.mockClear();
    fireEvent.click(within(navigation).getByRole('tab', {
      name: 'Технические данные',
    }));

    expect(navigateMock).toHaveBeenCalledWith(expect.stringMatching(
      /#llm-exchanges$/,
    ));
    expect(within(navigation).getByRole('tab', {
      name: 'Технические данные',
    }).getAttribute('aria-selected')).toBe('true');
  });

  it('shows a detail error and stops polling after the request fails', async () => {
    vi.mocked(pushApi.getPushRowDetail).mockRejectedValue(
      new Error('ROW_DETAIL_UNAVAILABLE'),
    );
    renderPage();

    expect(await screen.findByText(
      'Не удалось выполнить запрос. Обновите данные и повторите попытку.',
    )).toBeTruthy();
    expect(screen.getByRole('button', { name: 'Повторить загрузку' }))
      .toBeTruthy();
    expect(screen.queryByRole('progressbar')).toBeNull();

    await new Promise((resolve) => window.setTimeout(resolve, 2100));
    expect(pushApi.getPushRowDetail).toHaveBeenCalledTimes(1);
  });

  it('renders immutable detail without a device preview and keeps backend review restrictions', async () => {
    renderPage();

    expect(await screen.findByRole('heading', {
      name: 'Строка #7 · u-***-a42f',
    })).toBeTruthy();
    expect(screen.getAllByText(/PII_CONFIRMED/).length).toBeGreaterThan(0);
    expect(screen.getByText('cluster-1 · 2')).toBeTruthy();
    expect(screen.getByText('Семантический дубликат')).toBeTruthy();
    const blockedHeading = screen.getByRole('heading', {
      name: 'Строка заблокирована',
    });
    const blockedVerdict = blockedHeading.closest('section');
    expect(blockedVerdict?.getAttribute('data-tone')).toBe('attention');
    expect(blockedVerdict?.querySelector(':scope > svg')).toBeNull();
    expect(screen.getByText(
      /Обнаружено 1 блокирующее замечание.*независимо от балла качества/,
    )).toBeTruthy();
    expect(screen.queryByRole('region', {
      name: 'Предпросмотр на устройстве',
    }))
      .toBeNull();
    expect(screen.queryByRole('heading', { name: /Как улучшить/ }))
      .toBeNull();
    expect(screen.getByRole('heading', {
      name: 'Какие промпты и ответы использовались',
    }))
      .toBeTruthy();
    expect(screen.getByText(
      'Недостаточно контекста для надёжной оценки',
    )).toBeTruthy();
    expect(screen.queryByText('INSUFFICIENT_CONTEXT')).toBeNull();
    expect(screen.getByText(/не считаются независимыми экспертами/))
      .toBeTruthy();
    expect(screen.queryByText(/Готовый переписанный текст не генерируется/))
      .toBeNull();
    expect(screen.getByRole('link', { name: 'Вернуться к оценке файла' })
      .getAttribute('href')).toBe(
      `/ai-agent-testing/push-quality/${detail.runId}?projectId=${
        projectId
      }#push-quality-section-score`,
    );
    expect(screen.getByRole('link', { name: 'Новая версия' })
      .getAttribute('href')).toBe(
      `/ai-agent-testing/push-quality/${detail.runId}/rows/${detail.rowId}`
      + '/next'
      + '?projectId=project-1&windowDays=7&compare=prevPeriod&granularity=day',
    );
    expect(screen.queryByText('REMOVE_OR_MASK_PII')).toBeNull();
    expect(screen.getAllByText(
      /Детерминированное блокирующее правило нельзя отменить вручную/,
    ).length).toBeGreaterThan(0);
    expect(screen.queryByRole('button', { name: 'Отклонить замечание' }))
      .toBeNull();
    expect(screen.queryByRole('button', { name: 'Одобрить строку' }))
      .toBeNull();
  });

  it('explains why a high-scoring row without findings still needs review', async () => {
    vi.mocked(pushApi.getPushRowDetail).mockResolvedValue({
      ...detail,
      systemVerdict: 'PASS',
      effectiveVerdict: 'PASS',
      qualityScore: 96,
      maxSeverity: null,
      requiresManualReview: true,
      findings: [],
      allowedActions: [
        { code: 'APPROVE_ROW', enabled: true, disabledReason: null },
        { code: 'BLOCK_ROW', enabled: true, disabledReason: null },
      ],
    });
    renderPage();

    const reviewHeading = await screen.findByRole('heading', {
      name: 'Строка требует ручной проверки',
    });
    expect(reviewHeading.closest('section')?.getAttribute('data-tone'))
      .toBe('limited');
    expect(screen.getByText(
      /Отдельных замечаний правил нет.*Балл качества и количество замечаний/,
    )).toBeTruthy();
    expect(screen.getAllByText(/Отдельных замечаний правил нет/))
      .toHaveLength(1);
    expect(screen.queryByRole('heading', {
      name: 'Строка прошла проверку',
    })).toBeNull();
  });

  it('prioritizes a technical failure over a stale blocking verdict', async () => {
    vi.mocked(pushApi.getPushRowDetail).mockResolvedValue({
      ...detail,
      evaluationStatus: 'FAILED',
      contributesToBatchVerdict: false,
      allowedActions: [{
        code: 'RETRY_TECHNICAL_FAILURE',
        enabled: true,
        disabledReason: null,
      }],
    });
    renderPage();

    expect(await screen.findByRole('heading', {
      name: 'Оценку строки не удалось завершить',
    })).toBeTruthy();
    expect(screen.queryByRole('heading', {
      name: 'Строка заблокирована',
    })).toBeNull();
    expect(screen.getByRole('button', {
      name: 'Повторить технический этап',
    })).toBeTruthy();
  });

  it('shows the automatic verdict only when it differs from the final one', async () => {
    vi.mocked(pushApi.getPushRowDetail).mockResolvedValue({
      ...detail,
      systemVerdict: 'REVIEW',
      effectiveVerdict: 'PASS',
      requiresManualReview: false,
      reviewState: 'APPROVED',
      findings: [],
      allowedActions: [],
    });
    renderPage();

    const readyHeading = await screen.findByRole('heading', {
      name: 'Строка прошла проверку',
    });
    expect(readyHeading.closest('section')?.getAttribute('data-tone'))
      .toBe('ready');
    expect(screen.getByText(/Автоматический вердикт:/)).toBeTruthy();
    expect(screen.getByText('Требует проверки')).toBeTruthy();
    expect(screen.queryByText('Статус оценки')).toBeNull();
  });

  it('shows the exact LLM request and response without an extra reveal', async () => {
    renderPage();

    const exchangeHeading = await screen.findByRole('heading', {
      name: 'Промпт и ответ LLM',
    });
    expect(exchangeHeading).toBeTruthy();
    expect(exchangeHeading.closest('section')?.getAttribute('aria-live'))
      .toBeNull();
    const requestBody = screen.getByRole('region', {
      name: 'Тело запроса к LLM',
    });
    const responseBody = screen.getByRole('region', {
      name: 'Тело ответа LLM',
    });
    expect(requestBody.getAttribute('tabindex')).toBe('0');
    expect(responseBody.getAttribute('tabindex')).toBe('0');
    expect(requestBody.textContent)
      .toContain('"model": "gpt-oss-20b"');
    expect(requestBody.textContent)
      .toContain('"stream": false');
    expect(responseBody.textContent)
      .toBe('{"schemaVersion":"claim-extract-v1","claims":[]}');
    expect(screen.getByText('Нормализованный результат')).toBeTruthy();
    expect(screen.queryByText(/^Необработанный HTTP-ответ провайдера/))
      .toBeNull();
    expect(screen.getByRole('button', {
      name: 'Показать промпт и ответ: Извлечение утверждений · попытка №1 · версия промпта prompt-v1',
    }).textContent).toBe('Открыт');
    expect(pushApi.getPushSemanticExchange).toHaveBeenCalledWith(
      detail.runId,
      detail.rowId,
      detail.rowEvaluationId,
      detail.semanticStages[0].stageAttemptId,
    );
  });

  it('does not show the previous LLM body while another attempt loads', async () => {
    const secondStage = {
      ...detail.semanticStages[0],
      stageAttemptId: '52000000-0000-0000-0000-000000000002',
      semanticExecutionId: '51000000-0000-0000-0000-000000000002',
      attemptNumber: 2,
    };
    vi.mocked(pushApi.getPushRowDetail).mockResolvedValue({
      ...detail,
      semanticStages: [...detail.semanticStages, secondStage],
    });
    renderPage();

    expect((await screen.findByRole('region', {
      name: 'Тело ответа LLM',
    })).textContent).toContain('claim-extract-v1');

    vi.mocked(pushApi.getPushSemanticExchange).mockImplementation(
      () => new Promise(() => undefined),
    );
    fireEvent.click(screen.getByRole('button', {
      name: /Показать промпт и ответ: .*попытка №2/,
    }));

    await waitFor(() => {
      expect(screen.queryByRole('region', {
        name: 'Тело ответа LLM',
      })).toBeNull();
    });
    expect(screen.getByRole('progressbar')).toBeTruthy();
  });

  it('allows retrying a failed LLM exchange request', async () => {
    vi.mocked(pushApi.getPushSemanticExchange)
      .mockRejectedValueOnce(new Error('TRACE_TEMPORARILY_UNAVAILABLE'))
      .mockImplementation(() => new Promise(() => undefined));
    renderPage();

    const retry = await screen.findByRole('button', {
      name: 'Повторить загрузку',
    });
    fireEvent.click(retry);

    await waitFor(() => {
      expect(pushApi.getPushSemanticExchange).toHaveBeenCalledTimes(2);
    });
  });

  it('marks an unavailable exact response independently of normalized data', async () => {
    const exchange = await pushApi.getPushSemanticExchange(
      detail.runId,
      detail.rowId,
      detail.rowEvaluationId,
      detail.semanticStages[0].stageAttemptId,
    );
    vi.mocked(pushApi.getPushSemanticExchange).mockClear();
    vi.mocked(pushApi.getPushSemanticExchange).mockResolvedValue({
      ...exchange,
      llmResponseText: null,
      llmResponseUnavailableReason: 'EXACT_LLM_RESPONSE_NOT_RECORDED',
    });
    renderPage();

    const heading = await screen.findByRole('heading', {
      name: 'Тело ответа LLM',
    });
    expect(heading.parentElement?.querySelector('strong')?.textContent)
      .toBe('Недоступно');
    expect(screen.getByText(/EXACT_LLM_RESPONSE_NOT_RECORDED/)).toBeTruthy();
  });

  it('labels configurable LLM calls with exact evaluator identity', async () => {
    const aggregatePromptVersion = `evaluator-set:${'f'.repeat(64)}`;
    const titleVersionId = '8637d5fa-6bcd-4be5-9084-1295c515ff84';
    const friendlyVersionId = '95cbd208-b7f1-453d-b454-c61e8becfbdc';
    const baseStage = detail.semanticStages[0];
    vi.mocked(pushApi.getPushRowDetail).mockResolvedValue({
      ...detail,
      semanticStages: [{
        ...baseStage,
        stageAttemptId: '52000000-0000-0000-0000-000000000010',
        taskType: 'CONFIGURABLE_EVALUATOR_EXECUTE',
        itemRef: 'evaluator:aaaaaaaaaaaaaaaa:tov_title_length',
        evaluatorCode: 'TOV_TITLE_LENGTH',
        evaluatorVersionId: titleVersionId,
        evaluatorVersion: 2,
        evaluatorPromptVersion: `evaluator-version:${titleVersionId}:2`,
        promptVersion: aggregatePromptVersion,
        status: 'COMPLETED',
        failureReasonCode: null,
      }, {
        ...baseStage,
        stageAttemptId: '52000000-0000-0000-0000-000000000011',
        semanticExecutionId: '51000000-0000-0000-0000-000000000011',
        taskType: 'CONFIGURABLE_EVALUATOR_EXECUTE',
        itemRef: 'evaluator:aaaaaaaaaaaaaaaa:tov_friendly_tone',
        evaluatorCode: 'TOV_FRIENDLY_TONE',
        evaluatorVersionId: friendlyVersionId,
        evaluatorVersion: 1,
        evaluatorPromptVersion: `evaluator-version:${friendlyVersionId}:1`,
        promptVersion: aggregatePromptVersion,
        status: 'COMPLETED',
        failureReasonCode: null,
      }],
    });

    renderPage();

    await screen.findByRole('button', {
      name: `Показать промпт и ответ: TOV_TITLE_LENGTH · v2 · попытка №1 · версия промпта evaluator-version:${titleVersionId}:2`,
    });
    expect(screen.getByRole('button', {
      name: `Показать промпт и ответ: TOV_FRIENDLY_TONE · v1 · попытка №1 · версия промпта evaluator-version:${friendlyVersionId}:1`,
    })).toBeTruthy();
    expect(screen.queryByRole('button', {
      name: /Настраиваемая проверка.*попытка/,
    })).toBeNull();
    expect(screen.getAllByText('TOV_TITLE_LENGTH').length)
      .toBeGreaterThan(0);
    expect(screen.getAllByText('TOV_FRIENDLY_TONE').length)
      .toBeGreaterThan(0);
    expect(screen.queryByText(aggregatePromptVersion)).toBeNull();
  });

  it('submits finding review with a mandatory reason and refreshes detail', async () => {
    vi.mocked(pushApi.getPushEvaluationStatus)
      .mockResolvedValueOnce({
        runId: detail.runId,
        projectId,
        decisionVersion: 7,
        status: 'COMPLETED',
      } as never)
      .mockResolvedValue({
        runId: detail.runId,
        projectId,
        decisionVersion: 8,
        status: 'COMPLETED',
      } as never);
    const { queryClient } = renderPage();
    const invalidate = vi.spyOn(queryClient, 'invalidateQueries');
    expect((await screen.findAllByText(/PII_CONFIRMED/)).length)
      .toBeGreaterThan(0);
    const accept = screen.getByRole('button', {
      name: 'Подтвердить замечание',
    }) as HTMLButtonElement;
    expect(accept.disabled).toBe(true);

    fireEvent.change(screen.getByLabelText(
      'Обоснование решения',
    ), {
      target: { value: 'Подтверждено владельцем кампании' },
    });
    expect(accept.disabled).toBe(false);
    fireEvent.click(accept);

    await waitFor(() => expect(pushApi.reviewPushRow).toHaveBeenCalledWith(
      detail,
      'ACCEPT_FINDING',
      'Подтверждено владельцем кампании',
      detail.findings[0].id,
    ));
    await waitFor(() => expect(invalidate).toHaveBeenCalledWith({
      queryKey: pushQualityKeys.rowRoot(detail.runId, detail.rowId),
    }));
    await waitFor(() => expect(
      pushApi.getPushRowDetail,
    ).toHaveBeenCalledTimes(2));
    await waitFor(() => expect(
      pushApi.getPushEvaluationStatus,
    ).toHaveBeenCalledTimes(2));
    await waitFor(() => expect(
      queryClient.getQueryData(pushQualityKeys.run(detail.runId)),
    ).toMatchObject({ decisionVersion: 8 }));
    expect(queryClient.getQueryData([
      'push-quality-run-status',
      detail.runId,
    ])).toBeUndefined();
  });

  it('creates a corrected export only for a completed edited revision', async () => {
    const edited = {
      ...detail,
      trigger: 'EDITED_CONTENT',
      revisionNumber: 2,
    };
    vi.mocked(pushApi.getPushRowDetail).mockResolvedValue(edited);
    renderPage();

    const create = await screen.findByRole('button', {
      name: 'Подготовить исправленный CSV',
    });
    expect((create as HTMLButtonElement).disabled).toBe(false);
    fireEvent.click(create);

    await waitFor(() => expect(
      pushApi.createCorrectedPushExport,
    ).toHaveBeenCalledWith(edited, expect.any(String)));
    expect(await screen.findByText('В очереди')).toBeTruthy();
  });

  it.each(['FAILED', 'EXPIRED'] as const)(
    'replays a lost corrected export and rotates after %s',
    async (terminalStatus) => {
      const edited = {
        ...detail,
        trigger: 'EDITED_CONTENT',
        revisionNumber: 2,
      };
      vi.mocked(pushApi.getPushRowDetail).mockResolvedValue(edited);
      vi.mocked(pushApi.createCorrectedPushExport)
        .mockRejectedValueOnce(new TypeError('Failed to fetch'));
      vi.mocked(pushApi.getPushExportStatus).mockResolvedValue({
        exportId: '70000000-0000-0000-0000-000000000001',
        runId: detail.runId,
        exportType: 'CORRECTED_CSV',
        status: terminalStatus,
        selectionFingerprint: 'selection-fingerprint',
        reportFingerprint: null,
        artifactBytes: 0,
        rowCount: 0,
        failureCode: terminalStatus === 'FAILED'
          ? 'EXPORT_FAILED'
          : null,
        manifestMetadata: {},
        attemptCount: 1,
        createdAt: '2026-07-28T00:06:00Z',
        completedAt: terminalStatus === 'FAILED'
          ? '2026-07-28T00:07:00Z'
          : null,
        expiresAt: '2026-08-04T00:06:00Z',
        downloadUrl: null,
      });
      renderPage();

      const create = await screen.findByRole('button', {
        name: 'Подготовить исправленный CSV',
      });
      fireEvent.click(create);
      await waitFor(() => expect(
        pushApi.createCorrectedPushExport,
      ).toHaveBeenCalledTimes(1));
      await waitFor(() => expect(
        (create as HTMLButtonElement).disabled,
      ).toBe(false));
      fireEvent.click(create);
      await waitFor(() => expect(
        pushApi.createCorrectedPushExport,
      ).toHaveBeenCalledTimes(2));

      const firstKey = vi.mocked(
        pushApi.createCorrectedPushExport,
      ).mock.calls[0][1];
      const replayedKey = vi.mocked(
        pushApi.createCorrectedPushExport,
      ).mock.calls[1][1];
      expect(firstKey).toMatch(
        /^push-op-v1:corrected-export:g1:[0-9a-f-]{36}$/,
      );
      expect(replayedKey).toBe(firstKey);
      await waitFor(() => expect(readPushOperation(
        'corrected-export',
        [detail.runId, detail.rowEvaluationId],
      )?.state).toBe('TERMINAL'));

      fireEvent.click(create);
      await waitFor(() => expect(
        pushApi.createCorrectedPushExport,
      ).toHaveBeenCalledTimes(3));
      const nextKey = vi.mocked(
        pushApi.createCorrectedPushExport,
      ).mock.calls[2][1];
      expect(nextKey).toMatch(
        /^push-op-v1:corrected-export:g2:[0-9a-f-]{36}$/,
      );
      expect(nextKey).not.toBe(firstKey);
    },
  );

  it('refreshes the parent decision before creating a corrected child', async () => {
    const edited = {
      ...detail,
      trigger: 'EDITED_CONTENT',
      revisionNumber: 2,
      contributesToBatchVerdict: false,
      allowedActions: [
        ...detail.allowedActions,
        {
          code: 'CREATE_CORRECTED_RUN',
          enabled: true,
          disabledReason: null,
        },
      ],
    };
    vi.mocked(pushApi.getPushRowDetail).mockResolvedValue(edited);
    vi.mocked(pushApi.getPushEvaluationStatus)
      .mockResolvedValueOnce({
        runId: detail.runId,
        decisionVersion: 7,
        status: 'COMPLETED',
      } as never)
      .mockResolvedValue({
        runId: detail.runId,
        decisionVersion: 8,
        status: 'COMPLETED',
      } as never);
    renderPage();

    fireEvent.click(await screen.findByRole('button', {
      name: 'Проверить весь файл с этой версией',
    }));
    fireEvent.change(screen.getByLabelText(
      'Причина создания исправленного запуска',
    ), {
      target: { value: 'Исправление готово к полной проверке' },
    });
    fireEvent.click(screen.getByRole('button', {
      name: 'Создать запуск и проверить файл',
    }));

    await waitFor(() => expect(
      pushApi.createCorrectedPushRun,
    ).toHaveBeenCalledWith(
      edited,
      8,
      'Исправление готово к полной проверке',
      expect.any(String),
    ));
    expect(
      vi.mocked(pushApi.getPushEvaluationStatus).mock.calls.length,
    ).toBeGreaterThanOrEqual(2);
    await waitFor(() => expect(navigateMock).toHaveBeenCalledWith(
      '/ai-agent-testing/push-quality/'
        + '20000000-0000-0000-0000-000000000099',
    ));
  });

  it('creates SAME_CONTENT with explicit policy and reason, then navigates', async () => {
    vi.mocked(pushApi.getPushRowDetail)
      .mockResolvedValue(detailWithEvaluationActions);
    renderPage();

    fireEvent.click(await screen.findByText('Другие действия с версией'));
    fireEvent.click(await screen.findByRole('button', {
      name: 'Повторно оценить тот же текст',
    }));
    const submit = screen.getByRole('button', {
      name: 'Повторно оценить текст',
    }) as HTMLButtonElement;
    expect(submit.disabled).toBe(true);

    fireEvent.click(screen.getByRole('radio', {
      name: /Использовать совместимый результат из кеша/,
    }));
    fireEvent.change(screen.getByLabelText(
      'Причина повторной оценки',
    ), {
      target: { value: 'Проверить после обновления правил' },
    });
    fireEvent.click(submit);

    await waitFor(() => expect(
      pushApi.createPushRowEvaluation,
    ).toHaveBeenCalledWith(
      detailWithEvaluationActions,
      {
        mode: 'SAME_CONTENT',
        semanticCachePolicy: 'ALLOW_REUSE',
        reason: 'Проверить после обновления правил',
      },
      expect.any(String),
    ));
    await waitFor(() => expect(navigateMock).toHaveBeenCalledWith(
      `/ai-agent-testing/push-quality/${detail.runId}`
        + `/rows/${detail.rowId}/evaluations/`
        + '50000000-0000-0000-0000-000000000002',
    ));
    const persisted = Array.from(
      { length: window.sessionStorage.length },
      (_, index) => window.sessionStorage.getItem(
        window.sessionStorage.key(index) ?? '',
      ) ?? '',
    ).join('');
    expect(persisted).not.toContain('Проверить после обновления правил');
  });

  it('prefills only current content and submits an edited immutable copy', async () => {
    vi.mocked(pushApi.getPushRowDetail)
      .mockResolvedValue(detailWithEvaluationActions);
    renderPage();

    fireEvent.click(await screen.findByText('Другие действия с версией'));
    fireEvent.click(await screen.findByRole('button', {
      name: 'Изменить текст и оценить новую версию',
    }));
    const title = screen.getByLabelText(
      'Заголовок исправленной копии',
    ) as HTMLTextAreaElement;
    const description = screen.getByLabelText(
      'Описание исправленной копии',
    ) as HTMLTextAreaElement;
    expect(title.value).toBe(detail.content?.title);
    expect(description.value).toBe(detail.content?.description);
    expect(screen.queryByText('Удалите персональный идентификатор из текста.'))
      .toBeNull();

    fireEvent.change(title, {
      target: { value: 'Безопасный заголовок' },
    });
    fireEvent.click(screen.getByRole('radio', {
      name: /Выполнить новый семантический расчёт/,
    }));
    expect(screen.getByText(
      /Если семантическая оценка для строки не требуется/,
    ))
      .toBeTruthy();
    fireEvent.change(screen.getByLabelText(
      'Причина изменения копии',
    ), {
      target: { value: 'Удалили персональные данные' },
    });
    fireEvent.click(screen.getByRole('button', {
      name: 'Оценить изменённый текст',
    }));

    await waitFor(() => expect(
      pushApi.createPushRowEvaluation,
    ).toHaveBeenCalledWith(
      detailWithEvaluationActions,
      {
        mode: 'EDITED_CONTENT',
        title: 'Безопасный заголовок',
        description: detail.content?.description,
        semanticCachePolicy: 'BYPASS',
        reason: 'Удалили персональные данные',
      },
      expect.any(String),
    ));
  });

  it('reuses the technical-retry key after an unacknowledged response', async () => {
    const failed: PushRowDetail = {
      ...detail,
      trigger: 'SAME_CONTENT',
      evaluationStatus: 'FAILED',
      contributesToBatchVerdict: false,
      allowedActions: [{
        code: 'RETRY_TECHNICAL_FAILURE',
        enabled: true,
        disabledReason: null,
      }],
    };
    vi.mocked(pushApi.getPushRowDetail).mockResolvedValue(failed);
    vi.mocked(pushApi.retryPushRowEvaluation)
      .mockRejectedValueOnce(new ApiError(503, {
        reasonCode: 'TEMPORARY_FAILURE',
      }))
      .mockResolvedValueOnce({
        rowEvaluationId: failed.rowEvaluationId,
        sourceRunId: failed.runId,
        sourceRowId: failed.rowId,
        originRowId: failed.rowId,
        parentRowEvaluationId: null,
        revisionNumber: failed.revisionNumber,
        status: 'QUEUED',
        contributesToBatchVerdict: false,
        semanticCachePolicy: failed.semanticCachePolicy,
        cacheStatus: failed.cacheStatus,
        statusUrl: `/api/v1/push-evaluations/${failed.runId}`
          + `/rows/${failed.rowId}/evaluations/${failed.rowEvaluationId}`,
        etag: '"push-row-3"',
      });
    renderPage();

    const retry = await screen.findByRole('button', {
      name: 'Повторить технический этап',
    });
    fireEvent.click(retry);
    await waitFor(() => expect(
      pushApi.retryPushRowEvaluation,
    ).toHaveBeenCalledTimes(1));
    fireEvent.click(retry);
    await waitFor(() => expect(
      pushApi.retryPushRowEvaluation,
    ).toHaveBeenCalledTimes(2));

    const calls = vi.mocked(pushApi.retryPushRowEvaluation).mock.calls;
    expect(calls[0][1]).toBe(calls[1][1]);
  });

  it('renders evaluator results without showing the legacy profile table', async () => {
    const evaluatorMetrics = structuredClone(detail.displayMetrics);
    evaluatorMetrics.evaluatorResults = [{
      evaluatorCode: 'TOV_TITLE_LENGTH',
      evaluatorVersionId: '80000000-0000-0000-0000-000000000001',
      evaluatorVersion: 1,
      definitionDigest: 'c'.repeat(64),
      familyCode: 'TONE_OF_VOICE',
      taskType: 'CONFIGURABLE_EVALUATOR_EXECUTE',
      status: 'COMPLETED',
      applicable: true,
      resultSchemaVersion: 'push-evaluator-result-envelope-v1',
      safeSummaryCode: 'TOV_CALCULATED',
      score: null,
      scoreContribution: 12.5,
      penaltyContribution: 0,
      decisionAuthority: 'DECISION_ELIGIBLE',
    }];
    vi.mocked(pushApi.getPushRowDetail).mockResolvedValue({
      ...detail,
      displayMetrics: evaluatorMetrics,
    });
    renderPage();

    expect(await screen.findByRole('heading', {
      name: 'Результаты закреплённого набора проверок',
    })).toBeTruthy();
    expect(document.querySelector(
      '[data-profile-evaluation-breakdown]',
    )).toBeNull();
    const evaluator = document.querySelector(
      '[data-evaluator-result="TOV_TITLE_LENGTH"]',
    );
    expect(evaluator).toBeTruthy();
    const evaluatorRow = evaluator?.closest('[data-table-row="true"]');
    expect(Array.from(
      evaluatorRow?.querySelectorAll('[role="cell"]') ?? [],
      cell => cell.getAttribute('data-label'),
    )).toEqual([
      '\u041f\u0440\u043e\u0432\u0435\u0440\u043a\u0430',
      '\u0421\u0442\u0430\u0442\u0443\u0441',
      '\u0411\u0430\u043b\u043b',
      '\u0418\u0442\u043e\u0433',
    ]);
    expect(within(evaluator as HTMLElement).getByText(
      'TOV_TITLE_LENGTH',
    )).toBeTruthy();
    expect(screen.getByText(
      'TONE_OF_VOICE · v1',
    )).toBeTruthy();
    expect(screen.getByText('Не рассчитан')).toBeTruthy();
    expect(document.querySelector(
      '[data-evaluator-result-breakdown] .data-table-frame',
    )).toBeNull();
    const auditTrigger = screen.getByRole('button', {
      name: /Детали результата TOV_TITLE_LENGTH:/,
    });
    fireEvent.click(auditTrigger);
    const auditSurface = await screen.findByRole('group', {
      name: 'Детали результата TOV_TITLE_LENGTH',
    });
    expect(auditSurface).toBeTruthy();
    expect(within(auditSurface).getByText('Влияет на решение')).toBeTruthy();
    expect(within(auditSurface).getByText('TOV_CALCULATED')).toBeTruthy();
    expect(document.querySelector(
      '[data-evaluator-result-breakdown]',
    )?.contains(auditSurface)).toBe(true);
    fireEvent.click(auditTrigger);
    await waitFor(() => expect(screen.queryByRole('group', {
      name: 'Детали результата TOV_TITLE_LENGTH',
    })).toBeNull());
    fireEvent.click(within(evaluator as HTMLElement).getByRole('button', {
      name: 'Открыть проверку TOV_TITLE_LENGTH',
    }));
    expect(navigateMock).toHaveBeenCalledWith(
      '/ai-agent-testing/push-quality/evaluators?'
        + `projectId=${projectId}`
        + '&peek=TOV_TITLE_LENGTH',
    );
  });

  it('renders a numeric v2 evaluator on the legacy row URL without losing its reason', async () => {
    const evaluatorMetrics = structuredClone(detail.displayMetrics);
    evaluatorMetrics.evaluatorResults = [{
      evaluatorCode: 'CUSTOM_RELEVANCE',
      evaluatorVersionId: '80000000-0000-0000-0000-000000000002',
      evaluatorVersion: 2,
      definitionDigest: 'd'.repeat(64),
      familyCode: 'CONTENT_QUALITY',
      taskType: 'CONFIGURABLE_EVALUATOR_EXECUTE',
      status: 'COMPLETED',
      applicable: true,
      resultSchemaVersion: 'push-evaluator-result-envelope-v2',
      outcomeCode: null,
      safeSummaryCode: 'NUMERIC_SCORE_AVAILABLE',
      score: 75,
      scoreContribution: 30,
      penaltyContribution: null,
      decisionAuthority: 'ADVISORY_ONLY',
      rawScore: 0.75,
      reason: 'Сообщение в основном соответствует критерию.',
      evidence: [{ field: 'TITLE', quote: 'Скидка для клиента', occurrence: 1 }],
      scoreScaleVersion: 'push-evaluator-score-scale-v1',
      applicability: 'APPLICABLE',
      executionStatus: 'COMPLETED',
      scoreGroupId: 'CONTENT',
      configuredFormulaWeight: 0.4,
      effectiveFormulaWeight: 0.4,
      weightedFormulaContribution: 0.3,
    }];
    vi.mocked(pushApi.getPushRowDetail).mockResolvedValue({
      ...detail,
      displayMetrics: evaluatorMetrics,
    });
    renderPage();

    expect(await screen.findByText('75 / 100')).toBeTruthy();
    const auditTrigger = screen.getByRole('button', {
      name: /Детали результата CUSTOM_RELEVANCE:/,
    });
    expect(auditTrigger.textContent).toContain(
      'Сообщение в основном соответствует критерию.',
    );
    fireEvent.click(auditTrigger);
    const auditSurface = await screen.findByRole('group', {
      name: 'Детали результата CUSTOM_RELEVANCE',
    });
    expect(within(auditSurface).getByText('Оценка 75 из 100')).toBeTruthy();
    expect(within(auditSurface).getByText('CONTENT')).toBeTruthy();
    expect(within(auditSurface).getByText(/TITLE: «Скидка для клиента»/)).toBeTruthy();
  });

  it.each([
    [409, 'ACTIVE_EVALUATION', /выполняется или завершилась другая переоценка/],
    [410, 'SOURCE_EXPIRED', /удалён по политике хранения/],
    [412, 'REVISION_MISMATCH', /После открытия страницы строка изменилась/],
  ])('renders a recoverable command guard for HTTP %s', async (
    status,
    code,
    expectedText,
  ) => {
    vi.mocked(pushApi.getPushRowDetail)
      .mockResolvedValue(detailWithEvaluationActions);
    vi.mocked(pushApi.createPushRowEvaluation).mockReset().mockRejectedValue(
      new ApiError(status, { reasonCode: code }),
    );
    renderPage();
    fireEvent.click(await screen.findByText('Другие действия с версией'));
    fireEvent.click(await screen.findByRole('button', {
      name: 'Повторно оценить тот же текст',
    }));
    fireEvent.click(screen.getByRole('radio', {
      name: /Использовать совместимый результат из кеша/,
    }));
    fireEvent.change(screen.getByLabelText(
      'Причина повторной оценки',
    ), {
      target: { value: 'Проверка concurrency guard' },
    });
    fireEvent.click(screen.getByRole('button', {
      name: 'Повторно оценить текст',
    }));

    const commandError = await screen.findByText(expectedText);
    expect(commandError).toBeTruthy();
    fireEvent.click(within(commandError.parentElement!).getByRole('button', {
      name: 'Обновить данные',
      hidden: true,
    }));
    await waitFor(() => expect(
      pushApi.getPushRowDetail,
    ).toHaveBeenCalledTimes(2));
  });
});
