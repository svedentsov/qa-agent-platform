import React, { FC, useEffect, useState } from 'react';
import { ChevronDown, ChevronRight, BrainCircuit } from 'lucide-react';
import { useStreamingStore } from '../../../state/streamingStore';
import { ThinkingStep } from './ThinkingStep';
import { StatusIndicator } from './StatusIndicator';
import { Message } from '../../../types';
import { WorkflowTraceSummary } from './WorkflowTraceSummary';
import { asTraceArray, mergedDetails, statusLabel, stringValue } from './workflowTracePresentation';
import styles from './ThinkingThoughts.module.css';

interface ThinkingThoughtsProps {
  message: Message;
  sessionId: string;
}

export const ThinkingThoughts: FC<ThinkingThoughtsProps> = ({ message, sessionId }) => {
    const taskState = useStreamingStore((state) => state.activeStreams.get(message.id));
    const [isOpen, setIsOpen] = useState(false);

    const steps = taskState ? taskState.thinkingSteps : (message.thinkingProcess || []);
    const persistedTrace = taskState ? taskState.workflowTrace : (message.workflowTrace || []);
    const traceHasRuntimeStatus = message.runtimeStatus
        ? persistedTrace.some(item => {
            const details = mergedDetails(item.details);
            return stringValue(details.runtimeStatus || details.status) === message.runtimeStatus;
        })
        : false;
    const workflowTrace = message.runtimeStatus && !traceHasRuntimeStatus
        ? [
            ...persistedTrace,
            {
                event: 'agent_runtime_terminal',
                title: `Итог агентского режима: ${statusLabel(message.runtimeStatus)}`,
                details: {
                    status: message.runtimeStatus,
                    runtimeStatus: message.runtimeStatus,
                },
            },
        ]
        : persistedTrace;
    const runId = [...workflowTrace].reverse()
        .map(item => stringValue(mergedDetails(item.details).runId))
        .find(Boolean);
    const isStreaming = !!taskState;
    const hasWorkflowTrace = workflowTrace.length > 0;
    const latestWorkflowTrace = workflowTrace[workflowTrace.length - 1];
    const latestWorkflowSteps = asTraceArray(latestWorkflowTrace?.details?.steps);
    const visibleEventCount = hasWorkflowTrace ? workflowTrace.length : steps.length;

    useEffect(() => {
        if (!isStreaming && steps.length > 0 && !message.error && !hasWorkflowTrace) {
            setIsOpen(false);
        }
    }, [isStreaming, steps.length, message.error, hasWorkflowTrace]);

    if (!isStreaming && steps.length === 0 && !taskState?.statusText && !hasWorkflowTrace) {
        return null;
    }

    const hasThinkingSteps = steps.length > 0;
    const hasDetails = !!taskState?.statusText || hasThinkingSteps || hasWorkflowTrace;
    const showStandaloneThinkingSteps = hasThinkingSteps && !hasWorkflowTrace;
    const isAgentWorkflow = message.interactionMode === 'AGENT' || hasWorkflowTrace;
    const visibleTerminalStatus = !isStreaming && message.runtimeStatus && message.runtimeStatus !== 'COMPLETED'
        ? statusLabel(message.runtimeStatus)
        : null;
    const summaryTitle = isAgentWorkflow
        ? (isStreaming ? 'Выполнение агентского сценария...' : 'Процесс выполнения агентского сценария')
        : hasThinkingSteps
        ? (isStreaming ? 'Цепочка рассуждений...' : 'Процесс рассуждения')
        : (isStreaming ? 'Статус выполнения' : 'Процесс выполнения');

    if (!hasDetails) {
        return null;
    }

    return (
        <div
            className={styles.thinkingContainer}
            data-testid="agent-runtime-trace"
            data-run-id={runId || undefined}
            data-task-id={message.taskId || undefined}
            data-status={message.runtimeStatus || (isStreaming ? 'RUNNING' : undefined)}
        >
            <button
                className={styles.summary}
                onClick={() => setIsOpen(!isOpen)}
                type="button"
                aria-label="Показать трассу агентского режима"
                aria-expanded={isOpen}
            >
                <div className={styles.summaryLeft}>
                    <span className={styles.summaryIconSlot} aria-hidden="true">
                        <BrainCircuit size={16} className={`${styles.summaryIcon} ${isStreaming ? styles.pulseIcon : ''}`} />
                        {isOpen
                            ? <ChevronDown size={16} className={styles.summaryChevron} />
                            : <ChevronRight size={16} className={styles.summaryChevron} />}
                    </span>
                    <span className={styles.summaryTitle}>
                        {summaryTitle}
                    </span>
                </div>
                <div className={styles.summaryMeta}>
                    {hasWorkflowTrace && latestWorkflowSteps.length > 0 && (
                        <span className={styles.stepCount}>{latestWorkflowSteps.length} агентов</span>
                    )}
                    {visibleEventCount > 0 && (
                        <span className={styles.stepCount}>{visibleEventCount} событий</span>
                    )}
                </div>
            </button>

            {visibleTerminalStatus && (
                <div
                    className={styles.runtimeStatusBanner}
                    data-status={message.runtimeStatus}
                    role="status"
                    aria-label={`Статус ответа: ${visibleTerminalStatus}`}
                >
                    Статус: {visibleTerminalStatus}
                </div>
            )}

            {isOpen && hasDetails && (
                <div className={styles.content}>
                    {taskState?.statusText && (
                         <div className={styles.currentStatus}>
                            <StatusIndicator status={taskState.statusText} />
                         </div>
                    )}

                    {showStandaloneThinkingSteps && (
                        <div className={styles.stepsList}>
                            {steps.map((step, idx) => (
                                <ThinkingStep key={`${idx}-${step.name}`} step={step} />
                            ))}
                        </div>
                    )}

                    {hasWorkflowTrace && (
                        <WorkflowTraceSummary
                            trace={workflowTrace}
                            messageTaskId={message.taskId}
                            sessionId={sessionId}
                            isStreaming={isStreaming}
                        />
                    )}
                </div>
            )}
        </div>
    );
};
