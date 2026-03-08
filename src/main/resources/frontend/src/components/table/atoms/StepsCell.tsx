import React from 'react';
import styles from '../styles/Table.module.css';

export interface StepsCellProps {
  count: number;
  className?: string;
}

export const StepsCell: React.FC<StepsCellProps> = ({
  count,
  className = '',
}) => {
  return (
    <span className={`${styles.stepsCell} ${className}`}>
      {count}
    </span>
  );
};

export default StepsCell;