import React, { FC } from 'react';
import { Modal } from '../../../components/Modal';
import { CodeBlock } from './CodeBlock';

/**
 * @interface PromptInspectorModalProps
 * @description Пропсы для модального окна, отображающего полный текст промпта.
 */
interface PromptInspectorModalProps {
  /** @param {boolean} isOpen - Флаг, управляющий видимостью окна. */
  isOpen: boolean;
  /** @param {() => void} onClose - Колбэк для закрытия окна. */
  onClose: () => void;
  /** @param {string} prompt - Полный текст промпта для отображения. */
  prompt: string;
}

/**
 * Модальное окно для детального просмотра полного текста промпта,
 * отправленного в языковую модель.
 *
 * @param {PromptInspectorModalProps} props - Пропсы компонента.
 * @returns {React.ReactElement} Отрендеренный компонент модального окна.
 */
export const PromptInspectorModal: FC<PromptInspectorModalProps> = ({ isOpen, onClose, prompt }) => {
  return (
    <Modal isOpen={isOpen} onClose={onClose} title="Финальный промпт">
      <CodeBlock language="markdown">{prompt}</CodeBlock>
    </Modal>
  );
};
