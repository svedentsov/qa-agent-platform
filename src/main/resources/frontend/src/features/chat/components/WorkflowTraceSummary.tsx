import React, { FC, useId, useState } from 'react';
import { useQueryClient } from '@tanstack/react-query';
import { Check, ChevronDown, ChevronRight, Clock3, ExternalLink, Info, Loader2, Play, X } from 'lucide-react';
import { WorkflowTraceEvent } from '../../../types';
import { api } from '../../../api';
import type { AgentTaskWorkspace } from '../types/agentRuntimeTypes';
import type { AssistantTraceEvent } from '../../../generated/assistantContract';
import styles from './ThinkingThoughts.module.css';
import { ApprovalCard, ProposalCard, RecoverableCheckpointCard } from './WorkflowTraceActionCards';
import {
    asTraceArray,
    compactDetails,
    isApprovalTrace,
    isProposalTrace,
    isRecoverableCheckpointTrace,
    mergedDetails,
    stringValue,
    statusLabel,
    traceEventTitle,
    traceDetailBadges
} from './workflowTracePresentation';

type StepState = 'success' | 'running' | 'error' | 'pending' | 'cancelled' | 'info';
const ROUTE_RECOMMENDED: AssistantTraceEvent = 'ROUTE_RECOMMENDED';

type WorkflowStepEntry = {
    key: string;
    title: string;
    description: string;
    state: StepState;
    status?: string;
    badges?: ReturnType<typeof traceDetailBadges>;
    event?: string;
    tool?: string;
    iteration?: string;
};

const WORKSPACES_QUERY = ['agent-runtime', 'task-workspaces'] as const;

const uniqueAgentIds = (details: Record<string, unknown>): string[] => {
    const steps = asTraceArray(details.steps);
    return [...new Set(steps.map(step => stringValue(step.agentId)).filter(Boolean))];
};

const normalizeStatus = (status?: string): string => status?.trim().toUpperCase() || '';

const stepStateFromStatus = (status?: string): StepState | null => {
    switch (normalizeStatus(status)) {
        case 'COMPLETED':
        case 'SUCCEEDED':
        case 'SUCCESS':
        case 'APPROVED':
        case 'RESUMED':
            return 'success';
        case 'FAILED':
        case 'FAILURE':
        case 'PROVIDER_ERROR':
        case 'TIMEOUT':
        case 'REJECTED':
            return 'error';
        case 'CANCELLED':
        case 'EXPIRED':
            return 'cancelled';
        case 'RUNNING':
        case 'RESUMING':
        case 'ACCEPTED':
            return 'running';
        case 'PENDING':
        case 'PENDING_APPROVAL':
        case 'CONTROLLED_STOP':
        case 'BUDGET_EXHAUSTED':
        case 'INCOMPLETE':
            return 'pending';
        default:
            return null;
    }
};

const stepStateFromTrace = (
    item: WorkflowTraceEvent,
    index: number,
    count: number,
    isStreaming?: boolean,
): StepState => {
    const details = mergedDetails(item.details);
    const stateFromStatus = stepStateFromStatus(stringValue(details.runtimeStatus || details.status));
    if (stateFromStatus) {
        return stateFromStatus;
    }
    if (isStreaming && index === count - 1) {
        return 'running';
    }
    switch (item.event) {
        case 'workflow_completed':
            return 'success';
        case 'workflow_failed':
        case 'agent_runtime_failed':
            return 'error';
        case 'workflow_cancelled':
        case 'runtime_interrupted':
            return 'cancelled';
        case 'approval_required':
        case 'runtime_recoverable_checkpoint':
            return 'pending';
        default:
            return 'info';
    }
};

const stepStatusLabel = (state: StepState, status?: string): string => {
    if (status) {
        return statusLabel(status);
    }
    switch (state) {
        case 'success':
            return 'Готово';
        case 'running':
            return 'Выполняется';
        case 'error':
            return 'Ошибка';
        case 'pending':
            return 'Ожидает';
        case 'cancelled':
            return 'Отменено';
        case 'info':
        default:
            return 'Шаг';
    }
};

