import React, { useState, useEffect } from 'react';
import {
  PipelineExecution,
  PipelineGenerationRequest,
  EnhancedPipelineRequest,
  PipelineEventType,
  PipelineExecutionEvent
} from '../types';
import {
  runGenerationPipeline,
  runEnhancedPipeline,
  cancelPipelineExecution
} from '../api/testCaseApi';
import { usePipelineEvents } from '../hooks/usePipelineEvents';
import styles from './PipelineRunnerModal.module.css';

interface PipelineRunnerModalProps {
  isOpen: boolean;
  onClose: () => void;
  projectId: string;
  sourceId?: string;
  onPipelineComplete?: (execution: PipelineExecution) => void;
}

type PipelineType = 'simple' | 'enhanced';

export const PipelineRunnerModal: React.FC<PipelineRunnerModalProps> = ({
  isOpen,
  onClose,
  projectId,
  sourceId,
  onPipelineComplete
}) => {
  const [pipelineType, setPipelineType] = useState<PipelineType>('enhanced');
  const [options, setOptions] = useState({
    generateDrafts: true,
    autoApprove: false,
    targetCount: 5,
    includeReview: true,
    includeSimilarityCheck: true,
    includePriorityAnalysis: true
  });
  const [execution, setExecution] = useState<PipelineExecution | null>(null);
  const [isStarting, setIsStarting] = useState(false);
  const [error, setError] = useState<string | null>(null);

  // Подписываемся на SSE события
  const { events, isConnected, clearEvents } = usePipelineEvents({
    executionId: execution?.id,
    onCompleted: (event) => {
      onPipelineComplete?.(execution!);
    },
    onFailed: (event) => {
      setError(event.data?.errorMessage as string || 'Pipeline failed');
    },
    onWaitingApproval: (event) => {
      // Можно показать уведомление о необходимости утверждения
      console.log('Pipeline waiting for approval:', event);
    }
  });

  // Последнее событие для отображения прогресса
  const latestEvent = events[events.length - 1];
  const progress = latestEvent?.progress || 0;

  const handleStartPipeline = async () => {
    setIsStarting(true);
    setError(null);
    clearEvents();

    try {
      let result: PipelineExecution;

      if (pipelineType === 'enhanced') {
        const request: EnhancedPipelineRequest = {
          sourceId,
          includeReview: options.includeReview,
          includeSimilarityCheck: options.includeSimilarityCheck,
          includePriorityAnalysis: options.includePriorityAnalysis
        };
        result = await runEnhancedPipeline(projectId, request);
      } else {
        const request: PipelineGenerationRequest = {
          sourceId,
          options: {
            generateDrafts: options.generateDrafts,
            autoApprove: options.autoApprove,
            targetCount: options.targetCount
          }
        };
        result = await runGenerationPipeline(projectId, request);
      }

      setExecution(result);
    } catch (e) {
      setError(e instanceof Error ? e.message : 'Failed to start pipeline');
    } finally {
      setIsStarting(false);
    }
  };

  const handleCancel = async () => {
    if (!execution?.id) return;

    try {
      await cancelPipelineExecution(execution.id);
      setExecution(prev => prev ? { ...prev, status: 'CANCELLED' } : null);
    } catch (e) {
      setError(e instanceof Error ? e.message : 'Failed to cancel pipeline');
    }
  };

  const handleClose = () => {
    if (execution?.status === 'RUNNING') {
      if (!confirm('Pipeline is still running. Are you sure you want to close?')) {
        return;
      }
    }
    setExecution(null);
    clearEvents();
    setError(null);
    onClose();
  };

  const isRunning = execution?.status === 'RUNNING';
  const isCompleted = execution?.status === 'COMPLETED';
  const isFailed = execution?.status === 'FAILED';
  const isCancelled = execution?.status === 'CANCELLED';

  if (!isOpen) return null;

  return (
    <div className={styles.overlay}>
      <div className={styles.modal}>
        <div className={styles.header}>
          <h2>Запуск генерации тест-кейсов</h2>
          <button className={styles.closeButton} onClick={handleClose}>
            ×
          </button>
        </div>

        <div className={styles.content}>
          {!execution ? (
            <>
              {/* Выбор типа пайплайна */}
              <div className={styles.section}>
                <label className={styles.label}>Тип пайплайна</label>
                <div className={styles.radioGroup}>
                  <label className={styles.radioLabel}>
                    <input
                      type="radio"
                      name="pipelineType"
                      value="enhanced"
                      checked={pipelineType === 'enhanced'}
                      onChange={() => setPipelineType('enhanced')}
                    />
                    <span>Расширенный (с AI-ревью)</span>
                  </label>
                  <label className={styles.radioLabel}>
                    <input
                      type="radio"
                      name="pipelineType"
                      value="simple"
                      checked={pipelineType === 'simple'}
                      onChange={() => setPipelineType('simple')}
                    />
                    <span>Простой</span>
                  </label>
                </div>
              </div>

              {/* Опции расширенного пайплайна */}
              {pipelineType === 'enhanced' && (
                <div className={styles.section}>
                  <label className={styles.label}>Опции</label>
                  <div className={styles.checkboxGroup}>
                    <label className={styles.checkboxLabel}>
                      <input
                        type="checkbox"
                        checked={options.includeReview}
                        onChange={(e) => setOptions(prev => ({
                          ...prev,
                          includeReview: e.target.checked
                        }))}
                      />
                      <span>AI-ревью сгенерированных тест-кейсов</span>
                    </label>
                    <label className={styles.checkboxLabel}>
                      <input
                        type="checkbox"
                        checked={options.includeSimilarityCheck}
                        onChange={(e) => setOptions(prev => ({
                          ...prev,
                          includeSimilarityCheck: e.target.checked
                        }))}
                      />
                      <span>Проверка на дубликаты</span>
                    </label>
                    <label className={styles.checkboxLabel}>
                      <input
                        type="checkbox"
                        checked={options.includePriorityAnalysis}
                        onChange={(e) => setOptions(prev => ({
                          ...prev,
                          includePriorityAnalysis: e.target.checked
                        }))}
                      />
                      <span>Анализ приоритетов</span>
                    </label>
                  </div>
                </div>
              )}

              {/* Опции простого пайплайна */}
              {pipelineType === 'simple' && (
                <div className={styles.section}>
                  <label className={styles.label}>Опции</label>
                  <div className={styles.checkboxGroup}>
                    <label className={styles.checkboxLabel}>
                      <input
                        type="checkbox"
                        checked={options.generateDrafts}
                        onChange={(e) => setOptions(prev => ({
                          ...prev,
                          generateDrafts: e.target.checked
                        }))}
                      />
                      <span>Генерировать черновики</span>
                    </label>
                    <label className={styles.checkboxLabel}>
                      <input
                        type="checkbox"
                        checked={options.autoApprove}
                        onChange={(e) => setOptions(prev => ({
                          ...prev,
                          autoApprove: e.target.checked
                        }))}
                      />
                      <span>Авто-утверждение</span>
                    </label>
                  </div>
                  <div className={styles.inputGroup}>
                    <label className={styles.inputLabel}>
                      Целевое количество тест-кейсов:
                      <input
                        type="number"
                        min="1"
                        max="50"
                        value={options.targetCount}
                        onChange={(e) => setOptions(prev => ({
                          ...prev,
                          targetCount: parseInt(e.target.value) || 5
                        }))}
                        className={styles.numberInput}
                      />
                    </label>
                  </div>
                </div>
              )}

              {error && (
                <div className={styles.error}>{error}</div>
              )}
            </>
          ) : (
            <>
              {/* Прогресс выполнения */}
              <div className={styles.progressSection}>
                <div className={styles.statusHeader}>
                  <span className={`${styles.status} ${styles[execution.status.toLowerCase()]}`}>
                    {execution.status === 'RUNNING' && 'Выполняется'}
                    {execution.status === 'COMPLETED' && 'Завершён'}
                    {execution.status === 'FAILED' && 'Ошибка'}
                    {execution.status === 'CANCELLED' && 'Отменён'}
                  </span>
                  {isConnected && <span className={styles.liveIndicator}>● Live</span>}
                </div>

                <div className={styles.progressBar}>
                  <div
                    className={styles.progressFill}
                    style={{ width: `${progress}%` }}
                  />
                </div>

                {latestEvent && (
                  <div className={styles.stageInfo}>
                    <span className={styles.stageName}>
                      Этап {latestEvent.stage}/{latestEvent.totalStages}: {latestEvent.stageName}
                    </span>
                  </div>
                )}

                {/* История событий */}
                <div className={styles.eventsList}>
                  {events.slice(-5).map((event, index) => (
                    <div key={index} className={styles.eventItem}>
                      <span className={styles.eventType}>{event.type}</span>
                      <span className={styles.eventTime}>
                        {new Date(event.timestamp).toLocaleTimeString()}
                      </span>
                    </div>
                  ))}
                </div>

                {isFailed && error && (
                  <div className={styles.error}>{error}</div>
                )}
              </div>
            </>
          )}
        </div>

        <div className={styles.footer}>
          {!execution ? (
            <>
              <button className={styles.cancelButton} onClick={handleClose}>
                Отмена
              </button>
              <button
                className={styles.startButton}
                onClick={handleStartPipeline}
                disabled={isStarting}
              >
                {isStarting ? 'Запуск...' : 'Запустить'}
              </button>
            </>
          ) : isRunning ? (
            <>
              <button className={styles.cancelButton} onClick={handleClose}>
                Закрыть
              </button>
              <button className={styles.stopButton} onClick={handleCancel}>
                Отменить пайплайн
              </button>
            </>
          ) : (
            <button className={styles.closeButtonFooter} onClick={handleClose}>
              Закрыть
            </button>
          )}
        </div>
      </div>
    </div>
  );
};

export default PipelineRunnerModal;