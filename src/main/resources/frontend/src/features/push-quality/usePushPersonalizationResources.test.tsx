import { renderHook, waitFor } from '@testing-library/react';
import React from 'react';
import { beforeEach, describe, expect, it, vi } from 'vitest';
import * as pushApi from './api';
import {
  createPushQualityTestClient,
  PushQualityTestProviders,
} from './pushQualityTestHarness';
import { usePushPersonalizationResources } from './usePushPersonalizationResources';

vi.mock('./api', () => ({
  getPushBanditReadiness: vi.fn(),
  getPushIncrementalLift: vi.fn(),
  getPushPersonalizationExperiment: vi.fn(),
  getPushPersonalizationShuffleTest: vi.fn(),
  listPushEvaluationProjects: vi.fn(),
  listPushPersonalizationActions: vi.fn(),
  listPushPersonalizationExperiments: vi.fn(),
  listPushUserContexts: vi.fn(),
}));

const projectId = '10000000-0000-0000-0000-000000000001';
const experimentId = '40000000-0000-0000-0000-000000000001';

beforeEach(() => {
  vi.clearAllMocks();
  vi.mocked(pushApi.listPushEvaluationProjects).mockResolvedValue([]);
  vi.mocked(pushApi.listPushUserContexts).mockResolvedValue([]);
  vi.mocked(pushApi.listPushPersonalizationActions).mockResolvedValue([]);
  vi.mocked(pushApi.listPushPersonalizationExperiments).mockResolvedValue([{
    id: experimentId,
    version: 1,
    experimentCode: 'EXP',
    name: 'Experiment',
    primaryOutcome: 'CONVERSION',
    startsAt: '2026-01-01T00:00:00Z',
    endsAt: '2099-01-01T00:00:00Z',
    payloadHash: 'a'.repeat(64),
    createdAt: '2026-01-01T00:00:00Z',
  }]);
  vi.mocked(pushApi.getPushPersonalizationExperiment).mockRejectedValue(
    new Error('details not needed'),
  );
  vi.mocked(pushApi.getPushPersonalizationShuffleTest).mockResolvedValue({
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
  });
  vi.mocked(pushApi.getPushBanditReadiness).mockResolvedValue({
    status: 'READY',
    experimentId,
    decisionCount: 10_000,
    minimumActionDecisionCount: 1_000,
    outcomeCoverage: 0.9,
    minimumLoggedPropensity: 0.1,
    effectiveSampleSize: 900,
    blockerCodes: [],
    evaluatedAt: '2026-08-02T00:00:00Z',
  });
  vi.mocked(pushApi.getPushIncrementalLift).mockResolvedValue({
    version: 'lift-v1',
    status: 'READY',
    experimentId,
    outcomeType: 'CONVERSION',
    controlArmCode: 'HOLDOUT',
    arms: [],
    reasonCodes: [],
    generatedAt: '2026-08-02T00:00:00Z',
  });
});

describe('usePushPersonalizationResources', () => {
  it('does not issue identity-bound requests before scope is selected', async () => {
    const client = createPushQualityTestClient();
    const wrapper: React.FC<{ children: React.ReactNode }> = ({ children }) => (
      <PushQualityTestProviders client={client}>
        {children}
      </PushQualityTestProviders>
    );
    const { rerender } = renderHook(
      ({ project, experiment }) => usePushPersonalizationResources(
        project,
        experiment,
      ),
      { initialProps: { project: '', experiment: '' }, wrapper },
    );

    await waitFor(() => expect(
      pushApi.listPushEvaluationProjects,
    ).toHaveBeenCalledTimes(1));
    expect(pushApi.listPushPersonalizationExperiments).not.toHaveBeenCalled();
    expect(pushApi.getPushBanditReadiness).not.toHaveBeenCalled();

    rerender({ project: projectId, experiment: experimentId });
    await waitFor(() => expect(
      pushApi.listPushPersonalizationExperiments,
    ).toHaveBeenCalledWith(projectId));
    await waitFor(() => expect(
      pushApi.getPushPersonalizationShuffleTest,
    ).toHaveBeenCalledWith(projectId, experimentId));
  });

  it('keeps success and rejected diagnostic resources independent', async () => {
    vi.mocked(pushApi.getPushBanditReadiness).mockRejectedValue(
      new Error('readiness unavailable'),
    );
    vi.mocked(pushApi.getPushIncrementalLift).mockRejectedValue(
      new Error('lift unavailable'),
    );
    const client = createPushQualityTestClient();
    const wrapper: React.FC<{ children: React.ReactNode }> = ({ children }) => (
      <PushQualityTestProviders client={client}>
        {children}
      </PushQualityTestProviders>
    );
    const { result } = renderHook(
      () => usePushPersonalizationResources(projectId, experimentId),
      { wrapper },
    );

    await waitFor(() => expect(result.current.readiness.isError).toBe(true));
    await waitFor(() => expect(result.current.lift.isError).toBe(true));
    await waitFor(() => expect(result.current.shuffle.data?.sampleSize)
      .toBe(42));
    expect(result.current.readiness.data).toBeUndefined();
    expect(result.current.lift.data).toBeUndefined();
  });
});
