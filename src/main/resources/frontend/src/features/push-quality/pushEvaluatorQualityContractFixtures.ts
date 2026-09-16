import type {
  PushEvaluatorQualityCapabilitiesV1,
  PushEvaluatorQualityComparisonItemPageV1,
  PushEvaluatorQualityComparisonSliceV1,
  PushEvaluatorQualityComparisonV1,
  PushEvaluatorQualityDetailV1,
  PushEvaluatorQualityEvidenceItemV1,
  PushEvaluatorQualityEvidenceRevisionV1,
  PushEvaluatorQualityMatrixV1,
  PushEvaluatorQualityMetricCodeV1,
  PushEvaluatorQualityMetricEstimateV2,
  PushEvaluatorQualityPreflightV1,
  PushEvaluatorQualityRecommendationV1,
  PushEvaluatorQualityTechnicalGateV1,
  PushEvaluatorQualityVersionRefV1,
  PushQualityAnnotationAssignmentV1,
  PushQualityAnnotationBatchPageV1,
} from './pushEvaluatorQualityApiContract.generated';

export const PUSH_EVALUATOR_QUALITY_FIXTURE_VERSION = 'eqd-fixtures-v1' as const;
export const PUSH_EVALUATOR_QUALITY_FIXTURE_PROJECT_ID = '11111111-1111-4111-8111-111111111111';
export const PUSH_EVALUATOR_QUALITY_FIXTURE_EVALUATOR_CODE = 'TOV_TITLE_LENGTH';
export const PUSH_EVALUATOR_QUALITY_FIXTURE_COMPARISON_ID = '33333333-3333-4333-8333-333333333301';
export const PUSH_EVALUATOR_QUALITY_FIXTURE_BATCH_ID = '77777777-7777-4777-8777-777777777701';
export const PUSH_EVALUATOR_QUALITY_FIXTURE_PILOT_ID = '77777777-7777-4777-8777-777777777702';

export const PUSH_EVALUATOR_QUALITY_FIXTURE_SCENARIOS = [
  'normal-pair',
  'initial-baseline',
  'incomparable',
  'label-blocked',
  'technical-blocked',
  'insufficient',
  'regression',
  'improvement',
  'no-change',
  'mixed',
  'cost-partial',
  'cost-unconfigured',
  'stale',
  'permission-denied',
  'safe-not-found',
  'projection-pending',
  'in-progress-cancel',
  'loading',
  'empty',
  'partial-error',
  'failed-retry',
  'large-matrix',
  'large-evidence',
  'reviewer-a',
  'reviewer-b',
  'disagreement',
  'adjudicator',
] as const;

export type PushEvaluatorQualityFixtureScenario =
  (typeof PUSH_EVALUATOR_QUALITY_FIXTURE_SCENARIOS)[number];

export const isPushEvaluatorQualityFixtureScenario = (
  value: string | null | undefined,
): value is PushEvaluatorQualityFixtureScenario => (
  Boolean(value)
  && PUSH_EVALUATOR_QUALITY_FIXTURE_SCENARIOS.includes(
    value as PushEvaluatorQualityFixtureScenario,
  )
);

export const PUSH_EVALUATOR_QUALITY_FIXTURE_SCENARIO_LABELS:
Record<PushEvaluatorQualityFixtureScenario, string> = {
  'normal-pair': 'Сопоставимая пара',
  'initial-baseline': 'Первый baseline',
  incomparable: 'Несопоставимые версии',
  'label-blocked': 'Заблокирована разметка',
  'technical-blocked': 'Техническая блокировка',
  insufficient: 'Недостаточно данных',
  regression: 'Вероятная регрессия',
  improvement: 'Вероятное улучшение',
  'no-change': 'Нет значимого изменения',
  mixed: 'Смешанный результат',
  'cost-partial': 'Неполная стоимость',
  'cost-unconfigured': 'Стоимость не настроена',
  stale: 'Устаревшее сравнение',
  'permission-denied': 'Нет доступа',
  'safe-not-found': 'Безопасный 404',
  'projection-pending': 'Проекция решения обновляется',
  'in-progress-cancel': 'Comparison выполняется',
  loading: 'Долгая загрузка',
  empty: 'Пустая история',
  'partial-error': 'Частичная ошибка',
  'failed-retry': 'Ошибка с повтором',
  'large-matrix': 'Большая Matrix',
  'large-evidence': 'Большая выборка строк',
  'reviewer-a': 'Слепая очередь reviewer A',
  'reviewer-b': 'Слепая очередь reviewer B',
  disagreement: 'Расхождение голосов',
  adjudicator: 'Очередь adjudicator',
};

