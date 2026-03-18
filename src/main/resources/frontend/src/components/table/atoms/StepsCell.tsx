import React from 'react';
import styles from '../styles/Table.module.css';

export interface StepsCellProps {
  count: number;
  testCaseId?: string;
  className?: string;
}

export const StepsCell: React.FC<StepsCellProps> = ({
  count,
  testCaseId,
  className = '',
}) => {
  const handleClick = (e: React.MouseEvent) => {
    e.preventDefault();
    e.stopPropagation();
    if (testCaseId) {
      window.location.href = `/tms/${testCaseId}/edit?tab=steps`;
    }
  };

  if (!testCaseId) {
    return (
      <span className={`${styles.stepsCell} ${className}`}>
        {count}
      </span>
    );
  }

  return (
    <a
      href={`/tms/${testCaseId}/edit?tab=steps`}
      className={`${styles.stepsCellPill} ${className}`}
      onClick={handleClick}
      title="Открыть шаги тест-кейса"
    >
      {count}
    </a>
  );
};

export default StepsCell;
