import React from 'react';
import {
  FiLoader, FiCheck, FiX, FiAlertTriangle, FiClock,
  FiPlay, FiPause, FiRefreshCw
} from 'react-icons/fi';
import styles from './AgentExecutionProgress.module.css';

export type ExecutionStatus = 'pending' | 'running' | 'success' | 'error' | 'cancelled';

export interface ProgressStep {
  id: string;
  name: string;
  status: ExecutionStatus;
  message?: string;
  startedAt?: string;
  completedAt?: string;
  progress?: number; // 0-100
}

export interface AgentExecutionProgressProps {
  agentName: string;
  agentIcon?: React.ReactNode;
  status: ExecutionStatus;
  currentStep?: string;
  steps?: ProgressStep[];
  progress?: number; // 0-100
  message?: string;
  startedAt?: string;
  completedAt?: string;
  duration?: number; // milliseconds
  error?: string;
  onCancel?: () => void;
  onRetry?: () => void;
}

const getStatusIcon = (status: ExecutionStatus) => {
  switch (status) {
    case 'pending': return <FiClock className={`${styles.statusIcon} ${styles.pending}`} />;
    case 'running': return <FiLoader className={`${styles.statusIcon} ${styles.running}`} />;
    case 'success': return <FiCheck className={`${styles.statusIcon} ${styles.success}`} />;
    case 'error': return <FiX className={`${styles.statusIcon} ${styles.error}`} />;
    case 'cancelled': return <FiAlertTriangle className={`${styles.statusIcon} ${styles.cancelled}`} />;
    default: return null;
  }
};

const getStatusLabel = (status: ExecutionStatus): string => {
  switch (status) {
    case 'pending': return 'Ожидание';
    case 'running': return 'Выполнение';
    case 'success': return 'Завершено';
    case 'error': return 'Ошибка';
    case 'cancelled': return 'Отменено';
    default: return status;
  }
};

const formatDuration = (ms: number): string => {
  if (ms < 1000) return `${ms}мс`;
  if (ms < 60000) return `${(ms / 1000).toFixed(1)}с`;
  return `${Math.floor(ms / 60000)}м ${Math.floor((ms % 60000) / 1000)}с`;
};

export const AgentExecutionProgress: React.FC<AgentExecutionProgressProps> = ({
  agentName,
  agentIcon,
  status,
  currentStep,
  steps = [],
  progress = 0,
  message,
  startedAt,
  completedAt,
  duration,
  error,
  onCancel,
  onRetry
}) => {
  const isRunning = status === 'running';
  const isCompleted = status === 'success' || status === 'error' || status === 'cancelled';

  return (
    <div className={`${styles.container} ${styles[status]}`}>
      {/* Header */}
      <div className={styles.header}>
        <div className={styles.agentInfo}>
          {agentIcon && <span className={styles.agentIcon}>{agentIcon}</span>}
          <div className={styles.agentDetails}>
            <h4 className={styles.agentName}>{agentName}</h4>
            <span className={styles.statusLabel}>
              {getStatusIcon(status)}
              {getStatusLabel(status)}
            </span>
          </div>
        </div>
        <div className={styles.actions}>
          {isRunning && onCancel && (
            <button className={styles.actionButton} onClick={onCancel} title="Отменить">
              <FiPause />
            </button>
          )}
          {status === 'error' && onRetry && (
            <button className={styles.actionButton} onClick={onRetry} title="Повторить">
              <FiRefreshCw />
            </button>
          )}
        </div>
      </div>

      {/* Progress Bar */}
      {(isRunning || (isCompleted && progress > 0)) && (
        <div className={styles.progressSection}>
          <div className={styles.progressBar}>
            <div 
              className={`${styles.progressFill} ${styles[status]}`}
              style={{ width: `${Math.min(progress, 100)}%` }}
            />
          </div>
          <span className={styles.progressText}>{Math.round(progress)}%</span>
        </div>
      )}

      {/* Current Step */}
      {currentStep && isRunning && (
        <div className={styles.currentStep}>
          <FiPlay className={styles.stepIcon} />
          <span>{currentStep}</span>
        </div>
      )}

      {/* Message */}
      {message && (
        <div className={`${styles.message} ${styles[status]}`}>
          {message}
        </div>
      )}

      {/* Error */}
      {error && (
        <div className={styles.errorSection}>
          <FiAlertTriangle className={styles.errorIcon} />
          <span>{error}</span>
        </div>
      )}

      {/* Steps Timeline */}
      {steps.length > 0 && (
        <div className={styles.stepsTimeline}>
          {steps.map((step, index) => (
            <div 
              key={step.id} 
              className={`${styles.timelineStep} ${styles[step.status]}`}
            >
              <div className={styles.timelineMarker}>
                {step.status === 'success' && <FiCheck />}
                {step.status === 'error' && <FiX />}
                {step.status === 'running' && <FiLoader className={styles.spinning} />}
                {step.status === 'pending' && <span>{index + 1}</span>}
              </div>
              <div className={styles.timelineContent}>
                <span className={styles.timelineName}>{step.name}</span>
                {step.message && (
                  <span className={styles.timelineMessage}>{step.message}</span>
                )}
                {step.status === 'running' && step.progress !== undefined && (
                  <div className={styles.stepProgress}>
                    <div className={styles.stepProgressBar}>
                      <div 
                        className={styles.stepProgressFill}
                        style={{ width: `${step.progress}%` }}
                      />
                    </div>
                    <span>{step.progress}%</span>
                  </div>
                )}
              </div>
            </div>
          ))}
        </div>
      )}

      {/* Footer */}
      {(startedAt || duration) && (
        <div className={styles.footer}>
          {startedAt && (
            <span className={styles.timeInfo}>
              <FiClock />
              Начало: {new Date(startedAt).toLocaleTimeString()}
            </span>
          )}
          {duration && (
            <span className={styles.timeInfo}>
              ⏱ {formatDuration(duration)}
            </span>
          )}
        </div>
      )}
    </div>
  );
};

export default AgentExecutionProgress;