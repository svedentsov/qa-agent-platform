import React from 'react';
import { ProgressLine } from '../atoms/ProgressLine';
import { formatScore } from '../../utils';
import styles from '../../styles/AgentOpsGovernance.module.css';

interface MetricContributionRowProps {
  name: string;
  contribution: number;
}

export const MetricContributionRow: React.FC<MetricContributionRowProps> = ({ name, contribution }) => (
  <div className={styles.contributorRow}>
    <div>
      <div className={styles.insightTitle}>{name}</div>
      <ProgressLine value={Math.abs(contribution)} tone={contribution >= 0 ? 'success' : 'danger'} />
    </div>
    <strong>{formatScore(contribution, 2)}</strong>
  </div>
);