const digest = (digit: string): string => digit.repeat(64);
const NOW = '2026-08-30T09:30:00Z';

const version = (
  versionId: string,
  number: number,
  label: string,
  digestDigit: string,
): PushEvaluatorQualityVersionRefV1 => ({
  versionId,
  version: number,
  artifactDigest: digest(digestDigit),
  label,
});

const BASELINE_VERSION = version(
  '22222222-2222-4222-8222-222222222221',
  21,
  'v21 · предыдущая одобренная',
  'a',
);
const CANDIDATE_VERSION = version(
  '22222222-2222-4222-8222-222222222222',
  22,
  'v22 · кандидат',
  'b',
);

const capabilities = (
  overrides: Partial<PushEvaluatorQualityCapabilitiesV1> = {},
): PushEvaluatorQualityCapabilitiesV1 => ({
  canViewOracleRows: true,
  canCreateComparison: true,
  canCancelOrRetry: true,
  canDecide: true,
  canOverride: false,
  canPinBaseline: true,
  canAnnotate: true,
  canAdjudicate: true,
  canCurateGolden: true,
  earlyUiEnabled: true,
  fixtureModeAllowed: true,
  readModelEnabled: true,
  commandsEnabled: true,
  canonicalRoutesEnabled: true,
  reasonCodes: [],
  ...overrides,
});

const METRIC_UNITS: Record<PushEvaluatorQualityMetricCodeV1, string> = {
  TRUE_POSITIVES: 'count',
  FALSE_POSITIVES: 'count',
  TRUE_NEGATIVES: 'count',
  FALSE_NEGATIVES: 'count',
  ABSTAINED: 'count',
  ACCURACY: 'ratio',
  PRECISION: 'ratio',
  RECALL: 'ratio',
  SPECIFICITY: 'ratio',
  F1: 'ratio',
  F_BETA: 'ratio',
  FALSE_POSITIVE_RATE: 'ratio',
  FALSE_NEGATIVE_RATE: 'ratio',
  FALSE_DISCOVERY_RATE: 'ratio',
  AGREEMENT: 'ratio',
  MANUAL_AGREEMENT: 'ratio',
  KRIPPENDORFF_ALPHA: 'ratio',
  COVERAGE: 'ratio',
  DECISION_COVERAGE: 'ratio',
  ABSTAIN_RATE: 'ratio',
  ERROR_RATE: 'ratio',
  MISSING_RATE: 'ratio',
  LATENCY_P50_MS: 'ms',
  LATENCY_P95_MS: 'ms',
  LATENCY_P99_MS: 'ms',
  LATENCY_TOTAL_MS: 'ms',
  INPUT_TOKENS: 'tokens',
  OUTPUT_TOKENS: 'tokens',
  CACHED_TOKENS: 'tokens',
  REASONING_TOKENS: 'tokens',
  TOTAL_TOKENS: 'tokens',
  COST: 'RUB',
};

const metric = (
  code: PushEvaluatorQualityMetricCodeV1,
  value: number | null,
  overrides: Partial<PushEvaluatorQualityMetricEstimateV2> = {},
): PushEvaluatorQualityMetricEstimateV2 => ({
  code,
  status: value === null ? 'UNAVAILABLE' : 'DEFINED',
  value,
  unit: METRIC_UNITS[code],
  reasonCode: value === null ? 'FIXTURE_VALUE_UNAVAILABLE' : 'FIXTURE_ESTIMATE',
  sampleSize: 240,
  confidenceLevel: 0.95,
  ciMethod: value === null ? 'UNAVAILABLE' : 'WILSON_OR_BOOTSTRAP',
  weighted: false,
  ...overrides,
});

const metrics = (
  f1: number,
  coverage: number,
  decisionCoverage: number,
): PushEvaluatorQualityMetricEstimateV2[] => [
  metric('ACCURACY', f1 + 0.018, { lowerBound: f1 - 0.018, upperBound: f1 + 0.052, numerator: Math.round((f1 + 0.018) * 240), denominator: 240 }),
  metric('PRECISION', f1 + 0.012, { lowerBound: f1 - 0.026, upperBound: f1 + 0.049 }),
  metric('RECALL', f1 - 0.011, { lowerBound: f1 - 0.054, upperBound: f1 + 0.031 }),
  metric('F1', f1, { lowerBound: f1 - 0.037, upperBound: f1 + 0.036 }),
  metric('FALSE_POSITIVE_RATE', Math.max(0, 0.08 - (f1 - 0.8) / 2)),
  metric('FALSE_NEGATIVE_RATE', Math.max(0, 0.1 - (f1 - 0.8) / 2)),
  metric('MANUAL_AGREEMENT', f1 + 0.025),
  metric('COVERAGE', coverage),
  metric('DECISION_COVERAGE', decisionCoverage),
  metric('ABSTAIN_RATE', Math.max(0, coverage - decisionCoverage)),
  metric('ERROR_RATE', 0.008),
  metric('MISSING_RATE', 0.012),
  metric('LATENCY_P50_MS', 418),
  metric('LATENCY_P95_MS', 912),
  metric('INPUT_TOKENS', 18420),
  metric('OUTPUT_TOKENS', 3960),
  metric('COST', 186.4),
];

