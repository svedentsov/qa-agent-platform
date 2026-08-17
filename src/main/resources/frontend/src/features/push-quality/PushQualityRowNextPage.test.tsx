import { QueryClientProvider } from '@tanstack/react-query';
import type { ReactNode } from 'react';
import {
  cleanup,
  createEvent,
  fireEvent,
  render,
  screen,
  within,
} from '@testing-library/react';
import {
  afterEach,
  describe,
  expect,
  it,
  vi,
} from 'vitest';
import { createQueryClient } from '../../queryClient';
import * as pushApi from './api';
import * as globalEvaluatorApi from './pushGlobalEvaluatorApi';
import { PushQualityRowNextPage } from './PushQualityRowNextPage';
import type { PushRowDetail } from './types';

vi.mock('../../hooks/useRouter', () => ({
  useRouter: () => ({
    navigate: vi.fn(),
    pathname: window.location.pathname,
    search: window.location.search,
  }),
}));

vi.mock('./PushQualitySectionShell', () => ({
  PushQualitySectionShell: ({ children }: { children: ReactNode }) => (
    <div>{children}</div>
  ),
}));

vi.mock('./api', () => ({
  getPushEvaluationStatus: vi.fn(),
  getPushRowDetail: vi.fn(),
}));

vi.mock('./pushGlobalEvaluatorApi', () => ({
  listGlobalPushEvaluators: vi.fn(),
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
  maskedUserId: 'u-***-42',
  contentHash: 'content-hash',
  platform: 'ANDROID',
  provider: 'FCM',
  providerProfileVersion: 'provider-v1',
  sourceState: 'AVAILABLE',
  contentVisibility: 'VISIBLE',
  systemVerdict: 'WARN',
  effectiveVerdict: 'WARN',
  qualityScore: 72,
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
  },
  displayMetrics: {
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
      score: 25,
      scoreContribution: 25,
      penaltyContribution: 0,
      decisionAuthority: 'ADVISORY',
      rawScore: 0.25,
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

afterEach(() => {
  cleanup();
  window.localStorage.removeItem('push-quality-row-evidence-height-v1');
  window.localStorage.removeItem('push-quality-row-decision-rail-width-v1');
  vi.restoreAllMocks();
});

describe('PushQualityRowNextPage', () => {
  it('connects the source, evidence matrix, verdict and formula contribution', async () => {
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
        description: 'Проверяет, сформулирована ли польза для пользователя.',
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

    expect(await screen.findByRole('heading', { name: 'Матрица доказательств' }))
      .not.toBeNull();
    expect(screen.getByText('Сладкая минутка 🍦')).not.toBeNull();
    const decisionRail = screen.getByRole('complementary', {
      name: 'Итог и сообщение',
    });
    const verdictPanel = within(decisionRail).getByText('Балл качества').closest('section');
    const sourcePanel = within(decisionRail).getByRole('heading', {
      name: 'Сообщение',
    }).closest('section');
    expect(verdictPanel?.nextElementSibling).toBe(sourcePanel);
    expect(within(decisionRail).queryByRole('region', { name: 'Доказательство' })).toBeNull();
    expect(screen.getByRole('region', { name: 'Доказательство' })).not.toBeNull();
    expect(document.querySelector('[data-push-quality-navigation-row="true"]')).toBeNull();
    expect(screen.queryByRole('searchbox')).toBeNull();
    const filterTabs = screen.getByRole('tablist', {
      name: 'Фильтр результатов матрицы',
    });
    const attentionTab = within(filterTabs).getByRole('tab', {
      name: 'Требуют внимания 1',
    });
    expect(attentionTab.getAttribute('aria-selected')).toBe('true');
    expect(within(filterTabs).getByRole('tab', { name: 'Все 1' })).not.toBeNull();
    const columnSettingsButton = await screen.findByRole('button', {
      name: 'Настройка колонок: 8 из 8',
    });
    expect(columnSettingsButton.textContent).toBe('');
    expect(screen.queryByText('Технические данные и происхождение')).toBeNull();
    for (const name of [
      'Название проверки',
      'Код',
      'Группа',
      'Статус',
      'Балл',
      'Итог',
      'Вес в формуле',
      'Запусков LLM',
    ]) {
      expect(screen.getByRole('columnheader', { name })).not.toBeNull();
    }
    const labelHeader = screen.getByRole('columnheader', {
      name: 'Название проверки',
    });
    fireEvent.click(within(labelHeader).getByRole('button', {
      name: 'Название проверки',
    }));
    expect(labelHeader.getAttribute('aria-sort')).toBe('ascending');
    fireEvent.click(within(labelHeader).getByRole('button', {
      name: 'Название проверки',
    }));
    expect(labelHeader.getAttribute('aria-sort')).toBe('descending');
    await screen.findByRole('button', {
      name: 'Польза для пользователя: TOV_USER_BENEFIT',
    });
    const resultButton = screen.getByRole('button', {
      name: 'Польза для пользователя: TOV_USER_BENEFIT',
    });
    expect(resultButton.getAttribute('aria-pressed'))
      .toBe('true');
    const resultRow = resultButton.closest('[role="row"]');
    expect(resultRow).not.toBeNull();
    expect(within(resultRow!).getByText('TOV_USER_BENEFIT')).not.toBeNull();
    expect(within(resultRow!).getByText('Стиль')).not.toBeNull();
    expect(within(resultRow!).getByText(
      'Польза для пользователя сформулирована недостаточно явно.',
    )).not.toBeNull();
    expect(within(resultRow!).getByText('20%')).not.toBeNull();
    expect(within(resultRow!).getByText('1')).not.toBeNull();
    const groupHeader = screen.getByRole('rowheader', { name: 'Стиль 1' });
    expect(groupHeader.parentElement?.getAttribute('data-group-key')).toBe('STYLE');
    const groupingButton = screen.getByRole('button', {
      name: 'Группировка: включена',
    });
    expect(groupingButton.getAttribute('aria-pressed')).toBe('true');
    expect(groupingButton.textContent).toBe('');
    expect(groupingButton.compareDocumentPosition(columnSettingsButton)
      & Node.DOCUMENT_POSITION_FOLLOWING).not.toBe(0);
    fireEvent.click(groupingButton);
    expect(screen.queryByRole('rowheader', { name: 'Стиль 1' })).toBeNull();
    expect(screen.getByRole('button', {
      name: 'Группировка: выключена',
    }).getAttribute('aria-pressed')).toBe('false');
    const flatResultButton = screen.getByRole('button', {
      name: 'Польза для пользователя: TOV_USER_BENEFIT',
    });
    expect(flatResultButton).not.toBeNull();
    fireEvent.click(flatResultButton);
    expect(within(screen.getByRole('region', { name: 'Доказательство' })).getByText(
      'Польза для пользователя сформулирована недостаточно явно.',
    )).not.toBeNull();
    expect(screen.getByText('5%')).not.toBeNull();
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
    expect(decisionRailResizeHandle.getAttribute('aria-valuenow')).toBe('304');
    fireEvent.keyDown(decisionRailResizeHandle, { key: 'ArrowLeft' });
    expect(decisionRailResizeHandle.getAttribute('aria-valuenow')).toBe('328');
    fireEvent.keyDown(decisionRailResizeHandle, { key: 'Home' });
    expect(decisionRailResizeHandle.getAttribute('aria-valuenow')).toBe('260');
    fireEvent.keyDown(decisionRailResizeHandle, { key: 'End' });
    expect(decisionRailResizeHandle.getAttribute('aria-valuenow')).toBe('520');
    fireEvent.doubleClick(decisionRailResizeHandle);
    expect(decisionRailResizeHandle.getAttribute('aria-valuenow')).toBe('304');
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
    const railPointerMove = createEvent.pointerMove(decisionRailResizeHandle, {
      bubbles: true,
      cancelable: true,
    });
    Object.defineProperties(railPointerMove, {
      buttons: { value: 1 },
      clientX: { value: 660 },
      pointerId: { value: 8 },
    });
    fireEvent(decisionRailResizeHandle, railPointerMove);
    expect(decisionRailResizeHandle.getAttribute('aria-valuenow')).toBe('344');
    const railPointerUp = createEvent.pointerUp(decisionRailResizeHandle, {
      bubbles: true,
      cancelable: true,
    });
    Object.defineProperty(railPointerUp, 'pointerId', { value: 8 });
    fireEvent(decisionRailResizeHandle, railPointerUp);
  });
});
