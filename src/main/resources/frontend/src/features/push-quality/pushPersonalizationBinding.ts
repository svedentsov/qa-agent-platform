import type {
  PushOfflinePolicyEvaluationReport,
  PushPersonalizationDecision,
} from './types';

export type PushPersonalizationBindingState = {
  projectId: string;
  contextId: string;
  experimentId: string;
  decision: PushPersonalizationDecision | null;
  sendEventId: string | null;
  outcomeRecorded: boolean;
  offlineReport: PushOfflinePolicyEvaluationReport | null;
};

export type PushPersonalizationBindingAction =
  | { type: 'PROJECT_CHANGED'; projectId: string }
  | { type: 'CONTEXT_SELECTED'; contextId: string }
  | { type: 'EXPERIMENT_SELECTED'; experimentId: string }
  | {
    type: 'CONTEXTS_RECONCILED';
    projectId: string;
    contextIds: readonly string[];
  }
  | {
    type: 'EXPERIMENTS_RECONCILED';
    projectId: string;
    experimentIds: readonly string[];
  }
  | {
    type: 'CONTEXT_PUBLISHED';
    projectId: string;
    contextId: string;
  }
  | {
    type: 'EXPERIMENT_PUBLISHED';
    projectId: string;
    experimentId: string;
  }
  | {
    type: 'DECISION_RECEIVED';
    projectId: string;
    contextId: string;
    experimentId: string;
    decision: PushPersonalizationDecision;
  }
  | {
    type: 'SEND_RECORDED';
    projectId: string;
    decisionId: string;
    sendEventId: string;
  }
  | {
    type: 'OUTCOME_RECORDED';
    projectId: string;
    decisionId: string;
  }
  | {
    type: 'OFFLINE_RECORDED';
    projectId: string;
    experimentId: string;
    report: PushOfflinePolicyEvaluationReport;
  };

export const emptyPushPersonalizationBinding = (
  projectId = '',
): PushPersonalizationBindingState => ({
  projectId,
  contextId: '',
  experimentId: '',
  decision: null,
  sendEventId: null,
  outcomeRecorded: false,
  offlineReport: null,
});

const withoutDecision = (
  state: PushPersonalizationBindingState,
): PushPersonalizationBindingState => ({
  ...state,
  decision: null,
  sendEventId: null,
  outcomeRecorded: false,
});

const firstOrCurrent = (
  current: string,
  identifiers: readonly string[],
): string => identifiers.includes(current) ? current : identifiers[0] ?? '';

export const pushPersonalizationBindingReducer = (
  state: PushPersonalizationBindingState,
  action: PushPersonalizationBindingAction,
): PushPersonalizationBindingState => {
  switch (action.type) {
    case 'PROJECT_CHANGED':
      return action.projectId === state.projectId
        ? state
        : emptyPushPersonalizationBinding(action.projectId);
    case 'CONTEXT_SELECTED':
      return action.contextId === state.contextId
        ? state
        : withoutDecision({ ...state, contextId: action.contextId });
    case 'EXPERIMENT_SELECTED':
      return action.experimentId === state.experimentId
        ? state
        : {
          ...withoutDecision({
            ...state,
            experimentId: action.experimentId,
          }),
          offlineReport: null,
        };
    case 'CONTEXTS_RECONCILED': {
      if (action.projectId !== state.projectId) return state;
      const contextId = firstOrCurrent(state.contextId, action.contextIds);
      return contextId === state.contextId
        ? state
        : withoutDecision({ ...state, contextId });
    }
    case 'EXPERIMENTS_RECONCILED': {
      if (action.projectId !== state.projectId) return state;
      const experimentId = firstOrCurrent(
        state.experimentId,
        action.experimentIds,
      );
      return experimentId === state.experimentId
        ? state
        : {
          ...withoutDecision({ ...state, experimentId }),
          offlineReport: null,
        };
    }
    case 'CONTEXT_PUBLISHED':
      return action.projectId === state.projectId
        ? withoutDecision({ ...state, contextId: action.contextId })
        : state;
    case 'EXPERIMENT_PUBLISHED':
      return action.projectId === state.projectId
        ? {
          ...withoutDecision({
            ...state,
            experimentId: action.experimentId,
          }),
          offlineReport: null,
        }
        : state;
    case 'DECISION_RECEIVED':
      if (action.projectId !== state.projectId
        || action.contextId !== state.contextId
        || action.experimentId !== state.experimentId
        || action.decision.projectId !== state.projectId
        || action.decision.contextSnapshotId !== state.contextId
        || action.decision.experimentId !== state.experimentId) {
        return state;
      }
      return {
        ...state,
        decision: action.decision,
        sendEventId: null,
        outcomeRecorded: false,
      };
    case 'SEND_RECORDED':
      return action.projectId === state.projectId
        && action.decisionId === state.decision?.id
        ? { ...state, sendEventId: action.sendEventId }
        : state;
    case 'OUTCOME_RECORDED':
      return action.projectId === state.projectId
        && action.decisionId === state.decision?.id
        ? { ...state, outcomeRecorded: true }
        : state;
    case 'OFFLINE_RECORDED':
      return action.projectId === state.projectId
        && action.experimentId === state.experimentId
        && action.report.experimentId === state.experimentId
        ? { ...state, offlineReport: action.report }
        : state;
  }
};