const traceDescription = (item: WorkflowTraceEvent, title: string): string => {
    const details = mergedDetails(item.details);
    const message = stringValue(item.message);
    if (message && message !== title) {
        return message;
    }
    const summary = stringValue(details.summary);
    if (summary && summary !== title) {
        return summary;
    }
    const reason = stringValue(details.reason);
    if (reason && reason !== title) {
        return reason;
    }
    return compactDetails(item.details) || 'получено';
};

const planStepId = (item: Record<string, unknown>, index: number): string => {
    return stringValue(item.stepId)
        || stringValue(item.agentId)
        || stringValue(item.agentName)
        || stringValue(item.displayName)
        || String(index);
};

const stepIdentityKeys = (item: Record<string, unknown>, index: number): string[] => {
    return [
        stringValue(item.stepId),
        stringValue(item.agentId),
        stringValue(item.agentName),
        stringValue(item.displayName),
        String(index),
    ].filter(Boolean);
};

const workflowStepTitle = (item: Record<string, unknown>, index: number): string => {
    return stringValue(item.displayName)
        || stringValue(item.agentName)
        || stringValue(item.agentId)
        || stringValue(item.stepId)
        || `Шаг ${index + 1}`;
};

const buildWorkflowSteps = (
    trace: WorkflowTraceEvent[],
    sessionId: string,
    isStreaming?: boolean,
): WorkflowStepEntry[] => {
    const latest = trace[trace.length - 1];
    const latestDetails = latest?.details ?? {};
    const plan = asTraceArray(latestDetails.plan);
    const workflowSteps = asTraceArray(latestDetails.steps);

    if (workflowSteps.length > 0) {
        const represented = new Set<string>();
        const completedSteps = workflowSteps.map((item, index) => {
            const status = stringValue(item.status);
            const stepId = planStepId(item, index);
            stepIdentityKeys(item, index).forEach(key => represented.add(key));
            const state = stepStateFromStatus(status) ?? (isStreaming && index === workflowSteps.length - 1 ? 'running' : 'info');
            const summary = stringValue(item.summary) || stringValue(item.reason);
            return {
                key: `agent-${stepId}-${index}`,
                title: workflowStepTitle(item, index),
                description: summary || statusLabel(status || 'SUCCESS'),
                state,
                status,
                event: latest?.event,
                tool: stringValue(item.tool || item.capabilityName || item.agentName || item.agentId),
                iteration: stringValue(item.iteration) || String(index),
            };
        });

        const pendingPlan = plan
            .filter((item, index) => !stepIdentityKeys(item, index).some(key => represented.has(key)))
            .map((item, index) => {
                const dependencies = Array.isArray(item.dependencies)
                    ? item.dependencies.map(stringValue).filter(Boolean)
                    : [];
                return {
                    key: `plan-${planStepId(item, index)}-${index}`,
                    title: workflowStepTitle(item, index),
                    description: dependencies.length > 0
                        ? `после ${dependencies.join(', ')}`
                        : 'ожидает выполнения',
                    state: 'pending' as const,
                    status: 'PENDING',
                    event: latest?.event,
                    tool: stringValue(item.agentName || item.agentId),
                    iteration: String(index),
                };
            });

        return [...completedSteps, ...pendingPlan];
    }

    return trace.map((item, index) => {
        const title = traceEventTitle(item);
        const state = stepStateFromTrace(item, index, trace.length, isStreaming);
        const itemDetails = mergedDetails(item.details);
        const status = stringValue(itemDetails.runtimeStatus || itemDetails.status);
        return {
            key: `${item.event || 'event'}-${index}`,
            title,
            description: traceDescription(item, title),
            state,
            status,
            badges: traceDetailBadges(item.details, sessionId),
            event: item.event,
            tool: stringValue(
                itemDetails.tool
                || itemDetails.capabilityName
                || itemDetails.capability
                || itemDetails.decisionType
                || itemDetails.agentName
            ),
            iteration: stringValue(itemDetails.iteration) || String(index),
        };
    });
};

