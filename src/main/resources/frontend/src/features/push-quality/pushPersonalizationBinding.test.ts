import { describe, expect, it } from 'vitest';
import {
  emptyPushPersonalizationBinding,
  pushPersonalizationBindingReducer,
  type PushPersonalizationBindingState,
} from './pushPersonalizationBinding';
import type { PushPersonalizationDecision } from './types';

const projectA = '10000000-0000-0000-0000-000000000001';
const projectB = '10000000-0000-0000-0000-000000000002';
const contextA = '20000000-0000-0000-0000-000000000001';
const experimentA = '30000000-0000-0000-0000-000000000001';

const decision = {
  id: '40000000-0000-0000-0000-000000000001',
  projectId: projectA,
  contextSnapshotId: contextA,
  experimentId: experimentA,
} as PushPersonalizationDecision;

const populated = (): PushPersonalizationBindingState => ({
  ...emptyPushPersonalizationBinding(projectA),
  contextId: contextA,
  experimentId: experimentA,
  decision,
  sendEventId: '50000000-0000-0000-0000-000000000001',
  outcomeRecorded: true,
  offlineReport: {
    experimentId: experimentA,
  } as PushPersonalizationBindingState['offlineReport'],
});

describe('pushPersonalizationBindingReducer', () => {
  it('atomically clears every downstream identity on A to B switch', () => {
    expect(pushPersonalizationBindingReducer(populated(), {
      type: 'PROJECT_CHANGED',
      projectId: projectB,
    })).toEqual(emptyPushPersonalizationBinding(projectB));
  });

  it('keeps an empty project empty and ignores late A reconciliation', () => {
    const switched = pushPersonalizationBindingReducer(populated(), {
      type: 'PROJECT_CHANGED',
      projectId: projectB,
    });
    const emptyB = pushPersonalizationBindingReducer(switched, {
      type: 'CONTEXTS_RECONCILED',
      projectId: projectB,
      contextIds: [],
    });
    expect(pushPersonalizationBindingReducer(emptyB, {
      type: 'EXPERIMENTS_RECONCILED',
      projectId: projectA,
      experimentIds: [experimentA],
    })).toEqual(emptyPushPersonalizationBinding(projectB));
  });

  it('rejects a late decision from the previous project', () => {
    const switched = emptyPushPersonalizationBinding(projectB);
    expect(pushPersonalizationBindingReducer(switched, {
      type: 'DECISION_RECEIVED',
      projectId: projectA,
      contextId: contextA,
      experimentId: experimentA,
      decision,
    })).toBe(switched);
  });

  it('clears decision/send/outcome after context or experiment publish', () => {
    const nextContext = pushPersonalizationBindingReducer(populated(), {
      type: 'CONTEXT_PUBLISHED',
      projectId: projectA,
      contextId: 'context-new',
    });
    expect(nextContext).toMatchObject({
      contextId: 'context-new',
      decision: null,
      sendEventId: null,
      outcomeRecorded: false,
    });

    const nextExperiment = pushPersonalizationBindingReducer(populated(), {
      type: 'EXPERIMENT_PUBLISHED',
      projectId: projectA,
      experimentId: 'experiment-new',
    });
    expect(nextExperiment).toMatchObject({
      experimentId: 'experiment-new',
      decision: null,
      sendEventId: null,
      outcomeRecorded: false,
      offlineReport: null,
    });
  });
});
