import React, { FC, useEffect, useState } from 'react';
import { useQueryClient } from '@tanstack/react-query';
import { Check, Loader2, ShieldAlert, X } from 'lucide-react';
import { api } from '../../../api';
import {
    AgentRuntimeApprovalResponse,
    AgentRuntimeApprovalStatus,
    AgentRuntimeCheckpointResumeResponse,
    AgentRuntimeUpdateProposalResponse,
    AgentRuntimeUpdateProposalStatus,
    WorkflowTraceEvent
} from '../../../types';
import styles from './ThinkingThoughts.module.css';
import {
    approvalDetails,
    approvalMetadataBadges,
    checkpointDetails,
    isPersistedApproval,
    isPersistedProposal,
    normalizedApprovalStatus,
    normalizedProposalStatus,
    proposalDetails,
    proposalTypeLabel,
    readableError,
    statusLabel
} from './workflowTracePresentation';

export const ApprovalCard: FC<{ approvalTrace?: WorkflowTraceEvent; sessionId: string }> = ({ approvalTrace, sessionId }) => {
    const queryClient = useQueryClient();
    const approval = approvalDetails(approvalTrace);
    const approvalId = isPersistedApproval(approval.approvalId, approval.approvalPersisted)
        ? approval.approvalId
        : null;
    const [decisionState, setDecisionState] = useState<{
        status?: AgentRuntimeApprovalStatus;
        pendingAction?: 'approve' | 'reject';
        error?: string;
        execution?: AgentRuntimeApprovalResponse['execution'];
    }>({});

    useEffect(() => {
        let cancelled = false;
        setDecisionState({});
        if (approvalId) {
            void api.getAgentRuntimeApproval(approvalId)
                .then(response => {
                    if (!cancelled) {
                        setDecisionState({ status: response.status });
                    }
                })
                .catch(() => {
                    if (!cancelled) {
                        setDecisionState({});
                    }
                });
        }
        return () => {
            cancelled = true;
        };
    }, [approvalId]);

    if (!approvalTrace) {
        return null;
    }

    const status = decisionState.status ?? normalizedApprovalStatus(approval.approvalStatus || approval.status);
    const isPending = status === 'PENDING';
    const target = String(approval.target || approval.capabilityName || 'возможность с побочным эффектом');
    const canDecide = Boolean(approvalId && isPending);
    const isBusy = Boolean(decisionState.pendingAction);
    const metadataBadges = approvalMetadataBadges(approval);
    const localizedStatus = statusLabel(status);
    const cardAriaLabel = isPending ? 'Требуется подтверждение' : `Подтверждение: ${localizedStatus}`;

    const decide = async (decision: 'approve' | 'reject') => {
        if (!approvalId || isBusy) {
            return;
        }
        setDecisionState({ pendingAction: decision });
        try {
            const response = decision === 'approve'
                ? await api.approveAgentRuntimeApproval(approvalId, { comment: 'Подтверждено из карточки подтверждения в чате.' })
                : await api.rejectAgentRuntimeApproval(approvalId, { rejectionReason: 'Отклонено из карточки подтверждения в чате.' });
            setDecisionState({ status: response.status, execution: response.execution });
            await queryClient.invalidateQueries({ queryKey: ['messages', sessionId] });
            await queryClient.invalidateQueries({ queryKey: ['chatSessions'] });
        } catch (error) {
            setDecisionState({ error: readableError(error) });
        }
    };

    return (
        <div className={styles.approvalCard} role="status" aria-label={cardAriaLabel}>
            <ShieldAlert size={16} />
            <div className={styles.approvalContent}>
                <div className={styles.approvalHeader}>
                    <div>
                        <div className={styles.approvalTitle}>
                            {status === 'APPROVED'
                                ? 'Подтверждение выполнено'
                                : status === 'REJECTED'
                                    ? 'Подтверждение отклонено'
                                    : status === 'EXPIRED'
                                        ? 'Подтверждение просрочено'
                                        : 'Требуется подтверждение'}
                        </div>
                        <div className={styles.approvalMeta}>
                            <strong>Целевая возможность:</strong> {target}
                            {approvalId && <><span aria-hidden="true"> · </span><strong>Approval ID:</strong> {approvalId}</>}
                        </div>
                    </div>
                    <span
                        className={styles.approvalStatus}
                        data-status={status}
                        aria-label={`Статус подтверждения: ${localizedStatus}`}
                    >
                        {localizedStatus}
                    </span>
                </div>

                {metadataBadges.length > 0 && (
                    <div className={styles.approvalMetadata} aria-label="Детали подтверждения">
                        {metadataBadges.map((badge) => (
                            <span className={styles.approvalMetadataBadge} key={`${badge.label}-${badge.value}`}>
                                <strong>{badge.label}</strong>
                                <span>{badge.value}</span>
                            </span>
                        ))}
                    </div>
                )}

                {canDecide && (
                    <div className={styles.approvalActions}>
                        <button
                            type="button"
                            className={styles.approvalActionButton}
                            onClick={() => void decide('approve')}
                            disabled={isBusy}
                            aria-label={`Подтвердить ${target}`}
                        >
                            {decisionState.pendingAction === 'approve' ? <Loader2 size={14} className={styles.spinIcon} /> : <Check size={14} />}
                            <span>Подтвердить</span>
                        </button>
                        <button
                            type="button"
                            className={styles.approvalRejectButton}
                            onClick={() => void decide('reject')}
                            disabled={isBusy}
                            aria-label={`Отклонить ${target}`}
                        >
                            {decisionState.pendingAction === 'reject' ? <Loader2 size={14} className={styles.spinIcon} /> : <X size={14} />}
                            <span>Отклонить</span>
                        </button>
                    </div>
                )}

                {decisionState.error && (
                    <div className={styles.approvalError} role="alert">{decisionState.error}</div>
                )}

                {decisionState.execution && (
                    <div className={styles.approvalExecution} role="status" aria-label="Результат подтвержденного выполнения">
                        <span className={styles.approvalExecutionStatus} data-status={decisionState.execution.status || 'UNKNOWN'}>
                            {statusLabel(decisionState.execution.status || 'UNKNOWN')}
                        </span>
                        <span className={styles.approvalExecutionSummary}>
                            {decisionState.execution.summary || 'Подтвержденное действие завершилось без сводки.'}
                        </span>
                    </div>
                )}
            </div>
        </div>
    );
};

