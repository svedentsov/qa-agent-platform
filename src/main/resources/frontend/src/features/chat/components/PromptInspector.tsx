import React, { FC, useState } from 'react';
import { FileText } from 'lucide-react';
import { PromptInspectorModal } from './PromptInspectorModal';
import { ActionButton } from './ActionButton';

/**
 * @interface PromptInspectorProps
 * @description Пропсы для компонента PromptInspector.
 */
interface PromptInspectorProps {
  /** @param {string} prompt - Полный текст промпта для отображения. */
  prompt: string;
}

/**
 * Компонент-кнопка, который открывает модальное окно для просмотра
 * финального промпта, отправленного в LLM.
 *
 * @param {PromptInspectorProps} props - Пропсы компонента.
 * @returns {React.ReactElement} Отрендеренный компонент.
 */
export const PromptInspector: FC<PromptInspectorProps> = ({ prompt }) => {
  const [isModalOpen, setIsModalOpen] = useState(false);

  return (
    <>
      <ActionButton
        onClick={() => setIsModalOpen(true)}
        tooltip="Показать промпт"
        aria-label="Показать финальный промпт"
      >
        <FileText size={18} />
      </ActionButton>
      <PromptInspectorModal
        isOpen={isModalOpen}
        onClose={() => setIsModalOpen(false)}
        prompt={prompt}
      />
    </>
  );
};
