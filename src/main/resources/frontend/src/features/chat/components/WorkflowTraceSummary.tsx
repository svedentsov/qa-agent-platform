import React, { FC, useState } from 'react';
import { useQueryClient } from '@tanstack/react-query';
import { ExternalLink, Loader2, Play } from 'lucide-react';
import { WorkflowTraceEvent } from '../../../types';
import { api } from '../../../api';
import type { AgentTaskWorkspace } from '../types/agentRuntimeTypes';
import styles from './ThinkingThoughts.module.css';
import { ApprovalCard, ProposalCard, RecoverableCheckpointCard } from './WorkflowTraceActionCards';
import {
    asTraceArray,
    compactDetails,
    eventLabel,
    isApprovalTrace,
    isProposalTrace,
    isRecoverableCheckpointTrace,
    mergedDetails,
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

const WORKSPACES_QUERY = ['agent-runtime', 'task-workspaces'] as const;

const uniqueAgentIds = (details: Record<string, unknown>): string[] => {
    const steps = asTraceArray(details.steps);
    return [...new Set(steps.map(step => stringValue(step.agentId)).filter(Boolean))];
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
    const canLaunch = routeTrace?.event === 'ROUTE_RECOMMENDED'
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
                actor: 'Codex',
                reason: 'Пользователь запустил workspace из route preview в чате.',
            });
            const started = await api.startAgentTaskWorkspaceRun(created.id, {
                actor: 'Codex',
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
    const routeTrace = trace.find(item => item.event === 'ROUTE_RECOMMENDED');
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
            const agentName = stringValue(item.agentName) || stringValue(item.agentId);
            const displayName = stringValue(item.displayName);
            const status = stringValue(item.status) || 'UNKNOWN';
            const summary = stringValue(item.summary) || stringValue(item.reason);
            return {
                key: `agent-${agentName || index}-${status || 'step'}`,
                main: displayName || agentName || 'агент',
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
            <RouteWorkspaceCard routeTrace={routeTrace} messageTaskId={messageTaskId} sessionId={sessionId} />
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
