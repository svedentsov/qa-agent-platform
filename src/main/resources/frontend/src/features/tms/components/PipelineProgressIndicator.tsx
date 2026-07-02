import React, { useEffect, useState } from 'react';
import { Check, Circle, Loader2, X, AlertTriangle } from 'lucide-react';
import { usePipelineEvents } from '../hooks';
import styles from './PipelineProgressIndicator.module.css';

interface Stage {
  id: string;
  name: string;
  status: 'pending' | 'running' | 'completed' | 'failed';
}

interface PipelineProgressIndicatorProps {
  executionId: string;
  pipelineName: string;
  initialStages?: Stage[];
  onComplete?: () => void;
  onFail?: (error: string) => void;
  showPercentage?: boolean;
  compact?: boolean;
}

export const PipelineProgressIndicator: React.FC<PipelineProgressIndicatorProps> = ({
  executionId,
  pipelineName,
  initialStages = [],
  onComplete,
  onFail,
  showPercentage = true,
  compact = false,
}) => {
  const [stages, setStages] = useState<Stage[]>(initialStages);
  const [progress, setProgress] = useState(0);
  const [currentStageName, setCurrentStageName] = useState<string>('');
  const [isComplete, setIsComplete] = useState(false);
  const [isFailed, setIsFailed] = useState(false);
  const [errorMessage, setErrorMessage] = useState<string>('');

  // Подписываемся на события потока
  const { events, isConnected } = usePipelineEvents({
    executionId,
    onEvent: (event) => {
      // Обновляем прогресс
      if (event.progress !== undefined) {
        setProgress(event.progress);
      }
      
      // Обновляем текущий этап
      if (event.stageName) {
        setCurrentStageName(event.stageName);
      }
      
      // Обновляем статусы этапов
      if (event.type === 'STAGE_STARTED') {
        setStages(prev => prev.map(s => 
          s.name === event.stageName 
            ? { ...s, status: 'running' as const }
            : s
        ));
      } else if (event.type === 'STAGE_COMPLETED') {
        setStages(prev => prev.map(s => 
          s.name === event.stageName 
            ? { ...s, status: 'completed' as const }
            : s
        ));
      }
    },
    onCompleted: () => {
      setIsComplete(true);
      setProgress(100);
      setStages(prev => prev.map(s => ({ ...s, status: 'completed' as const })));
      onComplete?.();
    },
    onFailed: (event) => {
      setIsFailed(true);
      const error = (event.data?.error as string) || 'Ошибка выполнения';
      setErrorMessage(error);
      onFail?.(error);
    },
  });

  // Вычисляем общий статус
  const getStatus = (): 'pending' | 'running' | 'completed' | 'failed' => {
    if (isFailed) return 'failed';
    if (isComplete) return 'completed';
    if (progress > 0 || stages.some(s => s.status === 'running')) return 'running';
    return 'pending';
  };

  const status = getStatus();

  // Рендер иконки статуса
  const renderStatusIcon = (stageStatus: Stage['status']) => {
    switch (stageStatus) {
      case 'completed':
        return <Check size={16} className={styles.iconCompleted} />;
      case 'running':
        return <Loader2 size={16} className={styles.iconRunning} />;
      case 'failed':
        return <X size={16} className={styles.iconFailed} />;
      default:
        return <Circle size={16} className={styles.iconPending} />;
    }
  };

  // Компактный режим
  if (compact) {
    return (
      <div className={`${styles.compactContainer} ${styles[`status-${status}`]}`}>
        <div className={styles.compactHeader}>
          {status === 'running' && <Loader2 size={14} className={styles.spinning} />}
          {status === 'completed' && <Check size={14} />}
          {status === 'failed' && <AlertTriangle size={14} />}
          <span className={styles.compactTitle}>{pipelineName}</span>
          {showPercentage && <span className={styles.compactProgress}>{Math.round(progress)}%</span>}
        </div>
        <div className={styles.compactBar}>
          <div 
            className={styles.compactBarFill} 
            style={{ width: `${progress}%` }}
          />
        </div>
      </div>
    );
  }

  return (
    <div className={`${styles.container} ${styles[`status-${status}`]}`}>
      {/* Заголовок */}
      <div className={styles.header}>
        <h4 className={styles.title}>{pipelineName}</h4>
        <div className={styles.connectionStatus}>
          {isConnected ? (
            <span className={styles.connected}>● Подключено</span>
          ) : (
            <span className={styles.disconnected}>○ Отключено</span>
          )}
        </div>
      </div>

      {/* Прогресс бар */}
      <div className={styles.progressBar}>
        <div 
          className={`${styles.progressFill} ${isFailed ? styles.progressFailed : ''}`}
          style={{ width: `${progress}%` }}
        />
        {showPercentage && (
          <span className={styles.progressText}>{Math.round(progress)}%</span>
        )}
      </div>

      {/* Текущий этап */}
      {currentStageName && status === 'running' && (
        <div className={styles.currentStage}>
          <Loader2 size={14} className={styles.spinning} />
          <span>{currentStageName}</span>
        </div>
      )}

      {/* Список этапов */}
      {stages.length > 0 && (
        <div className={styles.stagesList}>
          {stages.map((stage, index) => (
            <div 
              key={stage.id || index}
              className={`${styles.stageItem} ${styles[`stage-${stage.status}`]}`}
            >
              {renderStatusIcon(stage.status)}
              <span className={styles.stageName}>{stage.name}</span>
            </div>
          ))}
        </div>
      )}

      {/* Сообщение об ошибке */}
      {isFailed && errorMessage && (
        <div className={styles.errorMessage}>
          <AlertTriangle size={16} />
          <span>{errorMessage}</span>
        </div>
      )}

      {/* Сообщение о завершении */}
      {isComplete && (
        <div className={styles.successMessage}>
          <Check size={16} />
          <span>Пайплайн успешно завершён</span>
        </div>
      )}
    </div>
  );
};

export default PipelineProgressIndicator;
