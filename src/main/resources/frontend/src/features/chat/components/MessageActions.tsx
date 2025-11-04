import React, { FC, useState } from 'react';
import { RefreshCw, Edit, Trash, ThumbsUp, ThumbsDown, Square, Copy, Check } from 'lucide-react';
import { Message } from '../../types';
import { PromptInspector } from './PromptInspector';
import { ActionButton } from './ActionButton';
import { QueryFormationSteps } from './QueryFormationSteps';
import styles from './ChatMessage.module.css';

/**
 * @interface MessageActionsProps
 * @description Пропсы для компонента, отображающего действия над сообщением.
 */
interface MessageActionsProps {
  /** @param {Message} message - Объект сообщения. */
  message: Message;
  /** @param {boolean} isLastInTurn - Является ли это сообщение последним в "ходе" диалога. */
  isLastInTurn: boolean;
  /** @param {boolean} isFeedbackSending - Флаг, указывающий на процесс отправки фидбэка. */
  isFeedbackSending: boolean;
  /** @param {() => void} onRegenerate - Колбэк для повторной генерации ответа. */
  onRegenerate: () => void;
  /** @param {() => void} onStartEdit - Колбэк для начала редактирования. */
  onStartEdit: () => void;
  /** @param {() => void} onDelete - Колбэк для удаления сообщения. */
  onDelete: () => void;
  /** @param {() => void} onStop - Колбэк для остановки генерации. */
  onStop: () => void;
  /** @param {(isHelpful: boolean) => void} onSendFeedback - Колбэк для отправки фидбэка. */
  onSendFeedback: (isHelpful: boolean) => void;
}

/**
 * Компонент-контейнер для всех действий, применимых к сообщению.
 * Использует переиспользуемый компонент ActionButton для консистентного вида.
 *
 * @param {MessageActionsProps} props - Пропсы компонента.
 * @returns {React.ReactElement} Отрендеренный набор кнопок.
 */
export const MessageActions: FC<MessageActionsProps> = ({
  message, isLastInTurn, isFeedbackSending, onRegenerate, onStartEdit, onDelete, onStop, onSendFeedback,
}) => {
  const isUser = message.type === 'user';
  const [isCopied, setIsCopied] = useState(false);

  const handleCopy = () => {
    navigator.clipboard.writeText(message.text)
      .then(() => {
        setIsCopied(true);
        setTimeout(() => setIsCopied(false), 2000);
      });
  };

  if (message.isStreaming) {
    return (
      <>
        <ActionButton onClick={onStop} tooltip="Остановить генерацию" aria-label="Остановить генерацию">
          <Square size={18} />
        </ActionButton>
        <span className={styles.metaIndicator}>Генерация...</span>
      </>
    );
  }

  const CopyIcon = isCopied ? Check : Copy;
  const hasHistory = message.queryFormationHistory && message.queryFormationHistory.length > 0;

  return (
    <>
      <ActionButton onClick={handleCopy} tooltip={isCopied ? "Скопировано!" : "Скопировать"} aria-label={isCopied ? "Скопировано" : "Скопировать"}>
        <CopyIcon size={18} />
      </ActionButton>

      {!isUser && message.taskId && (
        <>
          <ActionButton onClick={() => onSendFeedback(true)} disabled={isFeedbackSending} tooltip="Хороший ответ" aria-label="Хороший ответ">
            <ThumbsUp size={18} />
          </ActionButton>
          <ActionButton onClick={() => onSendFeedback(false)} disabled={isFeedbackSending} tooltip="Плохой ответ" aria-label="Плохой ответ">
            <ThumbsDown size={18} />
          </ActionButton>
        </>
      )}

      {isLastInTurn && (
        <ActionButton onClick={onRegenerate} tooltip="Повторить" aria-label="Повторить генерацию или запрос">
          <RefreshCw size={18} />
        </ActionButton>
      )}

      <ActionButton onClick={onStartEdit} tooltip="Редактировать" aria-label="Редактировать">
        <Edit size={18} />
      </ActionButton>

      <ActionButton onClick={onDelete} tooltip="Удалить" aria-label="Удалить">
        <Trash size={18} />
      </ActionButton>

      {!isUser && message.finalPrompt && (
        <PromptInspector prompt={message.finalPrompt} />
      )}
      {}
      {!isUser && hasHistory && (
        <QueryFormationSteps steps={message.queryFormationHistory!} />
      )}
    </>
  );
};
