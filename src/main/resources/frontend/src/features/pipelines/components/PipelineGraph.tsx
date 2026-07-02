import React, { FC } from 'react';
import { CheckCircle, Clock, Loader2, XCircle } from 'lucide-react';
import type { PipelineStage, PipelineStatus } from '../types/pipelineApiTypes';
import styles from './PipelineGraph.module.css';

interface PipelineGraphProps {
  stages: PipelineStage[];
  executionStatus?: PipelineStatus;
  activeStageIndex?: number;
  stageResults?: {
    stageIndex: number;
    status: PipelineStatus;
  }[];
}

export const PipelineGraph: FC<PipelineGraphProps> = ({ stages, activeStageIndex = -1, stageResults = [] }) => {
  const getStageStatus = (index: number): 'pending' | 'running' | 'completed' | 'failed' => {
    const result = stageResults.find((r) => r.stageIndex === index);
    if (result) {
      if (result.status === 'COMPLETED') return 'completed';
      if (result.status === 'FAILED') return 'failed';
      if (result.status === 'RUNNING') return 'running';
    }
    if (index < activeStageIndex) return 'completed';
    if (index === activeStageIndex) return 'running';
    return 'pending';
  };

  const getStatusColor = (status: string): string => {
    switch (status) {
      case 'completed':
        return '#10b981';
      case 'running':
        return '#f59e0b';
      case 'failed':
        return '#ef4444';
      default:
        return 'hsl(var(--muted-foreground))';
    }
  };

  const getStatusIcon = (status: string) => {
    switch (status) {
      case 'completed':
        return <CheckCircle size={14} />;
      case 'running':
        return <Loader2 size={14} className={styles.spinning} />;
      case 'failed':
        return <XCircle size={14} />;
      default:
        return <Clock size={14} />;
    }
  };

  if (!stages || stages.length === 0) {
    return (
      <div className={styles.empty}>
        <p>Нет этапов для отображения</p>
      </div>
    );
  }

  return (
    <div className={styles.graph}>
      <div className={styles.stagesContainer}>
        {stages.map((stage, index) => {
          const status = getStageStatus(index);
          const isLast = index === stages.length - 1;

          return (
            <div key={index} className={styles.stageRow}>
              <div className={styles.timelineColumn}>
                <div className={styles.stageNumber} style={{ borderColor: getStatusColor(status), color: getStatusColor(status) }}>
                  {index + 1}
                </div>
                {!isLast && <div className={styles.timelineLine} />}
              </div>

              <div className={`${styles.stage} ${styles[status]}`}>
                <div className={styles.stageHeader}>
                  <div className={styles.stageLabel}>
                    Этап {index + 1}
                    {stage.parallel && <span className={styles.parallelBadge}>parallel</span>}
                  </div>
                  <div className={styles.stageIcon} style={{ color: getStatusColor(status) }}>
                    {getStatusIcon(status)}
                  </div>
                </div>

                <div className={styles.stageBody}>
                  <div className={styles.agents}>
                    {stage.agents.map((agent, aIdx) => (
                      <div key={aIdx} className={styles.agentChip}>
                        {agent}
                      </div>
                    ))}
                  </div>
                </div>
              </div>
            </div>
          );
        })}
      </div>
    </div>
  );
};