const revision = (
  source: 'GOLDEN' | 'PRODUCTION',
  suffix: string,
): PushEvaluatorQualityEvidenceRevisionV1 => ({
  source,
  oracleAuthorityModel: source === 'GOLDEN' ? 'AI_OPERATED' : 'HUMAN_INDEPENDENT',
  revisionId: `44444444-4444-4444-8444-4444444444${suffix}`,
  manifestId: `55555555-5555-4555-8555-5555555555${suffix}`,
  populationFingerprint: `population-${source.toLocaleLowerCase()}-${PUSH_EVALUATOR_QUALITY_FIXTURE_VERSION}`,
  samplingFingerprint: `sampling-${source.toLocaleLowerCase()}-${PUSH_EVALUATOR_QUALITY_FIXTURE_VERSION}`,
  labelStatus: 'READY',
  labeledCount: source === 'GOLDEN' ? 240 : 320,
  targetCount: source === 'GOLDEN' ? 240 : 320,
  remainingCount: 0,
  effectiveSampleSize: source === 'GOLDEN' ? 240 : 274.6,
});

const gates = (
  coverage = 0.982,
  decisionCoverage = 0.964,
): PushEvaluatorQualityTechnicalGateV1[] => [
  { code: 'COVERAGE', status: coverage >= 0.95 ? 'PASS' : 'BLOCK', label: 'Coverage', value: coverage, threshold: 0.95, reasonCode: coverage >= 0.95 ? 'COVERAGE_OK' : 'COVERAGE_BELOW_FLOOR' },
  { code: 'DECISION_COVERAGE', status: decisionCoverage >= 0.93 ? 'PASS' : 'BLOCK', label: 'Decision coverage', value: decisionCoverage, threshold: 0.93, reasonCode: decisionCoverage >= 0.93 ? 'DECISION_COVERAGE_OK' : 'DECISION_COVERAGE_BELOW_FLOOR' },
  { code: 'ABSTAIN_RATE', status: coverage - decisionCoverage <= 0.05 ? 'PASS' : 'BLOCK', label: 'Abstain rate', value: coverage - decisionCoverage, threshold: 0.05, reasonCode: 'ABSTAIN_RATE_CHECKED' },
  { code: 'ERROR_RATE', status: 'PASS', label: 'Execution errors', value: 0.008, threshold: 0.02, reasonCode: 'ERROR_RATE_OK' },
];

const slice = (
  source: 'GOLDEN' | 'PRODUCTION',
  baselineF1: number,
  candidateF1: number,
  coverage = 0.982,
  decisionCoverage = 0.964,
): PushEvaluatorQualityComparisonSliceV1 => ({
  source,
  revision: revision(source, source === 'GOLDEN' ? '01' : '02'),
  baselineMetrics: metrics(baselineF1, 0.985, 0.968),
  candidateMetrics: metrics(candidateF1, coverage, decisionCoverage),
  deltas: [
    {
      code: 'F1',
      status: 'DEFINED',
      value: candidateF1 - baselineF1,
      lowerBound: candidateF1 - baselineF1 - 0.026,
      upperBound: candidateF1 - baselineF1 + 0.025,
      adjustedPValue: 0.18,
      reasonCode: 'PAIRED_BOOTSTRAP',
    },
    {
      code: 'FALSE_POSITIVE_RATE',
      status: 'DEFINED',
      value: -0.004,
      lowerBound: -0.015,
      upperBound: 0.007,
      adjustedPValue: 0.41,
      reasonCode: 'MCNEMAR_EXACT',
    },
  ],
  technicalGates: gates(coverage, decisionCoverage),
  comparable: true,
});

