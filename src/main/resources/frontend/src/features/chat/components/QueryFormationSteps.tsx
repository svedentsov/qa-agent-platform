import React, { FC, useState } from 'react';
import { QueryFormationStep } from '../types';
import { Bot } from 'lucide-react';
import { ActionButton } from './ActionButton';
import { QueryFormationStepsModal } from './QueryFormationStepsModal';

/**
 * @interface QueryFormationStepsProps
 * @description Пропсы для компонента QueryFormationSteps.
 */
interface QueryFormationStepsProps {
  /** @param {QueryFormationStep[]} steps - Массив шагов формирования запроса для визуализации. */
  steps: QueryFormationStep[];
}

/**
 * Компонент-триггер для отображения истории трансформации RAG-запроса.
 * Рендерит кнопку и управляет открытием модального окна с детализацией.
 *
 * @param {QueryFormationStepsProps} props - Пропсы компонента.
 * @returns {React.ReactElement} Отрендеренный компонент.
 */
export const QueryFormationSteps: FC<QueryFormationStepsProps> = ({ steps }) => {
  const [isModalOpen, setIsModalOpen] = useState(false);

  return (
    <>
      <ActionButton
        onClick={() => setIsModalOpen(true)}
        tooltip="Как был сформирован запрос"
        aria-label="Показать шаги формирования запроса"
      >
        <Bot size={18} />
      </ActionButton>
      <QueryFormationStepsModal
        isOpen={isModalOpen}
        onClose={() => setIsModalOpen(false)}
        steps={steps}
      />
    </>
  );
};
