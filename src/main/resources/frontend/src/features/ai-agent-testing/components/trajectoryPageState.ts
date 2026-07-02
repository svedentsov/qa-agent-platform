import type {
  AgentRuntimeReplayEvaluation,
  AgentRuntimeTrajectory,
} from '../../../types';
import {
  agentRuntimeEvidenceStatusLabel,
  agentRuntimeEvidenceReasonLabel,
  agentRuntimeFixtureTypeLabel,
  agentRuntimeInteractionModeLabel,
  agentRuntimeReplayCheckLabel,
  agentRuntimeTrajectoryStatusLabel,
} from './runtimeDisplayLabels';

export const TRAJECTORIES_QUERY_KEY = ['agent-runtime', 'trajectories'] as const;

export type ArtifactTab = 'trace' | 'replay' | 'eval' | 'result';

type TrajectoryRelationKind = 'parent' | 'child';

export interface TrajectoryRelation {
  key: string;
  kind: TrajectoryRelationKind;
  executionId: string;
  target?: string | null;
  event?: string | null;
  trajectory?: AgentRuntimeTrajectory;
}

export const compactId = (value?: string | null) => {
  if (!value) return '-';
  return value.length > 16 ? `${value.slice(0, 8)}...${value.slice(-4)}` : value;
};

export const formatTime = (value?: string | null) => {
  if (!value) return '-';
  const date = new Date(value);
  if (Number.isNaN(date.getTime())) return '-';
  return new Intl.DateTimeFormat('ru-RU', {
    hour: '2-digit',
    minute: '2-digit',
    second: '2-digit',
  }).format(date);
};

export const statusLabel = (status?: string | null) => {
  return agentRuntimeTrajectoryStatusLabel(status);
};

export const interactionModeLabel = (mode?: string | null) => {
  return agentRuntimeInteractionModeLabel(mode);
};

export const safeJson = (value: unknown) => {
  try {
    return JSON.stringify(localizedArtifactValue(value ?? {}), null, 2);
  } catch {
    return String(value ?? '-');
  }
};

const isRecord = (value: unknown): value is Record<string, unknown> =>
  Boolean(value) && typeof value === 'object' && !Array.isArray(value);

const stringValue = (value: unknown) => {
  if (typeof value === 'string' && value.trim()) return value.trim();
  return null;
};

const recordValue = (value: unknown): Record<string, unknown> =>
  isRecord(value) ? value : {};

export interface EvidenceView {
  status: string;
  staleReason: string;
  referenceSetHash: string;
}

export const evidenceStatusLabel = (status?: string | null) => {
  return agentRuntimeEvidenceStatusLabel(status);
};

export const evidenceReasonLabel = (reason?: string | null) => {
  return agentRuntimeEvidenceReasonLabel(reason);
};

export const replayCheckLabel = (value?: string | null) => {
  return agentRuntimeReplayCheckLabel(value);
};

const localizedStringValue = (value: string) => {
  const status = agentRuntimeTrajectoryStatusLabel(value);
  if (status !== value && status !== '-') return status;
  const evidenceStatus = agentRuntimeEvidenceStatusLabel(value);
  if (evidenceStatus !== value && evidenceStatus !== 'Нет данных') return evidenceStatus;
  const reason = agentRuntimeEvidenceReasonLabel(value);
  if (reason !== value && reason !== '-') return reason;
  const fixtureType = agentRuntimeFixtureTypeLabel(value);
  if (fixtureType !== value && fixtureType !== 'Нет данных') return fixtureType;
  const check = agentRuntimeReplayCheckLabel(value);
  if (check !== value && check !== 'Нет данных') return check;
  return value;
};

export const localizedArtifactValue = (value: unknown): unknown => {
  if (typeof value === 'string') {
    return localizedStringValue(value);
  }
  if (Array.isArray(value)) {
    return value.map(localizedArtifactValue);
  }
  if (!isRecord(value)) {
    return value;
  }
  return Object.fromEntries(
    Object.entries(value).map(([key, item]) => [key, localizedArtifactValue(item)])
  );
};

const traceEvidence = (trajectory: AgentRuntimeTrajectory): Record<string, unknown> => {
  for (const event of trajectory.trace || []) {
    const details = recordValue(event.details);
    const evidence = recordValue(details.agentVerificationEvidence);
    if (Object.keys(evidence).length > 0) {
      return evidence;
    }
  }
  return {};
};