const baseComparison = (): PushEvaluatorQualityComparisonV1 => ({
  readModelVersion: 17,
  asOf: NOW,
  evaluatorCode: PUSH_EVALUATOR_QUALITY_FIXTURE_EVALUATOR_CODE,
  evaluatorName: 'Длина заголовка',
  summary: {
    comparisonId: PUSH_EVALUATOR_QUALITY_FIXTURE_COMPARISON_ID,
    type: 'PAIR',
    purpose: 'APPROVAL',
    status: 'READY',
    baseline: BASELINE_VERSION,
    candidate: CANDIDATE_VERSION,
    policyVersionId: '66666666-6666-4666-8666-666666666601',
    recommendation: 'NO_MATERIAL_CHANGE',
    createdAt: '2026-08-30T09:10:00Z',
    contentHash: 'fixture-content-hash-v1',
    projectionPending: false,
    readModelVersion: 17,
  },
  outcomes: {
    totalCount: 84,
    matchedCount: 80,
    excludedCount: 4,
    regressedCount: 5,
    improvedCount: 7,
    unchangedCount: 68,
    missingCount: 3,
    errorCount: 1,
    durationMs: 84_210,
    attributedCost: 0.1845,
    currency: 'USD',
  },
  evidence: [
    slice('GOLDEN', 0.846, 0.854),
    slice('PRODUCTION', 0.812, 0.821),
  ],
  capabilities: capabilities(),
  reasonCodes: ['QUALITY_WITHIN_POLICY', 'TECHNICAL_GATES_PASSED'],
  costStatus: 'EXACT',
  policyVersionId: '66666666-6666-4666-8666-666666666601',
  policyVersion: 3,
  metricSnapshotHash: 'fixture-metric-snapshot-hash-v1',
});

const fullEvidence = (index: number): PushEvaluatorQualityEvidenceItemV1 => ({
  evidenceKind: 'FULL_ORACLE_EVIDENCE',
  itemId: `fixture-row-${String(index).padStart(3, '0')}`,
  source: index % 2 === 0 ? 'GOLDEN' : 'PRODUCTION',
  sourceRunId: index % 2 === 0
    ? 'bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbb101'
    : 'bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbb102',
  sourceRowId: `90000000-0000-4000-8000-${String(index).padStart(12, '0')}`,
  rowEvaluationId: `91000000-0000-4000-8000-${String(index).padStart(12, '0')}`,
  sourceRunHref: `/ai-agent-testing/push-quality/${index % 2 === 0
    ? 'bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbb101'
    : 'bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbb102'}`,
  evidenceHref: `/ai-agent-testing/push-quality/${index % 2 === 0
    ? 'bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbb101'
    : 'bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbb102'}`
    + `/rows/90000000-0000-4000-8000-${String(index).padStart(12, '0')}/next`
    + `/evaluations/91000000-0000-4000-8000-${String(index).padStart(12, '0')}`
    + `?evaluatorCode=${PUSH_EVALUATOR_QUALITY_FIXTURE_EVALUATOR_CODE}#push-row-next-evidence`,
  transition: ['FALSE_POSITIVE', 'FALSE_NEGATIVE', 'REGRESSION', 'IMPROVEMENT'][index % 4] as 'FALSE_POSITIVE' | 'FALSE_NEGATIVE' | 'REGRESSION' | 'IMPROVEMENT',
  classification: index % 2 === 0 ? 'FALSE_POSITIVE' : 'FALSE_NEGATIVE',
  inputPreview: `Синтетическая строка ${index}: предложение для проверки длины заголовка.`,
  expected: index % 3 === 0 ? 'FAIL' : 'PASS',
  baselineOutput: index % 4 === 0 ? 'FAIL' : 'PASS',
  candidateOutput: index % 3 === 0 ? 'FAIL' : 'PASS',
  reason: 'Вымышленное доказательство для проверки структуры интерфейса.',
  weight: index % 2 === 0 ? 1 : 1.18,
});

const baseItems = (count = 12): PushEvaluatorQualityComparisonItemPageV1 => ({
  items: Array.from({ length: count }, (_, index) => fullEvidence(index + 1)),
  nextCursor: count > 50 ? 'fixture-cursor-50' : null,
  hasMore: count > 50,
  totalItems: count,
  capabilities: capabilities(),
});

const basePreflight = (): PushEvaluatorQualityPreflightV1 => ({
  preflightId: '88888888-8888-4888-8888-888888888801',
  eligible: true,
  type: 'PAIR',
  purpose: 'APPROVAL',
  baseline: BASELINE_VERSION,
  candidate: CANDIDATE_VERSION,
  policy: {
    policyVersionId: '66666666-6666-4666-8666-666666666601',
    version: 3,
    label: 'Approval policy v3',
    published: true,
  },
  evidence: [revision('GOLDEN', '01'), revision('PRODUCTION', '02')],
  estimatedRuns: 4,
  estimatedTokens: 44800,
  estimatedCost: 372.8,
  costStatus: 'EXACT',
  reasonCodes: ['PREFLIGHT_ELIGIBLE'],
  expiresAt: '2026-08-30T10:00:00Z',
});

