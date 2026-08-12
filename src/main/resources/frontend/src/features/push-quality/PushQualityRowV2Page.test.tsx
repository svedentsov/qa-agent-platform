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
import { createQueryClient } from '../../queryClient';
import * as pushApi from './api';
import { PushQualityRowV2Page } from './PushQualityRowV2Page';
import { pushQualityKeys } from './pushQualityQueryKeys';
import type {
  V2EvaluatorOutcome,
  V2EvaluatorResult,
  V2EvaluatorStatus,
} from './pushQualityRowV2Presentation';
import type { PushRowDetail } from './types';

const mocks = vi.hoisted(() => ({
  navigate: vi.fn(),
  getProjects: vi.fn(),
}));

vi.mock('../../hooks/useRouter', () => ({
  useRouter: () => ({
    navigate: mocks.navigate,
    pathname: window.location.pathname,
    search: window.location.search,
  }),
}));

vi.mock('./api', () => ({
  getPushEvaluationStatus: vi.fn(),
  getPushRowDetail: vi.fn(),
  getPushSemanticExchange: vi.fn(),
}));

vi.mock('../tms/api/testCaseApi', async (importOriginal) => ({
  ...(await importOriginal<typeof import('../tms/api/testCaseApi')>()),
  getProjects: mocks.getProjects,
}));

const RUN_ID = '2a13bf03-7434-495c-adc6-ffee253007d0';
const ROW_ID = 'e6c23bcb-c28f-8566-8a42-9bc9772bd1af';
const CURRENT_EVALUATION_ID = '50000000-0000-0000-0000-000000000002';
const PREVIOUS_EVALUATION_ID = '50000000-0000-0000-0000-000000000001';
const STAGE_ATTEMPT_ID = '52000000-0000-0000-0000-000000000001';
const PROJECT_ID = '10000000-0000-0000-0000-000000000001';

const evaluatorResult = ({
  evaluatorCode,
  evaluatorVersionId,
  familyCode,
  status,
  outcomeCode,
  safeSummaryCode,
}: {
  evaluatorCode: string;
  evaluatorVersionId: string;
  familyCode: string;
  status: V2EvaluatorStatus;
  outcomeCode: V2EvaluatorOutcome | null;
  safeSummaryCode: string;
}): V2EvaluatorResult => {
  const completed = status === 'COMPLETED';
  const compliant = outcomeCode === 'COMPLIANT';
  return {
    evaluatorCode,
    evaluatorVersionId,
    evaluatorVersion: 6,
    definitionDigest: 'd'.repeat(64),
    familyCode,
    taskType: 'CONFIGURABLE_EVALUATOR',
    status,
    applicable: true,
    resultSchemaVersion: 'push-evaluator-result-envelope-v1',
    outcomeCode,
    safeSummaryCode,
    score: completed ? (compliant ? 100 : 25) : null,
    scoreContribution: completed ? (compliant ? 20 : 5) : null,
    penaltyContribution: completed ? (compliant ? 0 : 30) : null,
    decisionAuthority: 'ADVISORY',
  };
};

const violationEvaluator = evaluatorResult({
  evaluatorCode: 'TOV_TITLE_LENGTH',
  evaluatorVersionId: '0117e668-8831-4ba2-aac3-f73933cf4d43',
  familyCode: 'LENGTH',
  status: 'COMPLETED',
  outcomeCode: 'VIOLATION',
  safeSummaryCode: 'RULE_VIOLATION_OBSERVED',
});
const reviewEvaluator = evaluatorResult({
  evaluatorCode: 'TOV_PROVIDER_REVIEW',
  evaluatorVersionId: '1117e668-8831-4ba2-aac3-f73933cf4d43',
  familyCode: 'TONE',
  status: 'UNAVAILABLE',
  outcomeCode: null,
  safeSummaryCode: 'PROVIDER_UNAVAILABLE',
});
const abstainEvaluator = evaluatorResult({
  evaluatorCode: 'TOV_CONTEXT_REQUIRED',
  evaluatorVersionId: '2117e668-8831-4ba2-aac3-f73933cf4d43',
  familyCode: 'CONTEXT',
  status: 'ABSTAINED',
  outcomeCode: 'ABSTAIN',
  safeSummaryCode: 'INSUFFICIENT_CONTEXT',
});
const compliantEvaluator = evaluatorResult({
  evaluatorCode: 'TOV_BRAND_VOICE',
  evaluatorVersionId: '3117e668-8831-4ba2-aac3-f73933cf4d43',
  familyCode: 'BRAND',
  status: 'COMPLETED',
  outcomeCode: 'COMPLIANT',
  safeSummaryCode: 'RULE_REQUIREMENT_SATISFIED',
});

