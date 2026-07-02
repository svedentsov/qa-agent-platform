import type { AgentRuntimeTrajectory } from '../../../types';
import styles from '../AgentRuntimeTrajectoriesPage.module.css';

export const evidenceStatusClass = (status?: string | null) => {
  if (status === 'FRESH') return styles.statusSuccess;
  if (status === 'STALE') return styles.statusWarning;
  return styles.statusNeutral;
};

export const statusClass = (trajectory?: AgentRuntimeTrajectory | null) => {
  const status = trajectory?.status || '';
  if (status === 'COMPLETED') return styles.statusSuccess;
  if (status === 'PENDING_APPROVAL' || status === 'RECOVERABLE_FAILURE') return styles.statusWarning;
  if (status === 'FAILED' || trajectory?.containsError) return styles.statusDanger;
  return styles.statusNeutral;
};