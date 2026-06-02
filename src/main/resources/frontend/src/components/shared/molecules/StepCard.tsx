import React, { useRef, useEffect, useCallback } from 'react';
import { Trash2, ArrowUp, ArrowDown, Copy, Plus } from 'lucide-react';
import styles from './StepCard.module.css';

export interface StepCardProps {
  /** Номер шага (начиная с 1) */
  stepNumber: number;
  /** Описание шага */
  step: string;
  /** Тестовые данные */
  testData?: string;
  /** Ожидаемый результат */
  expectedResult?: string;
  /** Callback при изменении поля */
  onFieldChange?: (field: 'step' | 'action' | 'testData' | 'expectedResult', value: string) => void;
  /** Callback при удалении шага */
  onRemove?: () => void;
  /** Callback при перемещении вверх */
  onMoveUp?: () => void;
  /** Callback при перемещении вниз */
  onMoveDown?: () => void;
  /** Callback при копировании шага */
  onCopy?: () => void;
  /** Callback при добавлении шага после текущего */
  onAddAfter?: () => void;
  /** Является ли первым шагом */
  isFirst?: boolean;
  /** Является ли последним шагом */
  isLast?: boolean;
  /** Режим только для чтения */
  readOnly?: boolean;
  /** Показывать кнопки действий */
  showActions?: boolean;
  /** Дополнительный className */
  className?: string;
  /** ID для прокрутки */
  id?: string;
}

/**
 * Молекула: StepCard
 * Карточка шага тест-кейса с полями ввода и кнопками действий
 */
export const StepCard: React.FC<StepCardProps> = ({
  stepNumber,
  step,
  testData,
  expectedResult,
  onFieldChange,
  onRemove,
  onMoveUp,
  onMoveDown,
  onCopy,
  onAddAfter,
  isFirst = false,
  isLast = false,
  readOnly = false,
  showActions = true,
  className,
  id,
}) => {
  // Refs для textarea
  const stepTextareaRef = useRef<HTMLTextAreaElement | null>(null);
  const testDataTextareaRef = useRef<HTMLTextAreaElement | null>(null);
  const expectedResultTextareaRef = useRef<HTMLTextAreaElement | null>(null);

  // Авто-ресайз textarea
  const resizeTextarea = useCallback((ref: HTMLTextAreaElement | null) => {
    if (ref) {
      ref.style.height = 'auto';
      ref.style.height = `${ref.scrollHeight}px`;
    }
  }, []);

  // Авто-ресайз при изменении значений
  useEffect(() => {
    resizeTextarea(stepTextareaRef.current);
    resizeTextarea(testDataTextareaRef.current);
    resizeTextarea(expectedResultTextareaRef.current);
  }, [step, testData, expectedResult, resizeTextarea]);

  // Обработчик ввода с авто-ресайзом
  const handleTextareaInput = (e: React.FormEvent<HTMLTextAreaElement>) => {
    const textarea = e.currentTarget;
    textarea.style.height = 'auto';
    textarea.style.height = `${textarea.scrollHeight}px`;
  };

  // Обработчики изменений
  const handleStepChange = (e: React.ChangeEvent<HTMLTextAreaElement>) => {
    onFieldChange?.('step', e.target.value);
  };

  const handleTestDataChange = (e: React.ChangeEvent<HTMLTextAreaElement>) => {
    onFieldChange?.('testData', e.target.value);
  };

  const handleExpectedResultChange = (e: React.ChangeEvent<HTMLTextAreaElement>) => {
    onFieldChange?.('expectedResult', e.target.value);
  };

  return (
    <div id={id} className={`${styles.stepItemCard} ${className || ''}`}>
      {/* Номер шага в правом нижнем углу */}
      <div className={styles.stepNumberPill}>
        Шаг {stepNumber}
      </div>

      {/* Контент шага */}
      <div className={styles.stepItemContent}>
        {/* Описание шага */}
        <div className={styles.stepItemGroup}>
          <textarea
            ref={stepTextareaRef}
            className={styles.stepItemTitle}
            value={step}
            onChange={handleStepChange}
            onInput={handleTextareaInput}
            placeholder="Описание шага..."
            disabled={readOnly}
            readOnly={readOnly}
            rows={1}
          />
        </div>

        {/* Тестовые данные */}
        <div className={styles.stepItemGroup}>
          <label className={styles.stepItemLabel}>Тестовые данные</label>
          <textarea
            ref={testDataTextareaRef}
            className={styles.stepItemDescription}
            value={testData || ''}
            onChange={handleTestDataChange}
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
            ref={expectedResultTextareaRef}
            className={styles.stepItemDescription}
            value={expectedResult || ''}
            onChange={handleExpectedResultChange}
            onInput={handleTextareaInput}
            placeholder="Что должно произойти..."
            disabled={readOnly}
            readOnly={readOnly}
            rows={1}
          />
        </div>
      </div>

      {/* Действия с шагом */}
      {showActions && !readOnly && (
        <div className={styles.stepItemActions}>
          <button
            type="button"
            className={styles.stepActionBtn}
            onClick={onAddAfter}
            data-tooltip="Добавить шаг"
          >
            <Plus size={14} />
          </button>
          <button
            type="button"
            className={styles.stepActionBtn}
            onClick={onMoveUp}
            disabled={isFirst}
            data-tooltip="Вверх"
          >
            <ArrowUp size={14} />
          </button>
          <button
            type="button"
            className={styles.stepActionBtn}
            onClick={onMoveDown}
            disabled={isLast}
            data-tooltip="Вниз"
          >
            <ArrowDown size={14} />
          </button>
          <button
            type="button"
            className={styles.stepActionBtn}
            onClick={onCopy}
            data-tooltip="Копировать"
          >
            <Copy size={14} />
          </button>
          <button
            type="button"
            className={`${styles.stepActionBtn} ${styles.stepActionBtnDanger}`}
            onClick={onRemove}
            data-tooltip="Удалить"
          >
            <Trash2 size={14} />
          </button>
        </div>
      )}
    </div>
  );
};

export default StepCard;