const StepIcon: FC<{ state: StepState }> = ({ state }) => {
    switch (state) {
        case 'success':
            return <Check size={13} />;
        case 'running':
            return <Loader2 size={13} className={styles.spinIcon} />;
        case 'error':
        case 'cancelled':
            return <X size={13} />;
        case 'pending':
            return <Clock3 size={13} />;
        case 'info':
        default:
            return <Info size={13} />;
    }
};

const apiError = (error: unknown) => error instanceof Error && error.message
    ? error.message
    : 'Не удалось запустить workspace';

const RouteWorkspaceCard: FC<{
    routeTrace?: WorkflowTraceEvent;
    messageTaskId?: string | null;
    sessionId: string;
}> = ({ routeTrace, messageTaskId, sessionId }) => {
    const queryClient = useQueryClient();
    const details = mergedDetails(routeTrace?.details);
    const canLaunch = routeTrace?.event === ROUTE_RECOMMENDED
        && details.workspaceLaunchAvailable === true;
    const taskTitle = stringValue(details.taskTitle);
    const runtimeModeId = stringValue(details.recommendedRuntimeModeId) || 'AGENT_DEFAULT';
    const routeId = stringValue(details.routeId);
    const agentIds = uniqueAgentIds(details);
    const [state, setState] = useState<{
        status: 'idle' | 'running' | 'started' | 'error';
        workspace?: AgentTaskWorkspace;
        error?: string;
    }>({ status: 'idle' });

    if (!canLaunch || !taskTitle) {
        return null;
    }

    const launchWorkspace = async () => {
        if (state.status === 'running' || state.workspace) {
            return;
        }
        setState({ status: 'running' });
        try {
            const created = await api.createAgentTaskWorkspace({
                taskId: null,
                taskTitle,
                repoRoot: null,
                baseRef: 'HEAD',
                runtimeModeId,
                actor: 'development-operator',
                reason: 'Пользователь запустил workspace из route preview в чате.',
            });
            const started = await api.startAgentTaskWorkspaceRun(created.id, {
                actor: 'development-operator',
                reason: 'Запуск маршрута агентов из чата.',
                evidence: {
                    source: 'chat_route_preview',
                    sessionId,
                    sourceChatTaskId: messageTaskId ?? null,
                    previewRouteId: routeId,
                    taskTitle,
                    agentIds,
                },
            });
            setState({ status: 'started', workspace: started });
            await queryClient.invalidateQueries({ queryKey: WORKSPACES_QUERY });
        } catch (error) {
            setState({ status: 'error', error: apiError(error) });
        }
    };

    const workspace = state.workspace;
    const runId = workspace?.lastRunId ?? null;
    const workspaceRouteId = workspace?.agentRouteId ?? routeId;

    return (
        <div className={styles.routeWorkspaceCard} role="status" aria-label="Маршрут готов к запуску">
            <div className={styles.routeWorkspaceHeader}>
                <div className={styles.routeWorkspaceText}>
                    <div className={styles.approvalTitle}>Маршрут готов к запуску</div>
                    <div className={styles.approvalMeta}>
                        Workspace создаст отдельное окружение, зафиксирует route/run и сохранит evidence для проверки.
                    </div>
                </div>
                <span className={styles.approvalStatus} data-status={workspace ? 'APPROVED' : 'PENDING'}>
                    {workspace ? 'Запущен' : runtimeModeId}
                </span>
            </div>

            {workspace && (
                <div className={styles.routeWorkspaceMetadata} aria-label="Данные запущенного workspace">
                    <span><strong>Workspace</strong>{workspace.id}</span>
                    <span><strong>Route</strong>{workspaceRouteId || 'нет'}</span>
                    <span><strong>Run</strong>{runId || 'нет'}</span>
                </div>
            )}

            <div className={styles.approvalActions}>
                <button
                    type="button"
                    className={styles.approvalActionButton}
                    onClick={() => void launchWorkspace()}
                    disabled={state.status === 'running' || Boolean(workspace)}
                    aria-label="Запустить workspace для предложенного маршрута"
                    title="Создать рабочее окружение и запустить маршрут агентов"
                >
                    {state.status === 'running' ? <Loader2 size={14} className={styles.spinIcon} /> : <Play size={14} />}
                    <span>{workspace ? 'Workspace запущен' : 'Запустить workspace'}</span>
                </button>
                {workspace && (
                    <a
                        className={styles.routeWorkspaceLink}
                        href={`/agent-runtime/task-workspaces?workspaceId=${encodeURIComponent(workspace.id)}`}
                        aria-label="Открыть рабочие окружения задач"
                    >
                        <ExternalLink size={14} />
                        <span>Открыть окружение</span>
                    </a>
                )}
            </div>

            {state.error && (
                <div className={styles.approvalError} role="alert">{state.error}</div>
            )}
        </div>
    );
};