const applyScenario = (
  scenario: PushEvaluatorQualityFixtureScenario,
  comparison: PushEvaluatorQualityComparisonV1,
): PushEvaluatorQualityComparisonV1 => {
  const evidence = comparison.evidence.map(item => ({
    ...item,
    revision: { ...item.revision },
    baselineMetrics: item.baselineMetrics.map(value => ({ ...value })),
    candidateMetrics: item.candidateMetrics.map(value => ({ ...value })),
    deltas: item.deltas.map(value => ({ ...value })),
    technicalGates: item.technicalGates.map(value => ({ ...value })),
  }));
  const next: PushEvaluatorQualityComparisonV1 = {
    ...comparison,
    summary: { ...comparison.summary },
    capabilities: { ...comparison.capabilities },
    evidence,
    reasonCodes: [...comparison.reasonCodes],
  };
  const setRecommendation = (recommendation: PushEvaluatorQualityRecommendationV1) => {
    next.summary.recommendation = recommendation;
  };

  if (scenario === 'initial-baseline') {
    next.summary.type = 'INITIAL_BASELINE';
    next.summary.baseline = null;
    setRecommendation('INITIAL_BASELINE_READY');
    next.evidence.forEach(item => {
      item.baselineMetrics = [];
      item.deltas = [];
    });
    next.reasonCodes = ['NO_APPROVED_BASELINE', 'INITIAL_BASELINE_ELIGIBLE'];
  } else if (scenario === 'incomparable') {
    setRecommendation('INCOMPARABLE');
    next.evidence.forEach(item => {
      item.comparable = false;
      item.comparabilityReasonCode = 'POPULATION_FINGERPRINT_MISMATCH';
    });
    next.reasonCodes = ['POPULATION_FINGERPRINT_MISMATCH'];
  } else if (scenario === 'label-blocked') {
    setRecommendation('LABEL_QUALITY_BLOCKED');
    next.evidence[1].revision.labelStatus = 'BLOCKED';
    next.evidence[1].revision.remainingCount = 94;
    next.reasonCodes = ['DOUBLE_REVIEW_DISAGREEMENT_TOO_HIGH'];
  } else if (scenario === 'technical-blocked') {
    setRecommendation('TECHNICAL_BLOCKED');
    next.evidence = [
      slice('GOLDEN', 0.846, 0.851, 0.88, 0.74),
      slice('PRODUCTION', 0.812, 0.819, 0.89, 0.76),
    ];
    next.reasonCodes = ['COVERAGE_BELOW_FLOOR', 'DECISION_COVERAGE_BELOW_FLOOR'];
  } else if (scenario === 'insufficient') {
    setRecommendation('INSUFFICIENT_EVIDENCE');
    next.evidence.forEach(item => {
      item.revision.labelStatus = 'IN_PROGRESS';
      item.revision.labeledCount = 118;
      item.revision.remainingCount = item.revision.targetCount - 118;
      item.candidateMetrics = item.candidateMetrics.map(value => ({
        ...value,
        status: ['F1', 'ACCURACY', 'PRECISION', 'RECALL'].includes(value.code)
          ? 'INSUFFICIENT_EVIDENCE'
          : value.status,
        reasonCode: ['F1', 'ACCURACY', 'PRECISION', 'RECALL'].includes(value.code)
          ? 'TARGET_SAMPLE_NOT_REACHED'
          : value.reasonCode,
      }));
    });
    next.reasonCodes = ['TARGET_SAMPLE_NOT_REACHED'];
  } else if (scenario === 'regression') {
    setRecommendation('REGRESSION_LIKELY');
    next.evidence = [slice('GOLDEN', 0.862, 0.771), slice('PRODUCTION', 0.831, 0.728)];
    next.reasonCodes = ['F1_REGRESSION_EXCEEDS_MDE'];
  } else if (scenario === 'improvement') {
    setRecommendation('IMPROVEMENT_LIKELY');
    next.evidence = [slice('GOLDEN', 0.804, 0.892), slice('PRODUCTION', 0.782, 0.871)];
    next.reasonCodes = ['F1_IMPROVEMENT_EXCEEDS_MDE'];
  } else if (scenario === 'mixed') {
    setRecommendation('INCONCLUSIVE_OR_MIXED');
    next.evidence = [slice('GOLDEN', 0.846, 0.889), slice('PRODUCTION', 0.812, 0.764)];
    next.reasonCodes = ['SOURCE_EFFECTS_CONFLICT'];
  } else if (scenario === 'cost-partial') {
    next.costStatus = 'PARTIAL';
    next.reasonCodes.push('RATE_CARD_PARTIAL');
  } else if (scenario === 'cost-unconfigured') {
    next.costStatus = 'NOT_CONFIGURED';
    next.evidence.forEach(item => {
      item.candidateMetrics = item.candidateMetrics.map(value => (
        value.code === 'COST'
          ? metric('COST', null, { reasonCode: 'RATE_CARD_NOT_CONFIGURED' })
          : value
      ));
    });
    next.reasonCodes.push('RATE_CARD_NOT_CONFIGURED');
  } else if (scenario === 'stale') {
    next.summary.status = 'STALE';
    next.capabilities.canDecide = false;
    next.capabilities.reasonCodes = ['ACTIVE_BASELINE_CHANGED'];
    next.reasonCodes = ['ACTIVE_BASELINE_CHANGED'];
  } else if (scenario === 'projection-pending') {
    next.summary.humanDecision = {
      verdict: 'APPROVE',
      rationale: 'Fixture verdict committed; projection intentionally delayed.',
      actor: 'fixture-reviewer',
      decidedAt: NOW,
      eventId: '99999999-9999-4999-8999-999999999901',
    };
    next.summary.projectionPending = true;
    next.capabilities.canDecide = false;
    next.reasonCodes = ['DECISION_PROJECTION_PENDING'];
  } else if (scenario === 'in-progress-cancel') {
    next.summary.status = 'EVIDENCE_RUNNING';
    next.summary.recommendation = null;
    next.capabilities.canDecide = false;
    next.reasonCodes = ['EVIDENCE_RUNS_IN_PROGRESS'];
  } else if (scenario === 'failed-retry') {
    next.summary.status = 'FAILED';
    next.capabilities.canDecide = false;
    next.reasonCodes = ['CANDIDATE_PRODUCTION_SLOT_FAILED'];
  }
  return next;
};