const detail: PushRowDetail = {
  runId: RUN_ID,
  rowId: ROW_ID,
  rowEvaluationId: CURRENT_EVALUATION_ID,
  revisionNumber: 2,
  trigger: 'MANUAL_REEVALUATION',
  evaluationStatus: 'COMPLETED',
  contributesToBatchVerdict: false,
  rowVersion: 3,
  etag: '"push-row-v2"',
  reviewVersion: 1,
  semanticCachePolicy: 'ALLOW_REUSE',
  cacheStatus: 'MISS',
  semanticExecutionRef: 'semantic-execution-v2',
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
  qualityScore: 64,
  maxSeverity: 'HIGH',
  requiresManualReview: true,
  semanticState: 'COMPLETED',
  semanticStages: [{
    stageAttemptId: STAGE_ATTEMPT_ID,
    taskType: violationEvaluator.taskType,
    itemRef: 'evaluator:tov_title_length',
    evaluatorCode: violationEvaluator.evaluatorCode,
    evaluatorVersionId: violationEvaluator.evaluatorVersionId,
    evaluatorVersion: violationEvaluator.evaluatorVersion,
    evaluatorPromptVersion: 'prompt-v6',
    attemptNumber: 1,
    status: 'COMPLETED',
    modelFingerprint: 'model-fingerprint-v2',
    promptVersion: 'prompt-v6',
    rubricVersion: 'rubric-v3',
    outputSchemaVersion: 'configurable-evaluator-v1',
    semanticExecutionId: '51000000-0000-0000-0000-000000000001',
    failureReasonCode: null,
    inputTokens: 312,
    outputTokens: 74,
    latencyMillis: 860,
    startedAt: '2026-08-12T12:00:00Z',
    completedAt: '2026-08-12T12:00:01Z',
  }],
  reviewState: 'OPEN',
  content: {
    title: 'Вы опять всё испортили — исправляйтесь',
    description: 'Проверьте детали сообщения.',
  },
  displayMetrics: {
    evaluatorResults: [
      violationEvaluator,
      reviewEvaluator,
      abstainEvaluator,
      compliantEvaluator,
    ],
  },
  dimensions: {},
  findings: [],
  corpus: {
    status: 'BATCH_COMPUTED',
    basisRunId: RUN_ID,
    duplicateType: null,
    clusterId: null,
    clusterSize: 1,
    semanticNearDuplicate: false,
    canonicalForBatchVerdict: true,
  },
  lineage: {
    initialRowEvaluationId: PREVIOUS_EVALUATION_ID,
    latestRowEvaluationId: CURRENT_EVALUATION_ID,
    profileVersion: 'profile-v4',
    ruleVersion: 'rules-v3',
    promptVersion: 'prompt-v6',
    rubricVersion: 'rubric-v3',
    modelCapabilityProfileVersion: 'model-cap-v2',
    modelFingerprint: 'model-fingerprint-v2',
    sourceSha256: 'b'.repeat(64),
    configFingerprint: 'c'.repeat(64),
    evaluatedAt: '2026-08-12T12:00:01Z',
  },
  revisionHistory: [{
    rowEvaluationId: CURRENT_EVALUATION_ID,
    revisionNumber: 2,
    parentRowEvaluationId: PREVIOUS_EVALUATION_ID,
    trigger: 'MANUAL_REEVALUATION',
    status: 'COMPLETED',
    contributesToBatchVerdict: false,
    systemVerdict: 'BLOCK',
    effectiveVerdict: 'BLOCK',
    reviewVersion: 1,
    qualityScore: 64,
    cacheStatus: 'MISS',
    createdBy: 'qa-lead',
    createdAt: '2026-08-12T11:59:00Z',
    completedAt: '2026-08-12T12:00:01Z',
  }, {
    rowEvaluationId: PREVIOUS_EVALUATION_ID,
    revisionNumber: 1,
    parentRowEvaluationId: null,
    trigger: 'BATCH_INITIAL',
    status: 'COMPLETED',
    contributesToBatchVerdict: true,
    systemVerdict: 'REVIEW',
    effectiveVerdict: 'REVIEW',
    reviewVersion: 0,
    qualityScore: 72,
    cacheStatus: 'MISS',
    createdBy: 'worker',
    createdAt: '2026-08-12T11:00:00Z',
    completedAt: '2026-08-12T11:00:01Z',
  }],
  allowedActions: [],
};

