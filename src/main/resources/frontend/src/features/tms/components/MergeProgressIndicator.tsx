import React from 'react';
import { Loader2, CheckCircle2, FileSearch, GitMerge, Brain, Sparkles } from 'lucide-react';
import styles from './MergeProgressIndicator.module.css';

export type MergeStageType = 
  | 'LOADING_TEST_CASES'
  | 'ANALYZING_CONTENT'
  | 'GENERATING_MERGE'
  | 'COMPLETED';

export interface MergeProgressProps {
  stage: MergeStageType;
  progress: number;
  message: string;
}

const STAGES: MergeStageType[] = [
  'LOADING_TEST_CASES',
  'ANALYZING_CONTENT',
  'GENERATING_MERGE',
  'COMPLETED'
];

const STAGE_LABELS: Record<MergeStageType, string> = {
  'LOADING_TEST_CASES': 'Загрузка тест-кейсов',
  'ANALYZING_CONTENT': 'Анализ содержимого',
  'GENERATING_MERGE': 'Генерация объединения',
  'COMPLETED': 'Завершено'
};

const STAGE_ICONS: Record<MergeStageType, React.ReactNode> = {
  'LOADING_TEST_CASES': <FileSearch size={20} />,
  'ANALYZING_CONTENT': <Brain size={20} />,
  'GENERATING_MERGE': <Sparkles size={20} />,
  'COMPLETED': <CheckCircle2 size={20} />
};

export const MergeProgressIndicator: React.FC<MergeProgressProps> = ({
  stage,
  progress,
  message
}) => {
  const currentStageIndex = STAGES.indexOf(stage);

  return (
    <div className={styles.container}>
      <div className={styles.stagesContainer}>
        {STAGES.map((s, index) => {
          const isCompleted = index < currentStageIndex;
          const isCurrent = index === currentStageIndex && stage !== 'COMPLETED';
          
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
                  STAGE_ICONS[s]
                )}
              </div>
              <span className={styles.stageLabel}>{STAGE_LABELS[s]}</span>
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

      <div className={styles.animationContainer}>
        <div className={styles.pulseRing}></div>
        <GitMerge size={32} className={styles.mergeIcon} />
      </div>
    </div>
  );
};

export default MergeProgressIndicator;