const annotationAssignment = (
  scenario: PushEvaluatorQualityFixtureScenario,
): PushQualityAnnotationAssignmentV1 => {
  const mode = scenario === 'reviewer-b'
    ? 'REVIEWER_B'
    : scenario === 'adjudicator' || scenario === 'disagreement'
      ? 'ADJUDICATOR'
      : 'REVIEWER_A';
  return {
    batchId: PUSH_EVALUATOR_QUALITY_FIXTURE_BATCH_ID,
    mode,
    progress: mode === 'ADJUDICATOR' ? 6 : 18,
    total: mode === 'ADJUDICATOR' ? 11 : 40,
    blind: mode !== 'ADJUDICATOR',
    leaseToken: 'fixture-lease-token-000000000000000000000001',
    assignmentRevision: 1,
    leaseExpiresAt: '2026-08-30T12:15:00Z',
    units: Array.from({ length: 4 }, (_, index) => ({
      annotationUnitId: `aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaa0${index + 1}`,
      inputPreview: `Синтетическая строка разметки ${index + 1}.`,
      rubric: 'Определите, нарушает ли строка правило проверки.',
      state: mode === 'ADJUDICATOR' ? 'DISAGREEMENT' : 'ASSIGNED',
      primaryVotes: mode === 'ADJUDICATOR' ? [
        {
          role: 'REVIEWER_A',
          label: 'PASS',
          rationale: 'В тексте отсутствует наблюдаемое нарушение критерия.',
          submittedAt: '2026-08-30T11:42:00Z',
        },
        {
          role: 'REVIEWER_B',
          label: 'FAIL',
          rationale: 'Формулировка содержит наблюдаемый признак нарушения критерия.',
          submittedAt: '2026-08-30T11:47:00Z',
        },
      ] : [],
    })),
  };
};

export interface PushEvaluatorQualityFixtureBundle {
  matrix: PushEvaluatorQualityMatrixV1;
  evaluator: PushEvaluatorQualityDetailV1;
  comparison: PushEvaluatorQualityComparisonV1;
  items: PushEvaluatorQualityComparisonItemPageV1;
  preflight: PushEvaluatorQualityPreflightV1;
  annotationBatches: PushQualityAnnotationBatchPageV1;
  assignment: PushQualityAnnotationAssignmentV1;
}