const exactResponseText = JSON.stringify({
  decision: 'VIOLATION',
  marker: 'exact-response-body',
});

const semanticExchange = {
  contractVersion: 'push-score-explanation-v1',
  runId: RUN_ID,
  rowId: ROW_ID,
  rowEvaluationId: CURRENT_EVALUATION_ID,
  stageAttemptId: STAGE_ATTEMPT_ID,
  taskType: violationEvaluator.taskType,
  attemptNumber: 1,
  attemptStatus: 'COMPLETED',
  failureReasonCode: null,
  startedAt: '2026-08-12T12:00:00Z',
  completedAt: '2026-08-12T12:00:01Z',
  retentionDeadline: '2026-08-19T12:00:00Z',
  requestState: 'AVAILABLE',
  requestReasonCode: null,
  request: {
    provider: 'OLLAMA',
    model: 'gpt-oss:20b',
    messages: [{ role: 'system', content: 'Проверь правило длины.' }],
    body: {
      model: 'gpt-oss:20b',
      requestMarker: 'exact-request-body',
      messages: [{ role: 'system', content: 'Проверь правило длины.' }],
      stream: false,
    },
    maximumOutputTokens: 512,
    responseSchemaName: 'configurable-evaluator-v1',
    responseSchema: { type: 'object' },
    runtimeOptions: { temperature: 0 },
    toolsEnabled: false,
    providerStorageEnabled: false,
    inputDigest: '1'.repeat(64),
    envelopeDigest: '2'.repeat(64),
    securedRequestDigest: '3'.repeat(64),
  },
  llmRequestText: '[system]\nПроверь правило длины.',
  responseState: 'AVAILABLE',
  responseReasonCode: null,
  response: {
    representation: 'NORMALIZED_ACCEPTED_TYPED_RESULT',
    schemaVersion: 'configurable-evaluator-v1',
    payload: { outcome: 'VIOLATION' },
    outputFingerprint: '4'.repeat(64),
  },
  llmResponseText: exactResponseText,
  llmResponseUnavailableReason: null,
  rawProviderResponseStored: false,
  reasoningStored: false,
};

const v2Path = `/ai-agent-testing/push-quality/${RUN_ID}`
  + `/rows/${ROW_ID}/v2/evaluations/${CURRENT_EVALUATION_ID}`;
const classicPath = `/ai-agent-testing/push-quality/${RUN_ID}`
  + `/rows/${ROW_ID}/evaluations/${CURRENT_EVALUATION_ID}`;
const runStatus = {
  runId: RUN_ID,
  projectId: PROJECT_ID,
  sourceFilename: 'push-quality.csv',
  sourceSha256: 'b'.repeat(64),
  decisionVersion: 7,
  status: 'COMPLETED',
};

const renderPage = ({
  preload = true,
  rowDetail = detail,
}: {
  preload?: boolean;
  rowDetail?: PushRowDetail;
} = {}) => {
  const queryClient = createQueryClient({
    defaultOptions: {
      queries: { retry: false },
      mutations: { retry: false },
    },
  });
  vi.mocked(pushApi.getPushRowDetail).mockResolvedValue(rowDetail);
  if (preload) {
    queryClient.setQueryData(
      pushQualityKeys.row(RUN_ID, ROW_ID, CURRENT_EVALUATION_ID),
      rowDetail,
    );
    queryClient.setQueryData(pushQualityKeys.run(RUN_ID), runStatus);
  }
  return render(
    <QueryClientProvider client={queryClient}>
      <PushQualityRowV2Page
        runId={RUN_ID}
        rowId={ROW_ID}
        rowEvaluationId={CURRENT_EVALUATION_ID}
      />
    </QueryClientProvider>,
  );
};

