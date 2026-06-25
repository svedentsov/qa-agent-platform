import React, { FC, useEffect, useState } from 'react';
import { ChevronDown, ChevronRight, BrainCircuit } from 'lucide-react';
import { useStreamingStore } from '../../../state/streamingStore';
import { ThinkingStep } from './ThinkingStep';
import { StatusIndicator } from './StatusIndicator';
import { Message, WorkflowTraceEvent } from '../../../types';
import styles from './ThinkingThoughts.module.css';

interface ThinkingThoughtsProps {
  message: Message;
}

type TraceMap = Record<string, any>;

const asTraceArray = (value: unknown): TraceMap[] => Array.isArray(value)
    ? (value.filter(item => item && typeof item === 'object') as TraceMap[])
    : [];

const statusLabel = (status?: string): string => {
    switch (status) {
        case 'COMPLETED':
            return 'Завершено';
        case 'FAILED':
            return 'Ошибка';
        case 'CANCELLED':
            return 'Отменено';
        case 'RUNNING':
            return 'Выполняется';
        case 'SUCCESS':
            return 'Успешно';
        case 'FAILURE':
            return 'Ошибка';
        default:
            return status || 'Событие';
    }
};

const eventLabel = (event?: string): string => {
    switch (event) {
        case 'workflow_context_retrieved':
            return 'Контекст загружен';
        case 'workflow_completed':
            return 'Сценарий завершен';
        case 'workflow_failed':
            return 'Сценарий завершился ошибкой';
        case 'workflow_cancelled':
            return 'Сценарий отменен';
        case 'workflow_started':
            return 'Сценарий запущен';
        default:
            return event || 'SSE событие';
    }
};

const compactDetails = (details?: Record<string, any>): string | null => {
    if (!details) return null;
    const candidates = [details.message, details.reason, details.errorType, details.status]
        .filter(value => typeof value === 'string' && value.trim())
        .map(String);
    return candidates[0] ?? null;
};

const WorkflowTraceSummary: FC<{ trace: WorkflowTraceEvent[] }> = ({ trace }) => {
    const latest = trace[trace.length - 1];
    const latestDetails = latest?.details ?? {};
    const plan = asTraceArray(latestDetails.plan);
    const workflowSteps = asTraceArray(latestDetails.steps);

    if (trace.length === 0) {
        return null;
    }

    return (
        <div className={styles.traceSummary}>
            <div className={styles.traceSection}>
                <div className={styles.traceSectionTitle}>SSE события</div>
                <div className={styles.traceList}>
                    {trace.map((item, index) => (
                        <div className={styles.traceItem} key={`${item.event || 'event'}-${index}`}>
                            <span className={styles.traceIndex}>{index + 1}</span>
                            <span className={styles.traceMain}>{eventLabel(item.event)}</span>
                            <span className={styles.traceMeta}>{item.message || compactDetails(item.details) || 'получено'}</span>
                        </div>
                    ))}
                </div>
            </div>

            {plan.length > 0 && (
                <div className={styles.traceSection}>
                    <div className={styles.traceSectionTitle}>План</div>
                    <div className={styles.traceList}>
                        {plan.map((item, index) => (
                            <div className={styles.traceItem} key={`${item.stepId || item.agentName || index}`}>
                                <span className={styles.traceIndex}>{index + 1}</span>
                                <span className={styles.traceMain}>{item.agentName || item.stepId || 'агент'}</span>
                                <span className={styles.traceMeta}>
                                    {Array.isArray(item.dependencies) && item.dependencies.length > 0
                                        ? `после ${item.dependencies.join(', ')}`
                                        : 'готов к выполнению'}
                                </span>
                            </div>
                        ))}
                    </div>
                </div>
            )}

            {workflowSteps.length > 0 && (
                <div className={styles.traceSection}>
                    <div className={styles.traceSectionTitle}>Выполнено агентами</div>
                    <div className={styles.traceList}>
                        {workflowSteps.map((item, index) => (
                            <div className={styles.traceItem} key={`${item.agentName || index}-${item.status || 'step'}`}>
                                <span className={styles.statusDot} data-status={item.status || 'UNKNOWN'} />
                                <span className={styles.traceMain}>{item.agentName || 'агент'}</span>
                                <span className={styles.traceMeta}>{item.summary || statusLabel(item.status)}</span>
                            </div>
                        ))}
                    </div>
                </div>
            )}
        </div>
    );
};

