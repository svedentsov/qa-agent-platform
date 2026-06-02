import React, { FC, useState } from 'react';
import { QueryFormationStep } from '../../../types';
import { Bot } from 'lucide-react';
import { ActionButton } from './ActionButton';
import { QueryFormationStepsModal } from './QueryFormationStepsModal';

interface QueryFormationStepsProps {
  steps: QueryFormationStep[];
}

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
