import React, { useRef, useEffect } from 'react';
import { Trash2, ArrowUp, ArrowDown, Copy, Plus } from 'lucide-react';
import { TestCaseStep } from '../../types';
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
  // Refs для textarea
  const stepTextareaRefs = useRef<(HTMLTextAreaElement | null)[]>([]);
  const testDataTextareaRefs = useRef<(HTMLTextAreaElement | null)[]>([]);
  const expectedResultTextareaRefs = useRef<(HTMLTextAreaElement | null)[]>([]);

  // Авто-ресайз при изменении значений
  useEffect(() => {
    const resizeTextarea = (ref: HTMLTextAreaElement | null) => {
      if (ref) {
        ref.style.height = 'auto';
        ref.style.height = `${ref.scrollHeight}px`;
      }
    };

    steps.forEach((_, index) => {
      resizeTextarea(stepTextareaRefs.current[index]);
      resizeTextarea(testDataTextareaRefs.current[index]);
      resizeTextarea(expectedResultTextareaRefs.current[index]);
    });
  }, [steps]);

  // Обработчик ввода с авто-ресайзом
  const handleTextareaInput = (e: React.FormEvent<HTMLTextAreaElement>) => {
    const textarea = e.currentTarget;
    textarea.style.height = 'auto';
    textarea.style.height = `${textarea.scrollHeight}px`;
  };

  return (
    <section className={`${className || ''}`}>
      {error && <span className={styles.fieldError}>{error}</span>}

      <div className={styles.stepsList}>
        {steps.map((step, index) => (
          <div key={index} id={`step-card-${index}`} className={styles.stepItemCard}>
            {/* Номер шага в правом нижнем углу */}
            <div className={styles.stepNumberPill}>
              Шаг {index + 1}
            </div>
            {/* Контент шага */}
            <div className={styles.stepItemContent}>
              {/* Описание шага */}
              <div className={styles.stepItemGroup}>
                <textarea
                  id={`step-${index}`}
                  ref={(el) => { stepTextareaRefs.current[index] = el; }}
                  className={styles.stepItemTitle}
                  value={step.step}
                  onChange={(e) => onStepChange(index, 'step', e.target.value)}
                  onInput={handleTextareaInput}
                  placeholder="Описание шага..."
                  disabled={readOnly}
                  readOnly={readOnly}
                  rows={1}
                />
              </div>

              {/* Тестовые данные (если есть) */}
              <div className={styles.stepItemGroup}>
                <label className={styles.stepItemLabel}>Тестовые данные</label>
                <textarea
                  id={`testdata-${index}`}
                  ref={(el) => { testDataTextareaRefs.current[index] = el; }}
                  className={styles.stepItemDescription}
                  value={step.testData || ''}
                  onChange={(e) => onStepChange(index, 'testData', e.target.value)}
                  onInput={handleTextareaInput}
                  placeholder="Вводимые значения..."
                  disabled={readOnly}
                  readOnly={readOnly}
                  rows={1}
                />
              </div>

              {/* Ожидаемый результат */}
              <div className={styles.stepItemGroup}>
                <label className={styles.stepItemLabel}>Ожидаемый результат</label>
                <textarea
                  id={`expected-${index}`}
                  ref={(el) => { expectedResultTextareaRefs.current[index] = el; }}
                  className={styles.stepItemDescription}
                  value={step.expectedResult || ''}
                  onChange={(e) => onStepChange(index, 'expectedResult', e.target.value)}
                  onInput={handleTextareaInput}
                  placeholder="Что должно произойти..."
                  disabled={readOnly}
                  readOnly={readOnly}
                  rows={1}
                />
              </div>
            </div>

            {/* Действия с шагом */}
            {!readOnly && (
              <div className={styles.stepItemActions}>
                <button
                  type="button"
                  className={styles.stepActionBtn}
                  onClick={() => onAddStepAfter?.(index)}
                  data-tooltip="Добавить шаг"
                >
                  <Plus size={14} />
                </button>
                <button
                  type="button"
                  className={styles.stepActionBtn}
                  onClick={() => onMoveStep(index, 'up')}
                  disabled={index === 0}
                  data-tooltip="Вверх"
                >
                  <ArrowUp size={14} />
                </button>
                <button
                  type="button"
                  className={styles.stepActionBtn}
                  onClick={() => onMoveStep(index, 'down')}
                  disabled={index === steps.length - 1}
                  data-tooltip="Вниз"
                >
                  <ArrowDown size={14} />
                </button>
                <button
                  type="button"
                  className={styles.stepActionBtn}
                  onClick={() => onCopyStep?.(index)}
                  data-tooltip="Копировать"
                >
                  <Copy size={14} />
                </button>
                <button
                  type="button"
                  className={`${styles.stepActionBtn} ${styles.stepActionBtnDanger}`}
                  onClick={() => onRemoveStep(index)}
                  data-tooltip="Удалить"
                >
                  <Trash2 size={14} />
                </button>
              </div>
            )}
          </div>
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