export const ProposalCard: FC<{ proposalTrace?: WorkflowTraceEvent }> = ({ proposalTrace }) => {
    const proposal = proposalDetails(proposalTrace);
    const proposalId = isPersistedProposal(proposal.proposalId)
        ? proposal.proposalId
        : null;
    const [decisionState, setDecisionState] = useState<{
        status?: AgentRuntimeUpdateProposalStatus;
        pendingAction?: 'approve' | 'reject';
        error?: string;
        proposal?: AgentRuntimeUpdateProposalResponse;
    }>({});

    useEffect(() => {
        let cancelled = false;
        setDecisionState({});
        if (proposalId) {
            void api.getAgentRuntimeUpdateProposal(proposalId)
                .then(response => {
                    if (!cancelled) {
                        setDecisionState({ status: response.status, proposal: response });
                    }
                })
                .catch(() => {
                    if (!cancelled) {
                        setDecisionState({});
                    }
                });
        }
        return () => {
            cancelled = true;
        };
    }, [proposalId]);

    if (!proposalTrace) {
        return null;
    }

    const currentProposal = decisionState.proposal;
    const status = decisionState.status ?? normalizedProposalStatus(currentProposal?.status || proposal.status);
    const isPending = status === 'PENDING';
    const target = String(currentProposal?.targetRef || proposal.targetRef || proposal.target || proposal.capabilityName || 'обновление среды выполнения');
    const proposalType = String(currentProposal?.proposalType || proposal.proposalType || 'RUNTIME_UPDATE');
    const summary = currentProposal?.summary || (typeof proposal.summary === 'string' ? proposal.summary : '');
    const canDecide = Boolean(proposalId && isPending);
    const isBusy = Boolean(decisionState.pendingAction);

    const decide = async (decision: 'approve' | 'reject') => {
        if (!proposalId || isBusy) {
            return;
        }
        setDecisionState(previous => ({ ...previous, pendingAction: decision, error: undefined }));
        try {
            const response = decision === 'approve'
                ? await api.approveAgentRuntimeUpdateProposal(proposalId, { comment: 'Подтверждено из карточки предложения в чате.' })
                : await api.rejectAgentRuntimeUpdateProposal(proposalId, { rejectionReason: 'Отклонено из карточки предложения в чате.' });
            setDecisionState({ status: response.status, proposal: response });
        } catch (error) {
            setDecisionState(previous => ({ ...previous, pendingAction: undefined, error: readableError(error) }));
        }
    };

    return (
        <div className={styles.approvalCard} role="status" aria-label="Предложение по обновлению среды выполнения">
            <ShieldAlert size={16} />
            <div className={styles.approvalContent}>
                <div className={styles.approvalHeader}>
                    <div>
                        <div className={styles.approvalTitle}>
                            {status === 'APPROVED'
                                ? 'Предложение по обновлению подтверждено'
                                : status === 'REJECTED'
                                    ? 'Предложение по обновлению отклонено'
                                    : 'Предложение по обновлению среды выполнения'}
                        </div>
                        <div className={styles.approvalMeta}>
                            {proposalTypeLabel(proposalType)} - {target}
                            {proposalId ? ` - ${proposalId}` : ''}
                        </div>
                    </div>
                    <span className={styles.approvalStatus} data-status={status}>{statusLabel(status)}</span>
                </div>

                {summary && (
                    <div className={styles.approvalExecutionSummary}>{summary}</div>
                )}

                {canDecide && (
                    <div className={styles.approvalActions}>
                        <button
                            type="button"
                            className={styles.approvalActionButton}
                            onClick={() => void decide('approve')}
                            disabled={isBusy}
                            aria-label={`Подтвердить предложение по обновлению ${target}`}
                        >
                            {decisionState.pendingAction === 'approve' ? <Loader2 size={14} className={styles.spinIcon} /> : <Check size={14} />}
                            <span>Подтвердить</span>
                        </button>
                        <button
                            type="button"
                            className={styles.approvalRejectButton}
                            onClick={() => void decide('reject')}
                            disabled={isBusy}
                            aria-label={`Отклонить предложение по обновлению ${target}`}
                        >
                            {decisionState.pendingAction === 'reject' ? <Loader2 size={14} className={styles.spinIcon} /> : <X size={14} />}
                            <span>Отклонить</span>
                        </button>
                    </div>
                )}

                {decisionState.error && (
                    <div className={styles.approvalError} role="alert">{decisionState.error}</div>
                )}
            </div>
        </div>
    );
};

