import { describe, expect, it } from 'vitest';
import type {
  PushProblemAssociationPair,
  PushProblemAssociationsResponse,
} from './pushQualityApiContract.generated';
import {
  formatPushProblemAssociationMetric,
  parsePushProblemAssociationUrlState,
  pushProblemAssociationPairKey,
  validatePushProblemAssociations,
  writePushProblemAssociationUrlState,
} from './pushProblemAssociationsModel';

const pair = (overrides: Partial<PushProblemAssociationPair> = {}):
PushProblemAssociationPair => ({
  leftOrdinal: 0,
  rightOrdinal: 1,
  eligibleRows: 10,
  leftProblemRows: 5,
  rightProblemRows: 4,
  coAffectedRows: 2,
  unionProblemRows: 7,
  coProblemRate: 0.2,
  jaccard: 2 / 7,
  lift: 1,
  supportRuns: 2,
  latestOccurrenceAt: '2026-08-29T09:00:00Z',
  lowSupport: false,
  ...overrides,
});

const response = (): PushProblemAssociationsResponse => ({
  contractVersion: 'push-evaluator-problem-associations-v1',
  projectId: '92a32e7d-7dee-4da3-8607-db7f4279a28a',
  snapshot: {
    token: 'a'.repeat(64),
    generatedAt: '2026-08-29T09:00:00Z',
    dataWatermark: '2026-08-29T08:59:00Z',
    expiresAt: '2026-08-29T09:15:00Z',
  },
  selection: {
    from: '2026-06-01T00:00:00Z',
    to: '2026-08-29T09:00:00Z',
    segmentId: 'segment-a',
    profileId: null,
    source: null,
    runTypes: ['INITIAL', 'FULL_RESCORE'],
    rowVerdicts: [],
    minimumSupportRows: 10,
    minimumSupportRuns: 3,
    includeLowSupport: true,
  },
  population: {
    foundRuns: 2,
    includedRuns: 2,
    excludedRuns: 0,
    rowObservations: 10,
    observedResults: 20,
    eligibleResults: 20,
    expectedResults: 20,
    evaluatorCount: 2,
  },
  comparability: {
    status: 'COMPARABLE',
    segmentId: 'segment-a',
    configurationFingerprint: 'b'.repeat(64),
    excludedRunReasonCounts: {},
  },
  problemPolicy: {
    version: 'push-evaluator-problem-signal-v1',
    mode: 'LOW_SCORE_OR_FINDING',
    scoreBelow: 95,
    thresholdSource: 'ANALYTICS_POLICY',
    rowVerdictUsage: 'FILTER_ONLY',
    unscoredTreatment: 'EXCLUDED',
  },
  scales: {
    jaccard: { type: 'FIXED', boundaries: [0, 0.15, 0.3, 0.5, 0.75, 1] },
    count: { type: 'POPULATION_STEPS', boundaries: [0, 10, 20] },
    lift: { type: 'FIXED_AROUND_ONE', boundaries: [0, 0.75, 1.25, 2.5] },
  },
  supportRules: {
    rows: { minimum: 1, maximum: 100000, defaultValue: 10 },
    runs: { minimum: 1, maximum: 10000, defaultValue: 3 },
  },
  evaluators: [0, 1].map(ordinal => ({
    ordinal,
    evaluatorCode: `E${ordinal}`,
    evaluatorName: `Проверка ${ordinal}`,
    evaluatorDescription: null,
    evaluatorVersion: 1,
    evaluatorFingerprint: `fingerprint-${ordinal}`,
    familyCode: 'STYLE',
    scoreGroupId: 'QUALITY',
    uiMacroGroupCode: 'LANGUAGE_STYLE',
    eligibleRows: 10,
    problemRows: ordinal === 0 ? 5 : 4,
    problemPrevalence: ordinal === 0 ? 0.5 : 0.4,
  })),
  pairs: [pair()],
  rankedPairs: [{ leftOrdinal: 0, rightOrdinal: 1, rank: 1 }],
  clusters: { available: false, algorithm: null, version: null, items: [] },
  facets: { segments: [], profiles: [], sources: [], runTypes: [] },
  capabilities: { clusters: false, aggregateExport: false },
});

describe('push problem associations model', () => {
  it('uses one canonical key for mirrored cells', () => {
    expect(pushProblemAssociationPairKey(1, 0)).toBe('0:1');
    expect(pushProblemAssociationPairKey(0, 1)).toBe('0:1');
  });

  it('rejects inconsistent server formulas instead of displaying them', () => {
    const invalid = response();
    invalid.pairs = [pair({ jaccard: 0.9 })];
    expect(() => validatePushProblemAssociations(invalid)).toThrow(
      /несогласованную пару/,
    );
  });

  it('keeps undefined metric distinct from zero', () => {
    expect(formatPushProblemAssociationMetric(pair({ lift: null }), 'lift'))
      .toBe('—');
    expect(formatPushProblemAssociationMetric(pair({ coAffectedRows: 0 }), 'count'))
      .toBe('0');
  });

  it('round-trips committed filters and local view state through URL', () => {
    const parsed = parsePushProblemAssociationUrlState(
      '?windowDays=30&metric=lift&grouping=score&view=table'
      + '&lowSupport=hide&minimumSupportRows=12&minimumSupportRuns=4'
      + '&leftEvaluator=E1&rightEvaluator=E2&detailTab=result',
    );
    const written = writePushProblemAssociationUrlState('', parsed, 'project-1');
    const restored = parsePushProblemAssociationUrlState(`?${written}`);
    expect(restored.metric).toBe('lift');
    expect(restored.grouping).toBe('score');
    expect(restored.view).toBe('table');
    expect(restored.lowSupport).toBe('hide');
    expect(restored.filters.minimumSupportRows).toBe(12);
    expect(restored.leftEvaluator).toBe('E1');
    expect(restored.detailTab).toBe('result');
  });
});
