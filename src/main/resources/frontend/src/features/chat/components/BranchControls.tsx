import React, { FC, useRef } from 'react';
import { ChevronLeft, ChevronRight } from 'lucide-react';
import { useSuperellipse } from '../../../hooks/useSuperellipse';
import containerStyles from '../../../components/SuperellipseContainer.module.css';
import styles from './ChatMessage.module.css';

/**
 * @interface BranchControlsProps
 * @description Пропсы для компонента управления ветвлением.
 */
interface BranchControlsProps {
  /** @param {number} current - Номер текущей активной ветки. */
  current: number;
  /** @param {number} total - Общее количество веток. */
  total: number;
  /** @param {() => void} onPrev - Колбэк для перехода к предыдущей ветке. */
  onPrev: () => void;
  /** @param {() => void} onNext - Колбэк для перехода к следующей ветке. */
  onNext: () => void;
}

/**
 * @description Внутренний компонент кнопки с применением суперэллипса.
 */
const BranchButton: FC<React.ButtonHTMLAttributes<HTMLButtonElement>> = ({ children, ...props }) => {
    const buttonRef = useRef<HTMLButtonElement>(null);
    useSuperellipse(buttonRef);
    return (
        <button ref={buttonRef} className={`${styles.branchButton} ${containerStyles.container}`} {...props}>
            {children}
        </button>
    );
};

/**
 * Презентационный компонент для отображения UI управления ветвлением ответов.
 * @param {BranchControlsProps} props - Пропсы компонента.
 * @returns {React.ReactElement} Отрендеренный компонент.
 */
export const BranchControls: FC<BranchControlsProps> = ({ current, total, onPrev, onNext }) => {
  return (
    <div className={styles.branchControls}>
      <BranchButton
        onClick={onPrev}
        disabled={current <= 1}
        data-tooltip="Предыдущий ответ"
        aria-label="Предыдущий ответ"
      >
        <ChevronLeft size={18} />
      </BranchButton>
      <span className={styles.branchIndicator}>{current} / {total}</span>
      <BranchButton
        onClick={onNext}
        disabled={current >= total}
        data-tooltip="Следующий ответ"
        aria-label="Следующий ответ"
      >
        <ChevronRight size={18} />
      </BranchButton>
    </div>
  );
};