export const buildPushEvaluatorQualityFixtureBundle = (
  scenario: PushEvaluatorQualityFixtureScenario = 'normal-pair',
): PushEvaluatorQualityFixtureBundle => {
  const comparison = applyScenario(scenario, baseComparison());
  const comparisonSummary = comparison.summary;
  const columns = [
    { operationalRunId: 'bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbb01', label: 'Аудит 26 авг', startedAt: '2026-08-26T08:00:00Z', status: 'COMPLETED' },
    { operationalRunId: 'bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbb02', label: 'Аудит 28 авг', startedAt: '2026-08-28T08:00:00Z', status: 'COMPLETED' },
    { operationalRunId: 'bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbb03', label: 'Аудит 30 авг', startedAt: '2026-08-30T08:00:00Z', status: 'COMPLETED' },
  ];
  const rows = scenario === 'empty' ? [] : [
    {
      evaluatorCode: PUSH_EVALUATOR_QUALITY_FIXTURE_EVALUATOR_CODE,
      evaluatorName: 'Длина заголовка',
      familyCode: 'FORMAT',
      sortRank: 1,
      fleetRank: 1,
      fdrAdjustedPValue: 0.18,
      latestComparisonId: comparisonSummary.comparisonId,
      latestRecommendation: comparisonSummary.recommendation,
      latestHumanVerdict: comparisonSummary.humanDecision?.verdict ?? null,
      cells: columns.map((column, index) => ({
        operationalRunId: column.operationalRunId,
        state: index === 1 && scenario === 'incomparable' ? 'INCOMPARABLE' as const : 'VALUE' as const,
        value: index === 1 && scenario === 'incomparable' ? null : 86.4 - index * 2.7,
        delta: index === 0 ? null : -2.7,
        comparable: !(index === 1 && scenario === 'incomparable'),
        technicalState: scenario === 'technical-blocked' && index === 2 ? 'BLOCKED' as const : 'HEALTHY' as const,
        blocker: scenario === 'technical-blocked' && index === 2,
        reasonCode: scenario === 'technical-blocked' && index === 2 ? 'COVERAGE_BELOW_FLOOR' : null,
        evaluatorVersionId: CANDIDATE_VERSION.versionId,
        evaluatorVersion: CANDIDATE_VERSION.version,
      })),
    },
    {
      evaluatorCode: 'TOV_DESCRIPTION_LENGTH',
      evaluatorName: 'Длина описания',
      familyCode: 'FORMAT',
      sortRank: 2,
      fleetRank: 2,
      fdrAdjustedPValue: null,
      latestComparisonId: null,
      latestRecommendation: null,
      latestHumanVerdict: null,
      cells: columns.map((column, index) => ({
        operationalRunId: column.operationalRunId,
        state: 'VALUE' as const,
        value: 91.2 + index * 0.4,
        delta: index === 0 ? null : 0.4,
        comparable: true,
        technicalState: 'HEALTHY' as const,
        blocker: false,
        reasonCode: null,
        evaluatorVersionId: CANDIDATE_VERSION.versionId,
        evaluatorVersion: CANDIDATE_VERSION.version,
      })),
    },
  ];
  const matrixRows = scenario === 'large-matrix'
    ? Array.from({ length: 125 }, (_, index) => {
      if (index === 0) return rows[0];
      const template = rows[1];
      return {
        ...template,
        evaluatorCode: `TOV_FORMAT_${String(index + 1).padStart(3, '0')}`,
        evaluatorName: `Форматная проверка ${index + 1}`,
        sortRank: index + 1,
        fleetRank: index + 1,
        cells: template.cells.map(cell => ({ ...cell })),
      };
    })
    : rows;
  const matrix: PushEvaluatorQualityMatrixV1 = {
    snapshotToken: `fixture-snapshot-${PUSH_EVALUATOR_QUALITY_FIXTURE_VERSION}`,
    expiresAt: '2026-08-30T10:30:00Z',
    etag: `\"${PUSH_EVALUATOR_QUALITY_FIXTURE_VERSION}\"`,
    asOf: NOW,
    readModelVersion: 17,
    cohortHash: 'fixture-cohort-format-all',
    columns,
    rows: matrixRows,
    nextCursor: matrixRows.length > 100 ? 'fixture-matrix-cursor-100' : null,
    hasMore: matrixRows.length > 100,
    totalRows: matrixRows.length,
    capabilities: comparison.capabilities,
  };
  const evaluator: PushEvaluatorQualityDetailV1 = {
    readModelVersion: 17,
    asOf: NOW,
    evaluatorCode: PUSH_EVALUATOR_QUALITY_FIXTURE_EVALUATOR_CODE,
    evaluatorName: 'Длина заголовка',
    familyCode: 'FORMAT',
    currentVersion: CANDIDATE_VERSION,
    approvedVersion: scenario === 'initial-baseline' ? null : BASELINE_VERSION,
    goldenVersion: BASELINE_VERSION,
    timeline: [
      ...columns.map((column, index) => ({
        pointKind: 'OPERATIONAL' as const,
        occurredAt: column.startedAt,
        operationalRunId: column.operationalRunId,
        score: 0.864 - index * 0.027,
        coverage: scenario === 'technical-blocked' && index === 2 ? 0.89 : 0.98,
        technicalState: scenario === 'technical-blocked' && index === 2 ? 'BLOCKED' as const : 'HEALTHY' as const,
        comparable: !(scenario === 'incomparable' && index === 1),
        comparabilitySegmentId: index === 0
          ? 'fixture-segment-v21'
          : 'fixture-segment-v22',
        reasonCode: scenario === 'technical-blocked' && index === 2 ? 'COVERAGE_BELOW_FLOOR' : null,
        evaluatorVersionId: index === 0
          ? BASELINE_VERSION.versionId
          : CANDIDATE_VERSION.versionId,
      })),
      {
        pointKind: 'TRUTH_BASED_QUALITY' as const,
        occurredAt: comparisonSummary.createdAt,
        comparisonId: comparisonSummary.comparisonId,
        recommendation: comparisonSummary.recommendation ?? 'INCONCLUSIVE_OR_MIXED',
        metrics: comparison.evidence[0].candidateMetrics,
        sourceRevisions: comparison.evidence.map(item => item.revision),
        comparable: comparisonSummary.recommendation !== 'INCOMPARABLE',
        comparabilitySegmentId: 'fixture-segment-v22',
        humanDecision: comparisonSummary.humanDecision ?? null,
      },
    ],
    comparisons: scenario === 'empty' ? [] : [comparisonSummary],
    baselineOptions: [
      ...(scenario === 'initial-baseline' ? [] : [{
        mode: 'PREVIOUS_APPROVED' as const,
        selectorId: BASELINE_VERSION.versionId,
        version: BASELINE_VERSION,
        label: 'Предыдущая одобренная',
        comparable: true,
        approvalEligible: true,
        replayRequired: false,
        reasonCode: null,
      }]),
      {
        mode: 'GOLDEN_VERSION' as const,
        selectorId: BASELINE_VERSION.versionId,
        version: BASELINE_VERSION,
        label: 'Закреплённая golden-версия',
        comparable: true,
        approvalEligible: true,
        replayRequired: false,
        reasonCode: null,
      },
      {
        mode: 'MANUAL_RUN' as const,
        selectorId: `OPERATIONAL_RUN:${columns[1].operationalRunId}`,
        version: BASELINE_VERSION,
        label: 'Прогон 28 авг',
        comparable: true,
        approvalEligible: false,
        replayRequired: true,
        reasonCode: 'MANUAL_RUN_REPLAY_REQUIRED_ON_SHARED_REVISIONS',
      },
      {
        mode: 'SAVED_VERSION' as const,
        selectorId: BASELINE_VERSION.versionId,
        version: BASELINE_VERSION,
        label: `Сохранённая v${BASELINE_VERSION.version}`,
        comparable: true,
        approvalEligible: false,
        replayRequired: true,
        reasonCode: 'SAVED_VERSION_REPLAY_REQUIRED_ON_SHARED_REVISIONS',
      },
      {
        mode: 'NONE' as const,
        selectorId: 'NONE',
        version: null,
        label: 'Создать первый baseline',
        comparable: true,
        approvalEligible: true,
        replayRequired: false,
        reasonCode: null,
      },
    ],
    candidateOptions: [CANDIDATE_VERSION],
    policyOptions: [{
      policyVersionId: '66666666-6666-4666-8666-666666666601',
      version: 3,
      label: 'Approval policy v3',
      published: true,
    }],
    capabilities: comparison.capabilities,
  };
  const preflight = basePreflight();
  if (scenario === 'initial-baseline') {
    preflight.type = 'INITIAL_BASELINE';
    preflight.baseline = null;
    preflight.estimatedRuns = 2;
  }
  if (['incomparable', 'label-blocked', 'technical-blocked'].includes(scenario)) {
    preflight.eligible = false;
    preflight.reasonCodes = [...comparison.reasonCodes];
  }
  return {
    matrix,
    evaluator,
    comparison,
    items: baseItems(scenario === 'large-evidence' ? 120 : 12),
    preflight,
    annotationBatches: {
      items: [{
        batchId: PUSH_EVALUATOR_QUALITY_FIXTURE_BATCH_ID,
        pilotSnapshotId: PUSH_EVALUATOR_QUALITY_FIXTURE_PILOT_ID,
        evaluatorCode: PUSH_EVALUATOR_QUALITY_FIXTURE_EVALUATOR_CODE,
        source: 'PRODUCTION',
        status: ['adjudicator', 'disagreement'].includes(scenario) ? 'ADJUDICATING' : 'LABELING',
        targetCount: 320,
        completedCount: 226,
        disagreementCount: 11,
        createdAt: '2026-08-29T12:00:00Z',
      }],
      nextCursor: null,
      hasMore: false,
    },
    assignment: annotationAssignment(scenario),
  };
};
