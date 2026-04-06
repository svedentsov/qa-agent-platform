import React from 'react';
import { ListOrdered, CheckCircle2, Circle, Plus } from 'lucide-react';
import { TestCaseStep } from '../../types';
import styles from './shared.module.css';

interface StepNavigationProps {
  steps: TestCaseStep[];
  activeStepIndex?: number;
  onStepClick?: (index: number) => void;
  onAddStep?: () => void;
  readOnly?: boolean;
  className?: string;
}

export const StepNavigation: React.FC<StepNavigationProps> = ({
  steps,
  activeStepIndex,
  onStepClick,
  onAddStep,
  readOnly = false,
  className,
}) => {
  const getStepSummary = (step: TestCaseStep, index: number): string => {
    if (step.action?.trim()) {
      return step.action.trim().substring(0, 50) + (step.action.length > 50 ? '...' : '');
    }
    return 'Описание шага...';
  };

  const isStepComplete = (step: TestCaseStep): boolean => {
    return !!step.action?.trim() && !!step.expectedResult?.trim();
  };

  const isStepPartial = (step: TestCaseStep): boolean => {
    return !!step.action?.trim() || !!step.expectedResult?.trim();
  };

  return (
    <div className={`${styles.stepNavigation} ${className || ''}`}>
      <div className={styles.stepNavigationHeader}>
        <div className={styles.stepNavigationTitle}>
          <ListOrdered size={16} />
          <span>Оглавление</span>
          <span className={styles.stepCount}>({steps.length})</span>
        </div>
        {!readOnly && onAddStep && (
          <button
            type="button"
            className={styles.stepNavigationAddBtn}
            onClick={onAddStep}
            title="Добавить шаг"
          >
            <Plus size={14} />
          </button>
        )}
      </div>
      
      <nav className={styles.stepNavigationList}>
        {steps.map((step, index) => {
          const isComplete = isStepComplete(step);
          const isPartial = isStepPartial(step);
          const isActive = activeStepIndex === index;
          
          return (
            <button
              key={index}
              type="button"
              className={`${styles.stepNavItem} ${isActive ? styles.stepNavItemActive : ''}`}
              onClick={() => onStepClick?.(index)}
            >
              <span className={styles.stepNavNumber}>{index + 1}</span>
              <span className={styles.stepNavText}>{getStepSummary(step, index)}</span>
              <span className={styles.stepNavStatus}>
                {isComplete ? (
                  <CheckCircle2 size={14} className={styles.stepNavComplete} />
                ) : isPartial ? (
                  <Circle size={14} className={styles.stepNavPartial} />
                ) : null}
              </span>
            </button>
          );
        })}
      </nav>
    </div>
  );
};
