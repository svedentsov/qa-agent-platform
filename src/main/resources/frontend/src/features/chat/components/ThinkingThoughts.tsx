import React, { FC, useEffect, useState } from 'react';
import { ChevronDown, ChevronRight, BrainCircuit } from 'lucide-react';
import { useStreamingStore } from '../../../state/streamingStore';
import { ThinkingStep } from './ThinkingStep';
import { StatusIndicator } from './StatusIndicator';
import { Message } from '../../../types';
import styles from './ThinkingThoughts.module.css';

interface ThinkingThoughtsProps {
  message: Message;
}

export const ThinkingThoughts: FC<ThinkingThoughtsProps> = ({ message }) => {
    const taskState = useStreamingStore((state) => state.activeStreams.get(message.id));
    const [isOpen, setIsOpen] = useState(true);

    // Определяем источник данных: или активный стрим, или сохраненная история
    const steps = taskState ? taskState.thinkingSteps : (message.thinkingProcess || []);
    const isStreaming = !!taskState;

    // Автоматически сворачиваем при завершении генерации, если нет ошибок
    useEffect(() => {
        if (!isStreaming && steps.length > 0 && !message.error) {
            setIsOpen(false);
        }
    }, [isStreaming, steps.length, message.error]);

    // Если нет шагов и нет активного статуса - не рендерим ничего
    if (!isStreaming && steps.length === 0 && !taskState?.statusText) {
        return null;
    }

    const hasThinkingSteps = steps.length > 0;
    const hasDetails = !!taskState?.statusText || hasThinkingSteps;
    const summaryTitle = hasThinkingSteps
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
                    {hasThinkingSteps && (
                        <span className={styles.stepCount}>{steps.length} шагов</span>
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
                </div>
            )}
        </div>
    );
};
