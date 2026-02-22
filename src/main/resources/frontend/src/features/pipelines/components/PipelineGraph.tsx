import React, { FC, useMemo } from 'react';
import { PipelineStage, PipelineStatus } from '../../../types';
import { CheckCircle, XCircle, Clock, Loader2 } from 'lucide-react';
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

export const PipelineGraph: FC<PipelineGraphProps> = ({
    stages,
    executionStatus,
    activeStageIndex = -1,
    stageResults = []
}) => {
    const totalStages = stages.length;

    const getStageStatus = (index: number): 'pending' | 'running' | 'completed' | 'failed' => {
        const result = stageResults.find(r => r.stageIndex === index);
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
            case 'completed': return 'var(--success, #10b981)';
            case 'running': return 'var(--warning, #f59e0b)';
            case 'failed': return 'var(--error, #ef4444)';
            default: return 'var(--muted, #64748b)';
        }
    };

    const getStatusIcon = (status: string) => {
        switch (status) {
            case 'completed': return <CheckCircle size={14} />;
            case 'running': return <Loader2 size={14} className={styles.spinning} />;
            case 'failed': return <XCircle size={14} />;
            default: return <Clock size={14} />;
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
                    const isLast = index === totalStages - 1;

                    return (
                        <React.Fragment key={index}>
                            <div className={`${styles.stage} ${styles[status]}`}>
                                <div 
                                    className={styles.stageHeader}
                                    style={{ borderColor: getStatusColor(status) }}
                                >
                                    <span className={styles.stageNumber}>{index + 1}</span>
                                    <div className={styles.stageIcon} style={{ color: getStatusColor(status) }}>
                                        {getStatusIcon(status)}
                                    </div>
                                </div>
                                <div className={styles.stageBody}>
                                    <div className={styles.stageLabel}>
                                        Этап {index + 1}
                                        {stage.parallel && <span className={styles.parallelBadge}>parallel</span>}
                                    </div>
                                    <div className={styles.agents}>
                                        {stage.agents.map((agent, aIdx) => (
                                            <div key={aIdx} className={styles.agentChip}>
                                                {agent}
                                            </div>
                                        ))}
                                    </div>
                                </div>
                            </div>
                            {!isLast && (
                                <div className={`${styles.connector} ${styles[status === 'completed' ? 'completed' : 'pending']}`}>
                                    <svg width="40" height="24" viewBox="0 0 40 24">
                                        <path 
                                            d="M0 12 L30 12 M25 6 L35 12 L25 18" 
                                            fill="none" 
                                            stroke="currentColor"
                                            strokeWidth="2"
                                            strokeLinecap="round"
                                            strokeLinejoin="round"
                                        />
                                    </svg>
                                </div>
                            )}
                        </React.Fragment>
                    );
                })}
            </div>
        </div>
    );
};