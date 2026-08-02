import { describe, expect, it } from 'vitest';
import {
  banditReadinessViewModel,
  incrementalLiftViewModel,
  shuffleTestViewModel,
} from './pushPersonalizationDiagnosticsViewModel';

describe('push personalization diagnostics view models', () => {
  it('formats only values present in successful readiness data', () => {
    expect(banditReadinessViewModel({
      status: 'READY',
      experimentId: 'exp',
      decisionCount: 10_000,
      minimumActionDecisionCount: 1_000,
      outcomeCoverage: 0.9,
      minimumLoggedPropensity: 0.1,
      effectiveSampleSize: 900,
      blockerCodes: [],
      evaluatedAt: '2026-08-02T00:00:00Z',
    })).toMatchObject({
      detail: 'Блокирующих причин нет',
      title: 'Готовность контекстного бандита',
    });
  });

  it('formats sample and control values without inventing fallbacks', () => {
    expect(shuffleTestViewModel({
      version: 'shuffle-v1',
      status: 'PASS',
      sampleSize: 42,
      permutations: 1_000,
      observedMean: 1,
      shuffledMean: 1,
      meanDifference: 0,
      pValue: 0.5,
      reasonCodes: [],
      generatedAt: '2026-08-02T00:00:00Z',
    }).detail).toContain('42');
    expect(incrementalLiftViewModel({
      version: 'lift-v1',
      status: 'READY',
      experimentId: 'exp',
      outcomeType: 'CONVERSION',
      controlArmCode: 'HOLDOUT',
      arms: [],
      reasonCodes: [],
      generatedAt: '2026-08-02T00:00:00Z',
    }).detail).toContain('HOLDOUT');
  });
});