export const RecoverableCheckpointCard: FC<{ checkpointTrace?: WorkflowTraceEvent; messageTaskId?: string | null }> = ({
    checkpointTrace,
    messageTaskId,
}) => {
    const checkpoint = checkpointDetails(checkpointTrace);
    const taskId = String(messageTaskId || checkpoint.taskId || '').trim();
    const marker = String(checkpoint.marker || '').trim();
    const checkpointId = String(checkpoint.checkpointId || '').trim();
    const [resumeState, setResumeState] = useState<{
        status: 'PENDING' | 'RESUMING' | 'RESUMED';
        error?: string;
        response?: AgentRuntimeCheckpointResumeResponse;
    }>({ status: 'PENDING' });

    useEffect(() => {
        setResumeState({ status: 'PENDING' });
    }, [taskId, checkpointId]);

    if (!checkpointTrace) {
        return null;
    }

    const canResume = Boolean(taskId) && resumeState.status !== 'RESUMED';
    const isBusy = resumeState.status === 'RESUMING';
    const resume = async () => {
        if (!canResume || isBusy) {
            return;
        }
        setResumeState({ status: 'RESUMING' });
        try {
            const response = await api.resumeAgentRuntimeCheckpoint(taskId, {
                comment: 'Возобновлено из карточки контрольной точки в чате.',
            });
            setResumeState({ status: 'RESUMED', response });
        } catch (error) {
            setResumeState({ status: 'PENDING', error: readableError(error) });
        }
    };
    const title = resumeState.status === 'RESUMED'
        ? 'Контрольная точка агентского режима возобновлена'
        : 'Восстанавливаемая контрольная точка агентского режима';
    const answer = resumeState.response?.answer || '';

    return (
        <div className={styles.approvalCard} role="status" aria-label="Восстанавливаемая контрольная точка агентского режима">
            <ShieldAlert size={16} />
            <div className={styles.approvalContent}>
                <div className={styles.approvalHeader}>
                    <div>
                        <div className={styles.approvalTitle}>{title}</div>
                        <div className={styles.approvalMeta}>
                            {marker || checkpointId || 'восстанавливаемая контрольная точка'}
                            {taskId ? ` - ${taskId}` : ''}
                        </div>
                    </div>
                    <span className={styles.approvalStatus} data-status={resumeState.status}>{statusLabel(resumeState.status)}</span>
                </div>

                {resumeState.status !== 'RESUMED' && (
                    <div className={styles.approvalActions}>
                        <button
                            type="button"
                            className={styles.approvalActionButton}
                            onClick={() => void resume()}
                            disabled={!canResume || isBusy}
                            aria-label={`Возобновить контрольную точку агентского режима ${marker || taskId || 'контрольная точка'}`}
                        >
                            {isBusy ? <Loader2 size={14} className={styles.spinIcon} /> : <Check size={14} />}
                            <span>Возобновить</span>
                        </button>
                    </div>
                )}

                {answer && (
                    <div className={styles.approvalExecutionSummary}>{answer}</div>
                )}

                {resumeState.error && (
                    <div className={styles.approvalError} role="alert">{resumeState.error}</div>
                )}
            </div>
        </div>
    );
};
