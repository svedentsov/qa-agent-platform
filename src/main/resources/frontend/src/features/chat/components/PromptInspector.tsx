import React, { FC, useState } from 'react';
import { FileText } from 'lucide-react';
import { Modal } from '../../../components/Modal';
import { CodeBlock } from './CodeBlock';
import { ActionButton } from './ActionButton';

interface PromptInspectorProps {
  prompt: string;
}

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
