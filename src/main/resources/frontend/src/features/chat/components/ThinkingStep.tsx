import React, { FC } from 'react';
import { CheckCircle } from 'lucide-react';
import { ThinkingStep as ThinkingStepType } from '../../../types';
import styles from './ThinkingThoughts.module.css';

interface ThinkingStepProps {
  step: ThinkingStepType;
}

export const ThinkingStep: FC<ThinkingStepProps> = ({ step }) => {
    const isCompleted = step.status === 'COMPLETED';
    return (
        <div className={`${styles.step} ${isCompleted ? styles.completed : ''}`}>
            <div className={styles.stepIcon}>
                {isCompleted ? <CheckCircle size={16} /> : <div className={styles.stepSpinner} />}
            </div>
            <span className={styles.stepName}>{step.name}</span>
        </div>
    );
};
