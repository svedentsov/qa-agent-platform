import React, { FC } from 'react';
import { ChevronLeft, ChevronRight } from 'lucide-react';
import styles from './ChatMessage.module.css';

interface BranchControlsProps {
  current: number;
  total: number;
  onPrev: () => void;
  onNext: () => void;
}

export const BranchControls: FC<BranchControlsProps> = ({ current, total, onPrev, onNext }) => {
  return (
    <div className={styles.branchControls}>
      <button
        type="button"
        onClick={onPrev}
        disabled={current <= 1}
        data-button-height="auto"
        data-button-width="auto"
        data-tooltip="Предыдущий ответ"
        aria-label="Предыдущий ответ"
        className={styles.branchButton}
      >
        <ChevronLeft size={18} />
      </button>
      <span className={styles.branchIndicator}>{current} / {total}</span>
      <button
        type="button"
        onClick={onNext}
        disabled={current >= total}
        data-button-height="auto"
        data-button-width="auto"
        data-tooltip="Следующий ответ"
        aria-label="Следующий ответ"
        className={styles.branchButton}
      >
        <ChevronRight size={18} />
      </button>
    </div>
  );
};
