import React, { FC } from 'react';
import { QueryFormationStep } from '../../../types';
import { Modal } from '../../../components/Modal';
import { Bot, Search, ListPlus, CornerDownLeft } from 'lucide-react';
import styles from './QueryFormationSteps.module.css';

/**
 * @interface QueryFormationStepsModalProps
 * @description Пропсы для модального окна, отображающего шаги формирования запроса.
 */
interface QueryFormationStepsModalProps {
  isOpen: boolean;
  onClose: () => void;
  steps: QueryFormationStep[];
}

/**
 * Карта для сопоставления имен шагов конвейера с иконками.
 */
const StepIcons: Record<string, FC<{ size: number }>> = {
  'HyDEAgent': Bot,
  'QueryTransformationAgent': Search,
  'MultiQueryAgent': ListPlus,
  'StepBackQueryAgent': CornerDownLeft,
};

/**
 * Модальное окно для детального просмотра пошаговой истории трансформации RAG-запроса.
 *
 * @param {QueryFormationStepsModalProps} props - Пропсы компонента.
 * @returns {React.ReactElement} Отрендеренный компонент модального окна.
 */
export const QueryFormationStepsModal: FC<QueryFormationStepsModalProps> = ({ isOpen, onClose, steps }) => {
  return (
    <Modal isOpen={isOpen} onClose={onClose} title="Процесс формирования запроса">
      <div className={styles.stepsContainer}>
        {steps.map((step, index) => {
          const Icon = StepIcons[step.stepName] || Bot;
          const result = step.result;

          return (
            <div key={index} className={styles.step}>
              <div className={styles.stepHeader}>
                <div className={styles.stepIcon}><Icon size={14} /></div>
                <h5 className={styles.stepName}>{step.stepName}</h5>
              </div>
              <p className={styles.stepDescription}>{step.description}</p>
              <pre className={styles.stepResult}>
                <code>
                  {Array.isArray(result) ? result.join('\n') : String(result)}
                </code>
              </pre>
            </div>
          );
        })}
      </div>
    </Modal>
  );
};