export const WorkflowTraceSummary: FC<{
    trace: WorkflowTraceEvent[];
    messageTaskId?: string | null;
    sessionId: string;
    isStreaming?: boolean;
}> = ({
    trace,
    messageTaskId,
    sessionId,
    isStreaming,
}) => {
    const traceId = useId();
    const [collapsedSteps, setCollapsedSteps] = useState<Set<string>>(() => new Set());
    const approvalTrace = trace.find(isApprovalTrace);
    const proposalTrace = trace.find(isProposalTrace);
    const checkpointTrace = trace.find(isRecoverableCheckpointTrace);
    const routeTrace = trace.find(item => item.event === ROUTE_RECOMMENDED);
    const workflowSteps = buildWorkflowSteps(trace, sessionId, isStreaming);

    if (trace.length === 0) {
        return null;
    }

    const toggleStep = (key: string) => {
        setCollapsedSteps(current => {
            const next = new Set(current);
            if (next.has(key)) {
                next.delete(key);
            } else {
                next.add(key);
            }
            return next;
        });
    };

    return (
        <div className={styles.traceSummary}>
            <ApprovalCard approvalTrace={approvalTrace} sessionId={sessionId} />
            <ProposalCard proposalTrace={proposalTrace} />
            <RecoverableCheckpointCard checkpointTrace={checkpointTrace} messageTaskId={messageTaskId} />
            <RouteWorkspaceCard routeTrace={routeTrace} messageTaskId={messageTaskId} sessionId={sessionId} />
            <div className={styles.traceSection}>
                <div className={styles.traceList} role="list" aria-label="Шаги выполнения агентского сценария">
                    {workflowSteps.map((item, index) => {
                        const isExpanded = !collapsedSteps.has(item.key);
                        const detailsId = `${traceId}-event-${index}`;
                        return (
                            <div
                                className={styles.traceStep}
                                key={item.key}
                                role="listitem"
                                data-state={item.state}
                                data-event={item.event}
                                data-tool={item.tool}
                                data-iteration={item.iteration}
                                data-status={item.status || item.state.toUpperCase()}
                            >
                                <span className={styles.traceStepRail} aria-hidden="true">
                                    <span className={styles.traceStepIcon} data-state={item.state}>
                                        <StepIcon state={item.state} />
                                    </span>
                                </span>
                                <div className={styles.traceStepBody}>
                                    <button
                                        type="button"
                                        className={styles.traceStepToggle}
                                        aria-expanded={isExpanded}
                                        aria-controls={detailsId}
                                        aria-label={`${isExpanded ? 'Свернуть' : 'Показать'} детали события: ${item.title}`}
                                        onClick={() => toggleStep(item.key)}
                                    >
                                        <span className={styles.traceStepTitleRow}>
                                            <span className={styles.traceStepTitle}>{item.title}</span>
                                            <span className={styles.traceStepStatus}>{stepStatusLabel(item.state, item.status)}</span>
                                        </span>
                                        <span className={styles.traceStepToggleIcon} aria-hidden="true">
                                            {isExpanded ? <ChevronDown size={14} /> : <ChevronRight size={14} />}
                                        </span>
                                    </button>
                                    {isExpanded && (
                                        <div className={styles.traceStepDetails} id={detailsId}>
                                            <span className={styles.traceStepMeta}>{item.description}</span>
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
                                    )}
                                </div>
                            </div>
                        );
                    })}
                </div>
            </div>
        </div>
    );
};
