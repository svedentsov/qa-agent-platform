import React from 'react';
import { Loader2, CheckCircle2, FileSearch, GitCompare, Brain } from 'lucide-react';
import { ScanStageType, ScanStage, ScanStageLabels, DuplicatePair } from '../types';
import styles from './DuplicateScanProgress.module.css';

interface DuplicateScanProgressProps {
  stage: ScanStageType;
  progress: number;
  message: string;
  foundDuplicates: DuplicatePair[];
  isComplete?: boolean;
}

const stageIcons: Record<ScanStageType, React.ReactNode> = {
  [ScanStage.LOADING_TEST_CASES]: <FileSearch size={20} />,
  [ScanStage.CALCULATING_SIMILARITY]: <GitCompare size={20} />,
  [ScanStage.ANALYZING_PAIRS]: <Brain size={20} />,
  [ScanStage.COMPLETED]: <CheckCircle2 size={20} />
};

export const DuplicateScanProgress: React.FC<DuplicateScanProgressProps> = ({
  stage,
  progress,
  message,
  foundDuplicates,
  isComplete = false
}) => {
  const stages = [
    ScanStage.LOADING_TEST_CASES,
    ScanStage.CALCULATING_SIMILARITY,
    ScanStage.ANALYZING_PAIRS,
    ScanStage.COMPLETED
  ];

  const currentStageIndex = stages.indexOf(stage);

  return (
    <div className={styles.container}>
      <div className={styles.stagesContainer}>
        {stages.map((s, index) => {
          const isCompleted = index < currentStageIndex || isComplete;
          const isCurrent = index === currentStageIndex && !isComplete;
          
          return (
            <div 
              key={s}
              className={`${styles.stage} ${isCompleted ? styles.completed : ''} ${isCurrent ? styles.current : ''}`}
            >
              <div className={styles.stageIcon}>
                {isCurrent ? (
                  <Loader2 size={20} className={styles.spinning} />
                ) : isCompleted ? (
                  <CheckCircle2 size={20} />
                ) : (
                  stageIcons[s]
                )}
              </div>
              <span className={styles.stageLabel}>{ScanStageLabels[s]}</span>
            </div>
          );
        })}
      </div>

      <div className={styles.progressSection}>
        <div className={styles.progressBar}>
          <div 
            className={styles.progressFill} 
            style={{ width: `${Math.min(progress, 100)}%` }}
          />
        </div>
        <span className={styles.progressText}>{Math.round(progress)}%</span>
      </div>

      <p className={styles.message}>{message}</p>

      {foundDuplicates.length > 0 && (
        <div className={styles.duplicatesPreview}>
          <span className={styles.duplicatesCount}>
            Найдено дубликатов: {foundDuplicates.length}
          </span>
        </div>
      )}
    </div>
  );
};