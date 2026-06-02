import React from 'react';
import { Plus } from 'lucide-react';
import { TestCaseStep } from '../../types';
import { StepCard } from '../../../../components/shared/molecules';
import styles from './shared.module.css';

interface StepsEditorProps {
  steps: TestCaseStep[];
  onStepChange: (index: number, field: keyof TestCaseStep, value: string) => void;
  onRemoveStep: (index: number) => void;
  onMoveStep: (index: number, direction: 'up' | 'down') => void;
  onCopyStep?: (index: number) => void;
  onAddStep?: () => void;
  onAddStepAfter?: (index: number) => void;
  readOnly?: boolean;
  error?: string;
  className?: string;
}

export const StepsEditor: React.FC<StepsEditorProps> = ({
  steps,
  onStepChange,
  onRemoveStep,
  onMoveStep,
  onCopyStep,
  onAddStep,
  onAddStepAfter,
  readOnly = false,
  error,
  className,
}) => {
  // Обработчик изменения поля шага
  const handleFieldChange = (index: number, field: 'step' | 'action' | 'testData' | 'expectedResult', value: string) => {
    // Маппинг полей StepCard -> TestCaseStep
    const fieldMapping: Record<'step' | 'action' | 'testData' | 'expectedResult', keyof TestCaseStep> = {
      step: 'action',
      action: 'action',
      testData: 'testData',
      expectedResult: 'expectedResult',
    };
    onStepChange(index, fieldMapping[field], value);
  };

  return (
    <section className={`${className || ''}`}>
      {error && <span className={styles.fieldError}>{error}</span>}

      <div className={styles.stepsList}>
        {steps.map((step, index) => (
          <StepCard
            key={index}
            id={`step-card-${index}`}
            stepNumber={index + 1}
            step={step.action}
            testData={step.testData}
            expectedResult={step.expectedResult}
            onFieldChange={(field, value) => handleFieldChange(index, field, value)}
            onRemove={() => onRemoveStep(index)}
            onMoveUp={() => onMoveStep(index, 'up')}
            onMoveDown={() => onMoveStep(index, 'down')}
            onCopy={() => onCopyStep?.(index)}
            onAddAfter={() => onAddStepAfter?.(index)}
            isFirst={index === 0}
            isLast={index === steps.length - 1}
            readOnly={readOnly}
            showActions={true}
          />
        ))}

        {/* Кнопка добавления шага */}
        {!readOnly && onAddStep && (
          <button
            type="button"
            className={styles.stepsAddButton}
            onClick={onAddStep}
          >
            <Plus size={16} />
            Добавить шаг
          </button>
        )}
      </div>
    </section>
  );
};