export const ThinkingThoughts: FC<ThinkingThoughtsProps> = ({ message }) => {
    const taskState = useStreamingStore((state) => state.activeStreams.get(message.id));
    const [isOpen, setIsOpen] = useState(true);

    // Определяем источник данных: или активный стрим, или сохраненная история
    const steps = taskState ? taskState.thinkingSteps : (message.thinkingProcess || []);
    const workflowTrace = taskState ? taskState.workflowTrace : (message.workflowTrace || []);
    const isStreaming = !!taskState;
    const hasWorkflowTrace = workflowTrace.length > 0;
    const latestWorkflowTrace = workflowTrace[workflowTrace.length - 1];
    const latestWorkflowSteps = asTraceArray(latestWorkflowTrace?.details?.steps);

    // Автоматически сворачиваем при завершении генерации, если нет ошибок
    useEffect(() => {
        if (!isStreaming && steps.length > 0 && !message.error && !hasWorkflowTrace) {
            setIsOpen(false);
        }
    }, [isStreaming, steps.length, message.error, hasWorkflowTrace]);

    // Если нет шагов и нет активного статуса - не рендерим ничего
    if (!isStreaming && steps.length === 0 && !taskState?.statusText && !hasWorkflowTrace) {
        return null;
    }

    const hasThinkingSteps = steps.length > 0;
    const hasDetails = !!taskState?.statusText || hasThinkingSteps || hasWorkflowTrace;
    const isAgentWorkflow = message.interactionMode === 'AGENT' || hasWorkflowTrace;
    const summaryTitle = isAgentWorkflow
        ? (isStreaming ? 'Выполнение агентского сценария...' : 'Процесс выполнения агентского сценария')
        : hasThinkingSteps
        ? (isStreaming ? 'Цепочка рассуждений...' : 'Процесс рассуждения')
        : (isStreaming ? 'Статус выполнения' : 'Процесс выполнения');

    if (!hasDetails) {
        return null;
    }

    return (
        <div className={styles.thinkingContainer}>
            <button
                className={styles.summary}
                onClick={() => setIsOpen(!isOpen)}
                type="button"
            >
                <div className={styles.summaryLeft}>
                    {isOpen ? <ChevronDown size={16} /> : <ChevronRight size={16} />}
                    <BrainCircuit size={16} className={isStreaming ? styles.pulseIcon : ''} />
                    <span className={styles.summaryTitle}>
                        {summaryTitle}
                    </span>
                </div>
                <div className={styles.summaryMeta}>
                    {hasWorkflowTrace && latestWorkflowSteps.length > 0 && (
                        <span className={styles.stepCount}>{latestWorkflowSteps.length} агентов</span>
                    )}
                    {hasThinkingSteps && (
                        <span className={styles.stepCount}>{steps.length} событий</span>
                    )}
                </div>
            </button>

            {isOpen && hasDetails && (
                <div className={styles.content}>
                    {taskState?.statusText && (
                         <div className={styles.currentStatus}>
                            <StatusIndicator status={taskState.statusText} />
                         </div>
                    )}

                    {hasThinkingSteps && (
                        <div className={styles.stepsList}>
                            {steps.map((step, idx) => (
                                <ThinkingStep key={`${idx}-${step.name}`} step={step} />
                            ))}
                        </div>
                    )}

                    {hasWorkflowTrace && (
                        <WorkflowTraceSummary trace={workflowTrace} />
                    )}
                </div>
            )}
        </div>
    );
};
