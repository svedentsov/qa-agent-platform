import React, { FC, useState } from 'react';
import { FileText } from 'lucide-react';
import { Modal } from '../../../components/Modal';
import { CodeBlock } from './CodeBlock';
import { ActionButton } from './ActionButton';

/**
 * @interface PromptInspectorProps
 * @description Пропсы для компонента инспектора промптов.
 */
interface PromptInspectorProps {
  /** @param {string} prompt - Полный текст промпта, отправленного в LLM. */
  prompt: string;
}

/**
 * Компонент-инспектор для просмотра финального промпта.
 *
 * ИЗМЕНЕНИЕ: Теперь использует универсальный компонент Modal напрямую,
 * что позволило удалить файл PromptInspectorModal.tsx.
 *
 * @param {PromptInspectorProps} props - Пропсы компонента.
 * @returns {React.ReactElement}
 */
export const PromptInspector: FC<PromptInspectorProps> = ({ prompt }) => {
  const [isModalOpen, setIsModalOpen] = useState(false);

  return (
    <>
      <ActionButton
        onClick={() => setIsModalOpen(true)}
        tooltip="Просмотреть промпт"
        aria-label="Открыть окно с текстом промпта"
      >
        <FileText size={18} />
      </ActionButton>

      {/* Инлайновое использование модального окна для уменьшения количества файлов */}
      <Modal
        isOpen={isModalOpen}
        onClose={() => setIsModalOpen(false)}
        title="Финальный промпт системы"
      >
        <div style={{ marginTop: '0.5rem' }}>
            <CodeBlock language="markdown">
                {prompt}
            </CodeBlock>
        </div>
      </Modal>
    </>
  );
};
