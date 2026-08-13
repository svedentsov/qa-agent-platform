import { QueryClientProvider } from '@tanstack/react-query';
import type { ReactNode } from 'react';
import {
  cleanup,
  fireEvent,
  render,
  screen,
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
  semanticStages: [],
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
  vi.restoreAllMocks();
});

describe('PushQualityRowNextPage', () => {
  it('connects the source, evidence matrix, verdict and formula contribution', async () => {
    const scrollIntoView = vi.fn();
    Object.defineProperty(Element.prototype, 'scrollIntoView', {
      configurable: true,
      value: scrollIntoView,
    });
    vi.mocked(pushApi.getPushRowDetail).mockResolvedValue(detail);
    vi.mocked(pushApi.getPushEvaluationStatus).mockResolvedValue({
      projectId: 'project-1',
      sourceFilename: 'input.csv',
    } as Awaited<ReturnType<typeof pushApi.getPushEvaluationStatus>>);

    render(
      <QueryClientProvider client={createQueryClient()}>
        <PushQualityRowNextPage runId="run-1" rowId="row-1" />
      </QueryClientProvider>,
    );

    expect(await screen.findByRole('heading', { name: 'Матрица доказательств' }))
      .not.toBeNull();
    expect(screen.getByText('Сладкая минутка 🍦')).not.toBeNull();
    const resultButton = screen.getByRole('button', { name: /TOV_USER_BENEFIT/ });
    expect(resultButton.getAttribute('aria-pressed'))
      .toBe('true');
    fireEvent.click(resultButton);
    expect(scrollIntoView).toHaveBeenCalled();
    expect(screen.getByText('Польза для пользователя сформулирована недостаточно явно.'))
      .not.toBeNull();
    expect(screen.getByText('5%')).not.toBeNull();
    expect(screen.getByRole('button', { name: /Требуют внимания 1/ }).getAttribute('aria-pressed'))
      .toBe('true');
  });
});