export const trajectoryEvidence = (
  trajectory: AgentRuntimeTrajectory | null,
  replayResult: AgentRuntimeReplayEvaluation | null
): EvidenceView | null => {
  if (!trajectory) return null;
  const evalSummary = recordValue(trajectory.evalSummary);
  const replayFixture = recordValue(trajectory.replayFixture);
  const evalEvidence = recordValue(evalSummary.agentVerificationEvidence);
  const replayEvidence = recordValue(replayFixture.agentVerificationEvidence);
  const traceEvidenceValue = traceEvidence(trajectory);
  const resultSummary = recordValue(replayResult?.summary);
  const evidence = Object.keys(evalEvidence).length > 0
    ? evalEvidence
    : Object.keys(replayEvidence).length > 0
      ? replayEvidence
      : traceEvidenceValue;
  const status = stringValue(evidence.status)
    || stringValue(evalSummary.evidenceFreshnessStatus)
    || stringValue(resultSummary.evidenceFreshnessStatus)
    || 'NOT_RUN';
  const staleReason = stringValue(evidence.staleReason)
    || stringValue(evalSummary.evidenceStaleReason)
    || stringValue(resultSummary.evidenceStaleReason)
    || '';
  const referenceSetHash = stringValue(evidence.referenceSetHash)
    || stringValue(evalSummary.contextReferenceSetHash)
    || stringValue(replayFixture.contextReferenceSetHash)
    || stringValue(resultSummary.contextReferenceSetHash)
    || '';
  return { status, staleReason, referenceSetHash };
};

const traceDetails = (trajectory?: AgentRuntimeTrajectory | null) =>
  (trajectory?.trace || [])
    .map((event) => ({
      event: stringValue(event.event),
      details: isRecord(event.details) ? event.details : {},
    }))
    .filter(({ details }) => Object.keys(details).length > 0);

export const trajectoryDirectlyMatchesExecutionId = (trajectory: AgentRuntimeTrajectory, executionId: string) => {
  const directIds = [
    trajectory.id,
    trajectory.taskId,
    trajectory.assistantMessageId,
    trajectory.userMessageId,
  ];
  return directIds.some((value) => value === executionId);
};

export const trajectoryMatchesExecutionId = (trajectory: AgentRuntimeTrajectory, executionId: string) => {
  if (trajectoryDirectlyMatchesExecutionId(trajectory, executionId)) return true;
  return traceDetails(trajectory).some(({ details }) =>
    stringValue(details.childExecutionId) === executionId
      || stringValue(details.parentExecutionId) === executionId
  );
};

const findTrajectoryByExecutionId = (
  trajectories: AgentRuntimeTrajectory[],
  executionId: string,
  currentId: string
) => {
  const candidates = trajectories.filter((trajectory) => trajectory.id !== currentId);
  return candidates.find((trajectory) => trajectoryDirectlyMatchesExecutionId(trajectory, executionId))
    || candidates.find((trajectory) => trajectoryMatchesExecutionId(trajectory, executionId));
};

export const buildTrajectoryRelations = (
  selectedTrajectory: AgentRuntimeTrajectory | null,
  trajectories: AgentRuntimeTrajectory[]
): TrajectoryRelation[] => {
  if (!selectedTrajectory) return [];
  const relations = new Map<string, TrajectoryRelation>();
  const setRelation = (relation: TrajectoryRelation) => {
    const existing = relations.get(relation.key);
    relations.set(relation.key, {
      ...relation,
      target: relation.target || existing?.target,
      event: relation.event || existing?.event,
      trajectory: relation.trajectory || existing?.trajectory,
    });
  };

  traceDetails(selectedTrajectory).forEach(({ event, details }) => {
    const childExecutionId = stringValue(details.childExecutionId);
    const parentExecutionId = stringValue(details.parentExecutionId);
    const target = stringValue(details.target) || stringValue(details.capabilityName);

    if (childExecutionId && childExecutionId !== selectedTrajectory.taskId) {
      setRelation({
        key: `child:${childExecutionId}`,
        kind: 'child',
        executionId: childExecutionId,
        target,
        event,
        trajectory: findTrajectoryByExecutionId(trajectories, childExecutionId, selectedTrajectory.id),
      });
    }

    if (parentExecutionId && parentExecutionId !== selectedTrajectory.taskId) {
      setRelation({
        key: `parent:${parentExecutionId}`,
        kind: 'parent',
        executionId: parentExecutionId,
        target,
        event,
        trajectory: findTrajectoryByExecutionId(trajectories, parentExecutionId, selectedTrajectory.id),
      });
    }
  });

  return Array.from(relations.values());
};

export const mergeTrajectories = (
  list: AgentRuntimeTrajectory[] | undefined,
  byMessage: AgentRuntimeTrajectory | undefined
) => {
  const result = [...(list || [])];
  if (byMessage && !result.some((item) => item.id === byMessage.id)) {
    result.unshift(byMessage);
  }
  return result;
};
