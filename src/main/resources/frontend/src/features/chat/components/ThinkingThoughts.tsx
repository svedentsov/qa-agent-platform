import React, { FC, useEffect, useState } from 'react';
import { ChevronDown, ChevronRight, BrainCircuit } from 'lucide-react';
import { useStreamingStore } from '../../../state/streamingStore';
import { ThinkingStep } from './ThinkingStep';
import { StatusIndicator } from './StatusIndicator';
import { Message } from '../../../types';
import { WorkflowTraceSummary } from './WorkflowTraceSummary';
import { asTraceArray } from './workflowTracePresentation';
import styles from './ThinkingThoughts.module.css';

interface ThinkingThoughtsProps {
  message: Message;
  sessionId: string;
}

export const ThinkingThoughts: FC<ThinkingThoughtsProps> = ({ message, sessionId }) => {
    const taskState = useStreamingStore((state) => state.activeStreams.get(message.id));
    const [isOpen, setIsOpen] = useState(false);

    const steps = taskState ? taskState.thinkingSteps : (message.thinkingProcess || []);
    const workflowTrace = taskState ? taskState.workflowTrace : (message.workflowTrace || []);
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
                        <WorkflowTraceSummary trace={workflowTrace} messageTaskId={message.taskId} sessionId={sessionId} />
                    )}
                </div>
            )}
        </div>
    );
};