beforeEach(() => {
  window.history.replaceState({}, '', v2Path);
  window.sessionStorage.clear();
  window.localStorage.removeItem(
    'qa-agent-platform:sidebar-visibility:push-quality-row-project-list',
  );
  mocks.navigate.mockReset();
  mocks.getProjects.mockReset().mockResolvedValue([]);
  vi.mocked(pushApi.getPushRowDetail).mockReset().mockResolvedValue(detail);
  vi.mocked(pushApi.getPushEvaluationStatus)
    .mockReset()
    .mockResolvedValue(runStatus as never);
  vi.mocked(pushApi.getPushSemanticExchange)
    .mockReset()
    .mockResolvedValue(semanticExchange as never);
});

afterEach(() => {
  cleanup();
  window.sessionStorage.clear();
  vi.clearAllMocks();
});

describe('PushQualityRowV2Page', () => {
  it('opens directly from a cold cache and replaces loading with the result', async () => {
    renderPage({ preload: false });

    expect(screen.getByText('Загружаем новую версию оценки строки')).toBeTruthy();
    expect(await screen.findByRole('heading', { name: 'Результаты проверок' }))
      .toBeTruthy();
    expect(pushApi.getPushRowDetail).toHaveBeenCalledWith(
      RUN_ID,
      ROW_ID,
      CURRENT_EVALUATION_ID,
    );
  });

  it('keeps both interface versions comparable and expands the default attention filter', async () => {
    renderPage();

    await screen.findByRole('heading', { name: 'Результаты проверок' });
    expect(window.location.pathname).toBe(v2Path);
    expect(screen.getByText('V2', { selector: '[aria-current="page"]' }))
      .toBeTruthy();
    expect(screen.getByRole('link', { name: 'Классический' }).getAttribute('href'))
      .toBe(classicPath);

    expect(screen.getByText('3 из 4')).toBeTruthy();
    expect(screen.getByRole('button', { name: /^Требуют внимания\s*3$/ })
      .getAttribute('aria-pressed')).toBe('true');
    const evaluatorList = screen.getByRole('region', { name: 'Список проверок' });
    expect(within(evaluatorList).getAllByRole('button')).toHaveLength(3);
    expect(within(evaluatorList).queryByText(compliantEvaluator.evaluatorCode))
      .toBeNull();

    fireEvent.click(screen.getByRole('button', { name: /^Все\s*4$/ }));

    await waitFor(() => {
      expect(within(evaluatorList).getAllByRole('button')).toHaveLength(4);
    });
    expect(within(evaluatorList).getByText(compliantEvaluator.evaluatorCode))
      .toBeTruthy();
  });

  it('loads the exact request and response only after selecting their tabs', async () => {
    renderPage();

    const evaluatorList = await screen.findByRole('region', {
      name: 'Список проверок',
    });
    expect(pushApi.getPushSemanticExchange).not.toHaveBeenCalled();
    fireEvent.click(within(evaluatorList).getByRole('button', {
      name: new RegExp(violationEvaluator.evaluatorCode),
    }));

    const requestTab = screen.getByRole('tab', { name: 'Запрос LLM' });
    expect((requestTab as HTMLButtonElement).disabled).toBe(false);
    fireEvent.click(requestTab);

    const requestBody = await screen.findByRole('region', {
      name: 'Тело запроса к LLM',
    });
    expect(requestBody.textContent).toContain('"requestMarker": "exact-request-body"');
    expect(pushApi.getPushSemanticExchange).toHaveBeenCalledWith(
      RUN_ID,
      ROW_ID,
      CURRENT_EVALUATION_ID,
      STAGE_ATTEMPT_ID,
    );

    fireEvent.click(screen.getByRole('tab', { name: 'Ответ LLM' }));

    const responseBody = await screen.findByRole('region', {
      name: 'Тело ответа LLM',
    });
    expect(responseBody.textContent).toBe(exactResponseText);
    expect(pushApi.getPushSemanticExchange).toHaveBeenCalledTimes(1);
  });

  it('uses the latest completed matching semantic attempt by default', async () => {
    const latestStageAttemptId = '52000000-0000-0000-0000-000000000002';
    const latestStage = {
      ...detail.semanticStages[0],
      stageAttemptId: latestStageAttemptId,
      attemptNumber: 2,
      startedAt: '2026-08-12T12:01:00Z',
      completedAt: '2026-08-12T12:01:01Z',
    };
    const detailWithTwoCompletedAttempts: PushRowDetail = {
      ...detail,
      semanticStages: [detail.semanticStages[0], latestStage],
    };
    vi.mocked(pushApi.getPushSemanticExchange).mockResolvedValue({
      ...semanticExchange,
      stageAttemptId: latestStageAttemptId,
      attemptNumber: 2,
    } as never);

    renderPage({ rowDetail: detailWithTwoCompletedAttempts });

    const attemptPicker = await screen.findByRole('combobox', {
      name: 'Попытка LLM',
    }) as HTMLSelectElement;
    expect(attemptPicker.value).toBe(latestStageAttemptId);

    fireEvent.click(screen.getByRole('tab', { name: 'Запрос LLM' }));

    await waitFor(() => {
      expect(pushApi.getPushSemanticExchange).toHaveBeenCalledWith(
        RUN_ID,
        ROW_ID,
        CURRENT_EVALUATION_ID,
        latestStageAttemptId,
      );
    });
  });

  it('shows the original system verdict when the effective verdict overrides it', async () => {
    const overriddenDetail: PushRowDetail = {
      ...detail,
      systemVerdict: 'REVIEW',
      effectiveVerdict: 'PASS',
      reviewState: 'APPROVED',
      requiresManualReview: false,
    };

    renderPage({ rowDetail: overriddenDetail });

    expect(await screen.findByRole('heading', { name: 'Строка прошла проверку' }))
      .toBeTruthy();
    expect(screen.getByText(/Системный вердикт|Вердикт системы/i)).toBeTruthy();
    expect(screen.getByText('Требует проверки')).toBeTruthy();
  });

  it('reveals all persisted finding evidence and diagnostic fields', async () => {
    const detailWithFinding: PushRowDetail = {
      ...detail,
      findings: [{
        id: '60000000-0000-0000-0000-000000000001',
        ruleCode: 'PII_CONFIRMED',
        severity: 'CRITICAL',
        source: 'DETERMINISTIC',
        blocksRelease: true,
        evidence: [{
          field: 'TITLE',
          startCodePoint: 0,
          endCodePoint: 38,
          excerpt: 'finding-evidence-marker',
        }],
        details: {
          observedLength: 38,
          maximumLength: 21,
          marker: 'finding-details-marker',
        },
        rationaleCode: 'CONFIRMED_PERSONAL_IDENTIFIER',
        verificationStatus: 'VERIFIED',
        resolution: 'OPEN',
      }],
    };

    const { container } = renderPage({ rowDetail: detailWithFinding });

    const rule = await screen.findByText(/PII_CONFIRMED/);
    const finding = rule.closest('li');
    expect(finding).toBeTruthy();
    const disclosure = finding?.querySelector('details');
    const summary = disclosure?.querySelector('summary');
    expect(disclosure).toBeTruthy();
    expect(summary).toBeTruthy();

    fireEvent.click(summary as HTMLElement);

    expect((disclosure as HTMLDetailsElement).open).toBe(true);
    const findingText = finding?.textContent ?? '';
    expect(findingText).toContain('finding-evidence-marker');
    expect(findingText).toContain('finding-details-marker');
    expect(findingText).toContain('CONFIRMED_PERSONAL_IDENTIFIER');
    expect(findingText).toContain('Подтверждено проверкой');
    expect(container.querySelector('[data-push-quality-row-v2-page]')).toBeTruthy();
  });

  it('disables trace tabs for an evaluator without an exactly matching stage', async () => {
    renderPage();

    const evaluatorList = await screen.findByRole('region', {
      name: 'Список проверок',
    });
    fireEvent.click(within(evaluatorList).getByRole('button', {
      name: new RegExp(reviewEvaluator.evaluatorCode),
    }));

    await screen.findByRole('heading', {
      level: 3,
      name: reviewEvaluator.evaluatorCode,
    });
    expect((screen.getByRole('tab', { name: 'Итог' }) as HTMLButtonElement).disabled)
      .toBe(false);
    ['Запрос LLM', 'Ответ LLM', 'Метаданные'].forEach((name) => {
      expect((screen.getByRole('tab', { name }) as HTMLButtonElement).disabled)
        .toBe(true);
    });
    expect(pushApi.getPushSemanticExchange).not.toHaveBeenCalled();
  });

  it('builds the exact V2 link for a historical revision', async () => {
    renderPage();

    const revisionLink = await screen.findByRole('link', { name: 'Открыть в V2' });
    expect(revisionLink.getAttribute('href')).toBe(
      `/ai-agent-testing/push-quality/${RUN_ID}/rows/${ROW_ID}`
      + `/v2/evaluations/${PREVIOUS_EVALUATION_ID}`,
    );
  });
});
