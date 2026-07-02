import React, { FC } from 'react';
import { WorkflowTraceEvent } from '../../../types';
import styles from './ThinkingThoughts.module.css';
import { ApprovalCard, ProposalCard, RecoverableCheckpointCard } from './WorkflowTraceActionCards';
import {
    asTraceArray,
    compactDetails,
    eventLabel,
    isApprovalTrace,
    isProposalTrace,
    isRecoverableCheckpointTrace,
    stringValue,
    statusLabel,
    traceDetailBadges
} from './workflowTracePresentation';

type TimelineEntry = {
    key: string;
    main: string;
    meta: string;
    status?: string;
    badges?: ReturnType<typeof traceDetailBadges>;
};

export const WorkflowTraceSummary: FC<{
    trace: WorkflowTraceEvent[];
    messageTaskId?: string | null;
    sessionId: string;
}> = ({
    trace,
    messageTaskId,
    sessionId,
}) => {
    const latest = trace[trace.length - 1];
    const latestDetails = latest?.details ?? {};
    const plan = asTraceArray(latestDetails.plan);
    const workflowSteps = asTraceArray(latestDetails.steps);
    const approvalTrace = trace.find(isApprovalTrace);
    const proposalTrace = trace.find(isProposalTrace);
    const checkpointTrace = trace.find(isRecoverableCheckpointTrace);
    const timelineEntries: TimelineEntry[] = [
        ...trace.map((item, index) => ({
            key: `${item.event || 'event'}-${index}`,
            main: eventLabel(item.event),
            meta: item.message || compactDetails(item.details) || 'получено',
            badges: traceDetailBadges(item.details, sessionId),
        })),
        ...plan.map((item, index) => {
            const stepId = stringValue(item.stepId);
            const agentName = stringValue(item.agentName);
            const dependencies = Array.isArray(item.dependencies)
                ? item.dependencies.map(stringValue).filter(Boolean)
                : [];
            return {
                key: `plan-${stepId || agentName || index}`,
                main: agentName || stepId || 'агент',
                meta: dependencies.length > 0
                    ? `после ${dependencies.join(', ')}`
                    : 'готов к выполнению',
            };
        }),
        ...workflowSteps.map((item, index) => {
            const agentName = stringValue(item.agentName);
            const status = stringValue(item.status) || 'UNKNOWN';
            const summary = stringValue(item.summary);
            return {
                key: `agent-${agentName || index}-${status || 'step'}`,
                main: agentName || 'агент',
                meta: summary || statusLabel(status),
                status,
            };
        }),
    ];

    if (trace.length === 0) {
        return null;
    }

    return (
        <div className={styles.traceSummary}>
            <ApprovalCard approvalTrace={approvalTrace} sessionId={sessionId} />
            <ProposalCard proposalTrace={proposalTrace} />
            <RecoverableCheckpointCard checkpointTrace={checkpointTrace} messageTaskId={messageTaskId} />
            <div className={styles.traceSection}>
                <div className={styles.traceList}>
                    {timelineEntries.map((item) => (
                        <div className={styles.traceItem} key={item.key}>
                            {item.status && <span className={styles.statusDot} data-status={item.status} />}
                            <span className={styles.traceMain}>{item.main}</span>
                            <span className={styles.traceMeta}>{item.meta}</span>
                            {item.badges && item.badges.length > 0 && (
                                <span className={styles.traceDetailBadges} aria-label="Детали события трассы">
                                    {item.badges.map((badge) => (
                                        <span className={styles.traceDetailBadge} key={`${badge.label}-${badge.value}`}>
                                            <strong>{badge.label}</strong>
                                            {badge.href ? (
                                                <a href={badge.href}>{badge.value}</a>
                                            ) : (
                                                <span>{badge.value}</span>
                                            )}
                                        </span>
                                    ))}
                                </span>
                            )}
                        </div>
                    ))}
                </div>
            </div>
        </div>
    );
};
