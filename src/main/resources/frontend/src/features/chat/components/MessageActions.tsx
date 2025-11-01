import React, { FC, useState } from 'react';
import { RefreshCw, Edit, Trash, ThumbsUp, ThumbsDown, Square, Copy, Check, Timer } from 'lucide-react';
import { Message } from '../../types';
import styles from './ChatMessage.module.css';

interface MessageActionsProps {
  message: Message;
  isLastInTurn: boolean;
  isFeedbackSending: boolean;
  onRegenerate: () => void;
  onStartEdit: () => void;
  onDelete: () => void;
  onStop: () => void;
  onSendFeedback: (isHelpful: boolean) => void;
}

const GenerationMetadata: FC<{ durationMs?: number }> = ({ durationMs }) => {
    if (typeof durationMs !== 'number') {
        return null;
    }

    const seconds = (durationMs / 1000).toFixed(1);

    return (
        <span className={styles.generationIndicator} title={`Ответ сгенерирован за ${seconds} секунд`}>
            <Timer size={14} />
            {seconds}s
        </span>
    );
};

export const MessageActions: FC<MessageActionsProps> = ({
  message, isLastInTurn, isFeedbackSending, onRegenerate, onStartEdit, onDelete, onStop, onSendFeedback,
}) => {
  const isUser = message.type === 'user';
  const [isCopied, setIsCopied] = useState(false);

  const handleCopy = () => {
    navigator.clipboard.writeText(message.text)
      .then(() => {
        setIsCopied(true);
        setTimeout(() => setIsCopied(false), 2000); // Сбрасываем состояние через 2 секунды
      })
      .catch(() => { /* toast.error можно оставить для ошибок */ });
  };

  if (message.isStreaming) {
    return (
      <>
        <button className={styles.actionButton} onClick={onStop} data-tooltip="Остановить генерацию" aria-label="Остановить генерацию">
          <Square size={18} />
        </button>
        <span className={styles.metaIndicator}>Генерация...</span>
      </>
    );
  }

  const CopyIcon = isCopied ? Check : Copy;

  return (
    <>
      {!isUser && message.taskId && (
        <>
          <button className={styles.actionButton} onClick={() => onSendFeedback(true)} disabled={isFeedbackSending} data-tooltip="Полезный ответ" aria-label="Полезный ответ">
            <ThumbsUp size={18} />
          </button>
          <button className={styles.actionButton} onClick={() => onSendFeedback(false)} disabled={isFeedbackSending} data-tooltip="Бесполезный ответ" aria-label="Бесполезный ответ">
            <ThumbsDown size={18} />
          </button>
        </>
      )}
      {!isUser && isLastInTurn && (
        <button className={styles.actionButton} onClick={onRegenerate} data-tooltip="Повторить генерацию" aria-label="Повторить генерацию">
          <RefreshCw size={18} />
        </button>
      )}
      <button className={styles.actionButton} onClick={handleCopy} data-tooltip={isCopied ? "Скопировано!" : "Скопировать"} aria-label={isCopied ? "Скопировано" : "Скопировать"}>
        <CopyIcon size={18} />
      </button>
      <button className={styles.actionButton} onClick={onStartEdit} data-tooltip="Редактировать" aria-label="Редактировать">
        <Edit size={18} />
      </button>
      <button className={styles.actionButton} onClick={onDelete} data-tooltip="Удалить" aria-label="Удалить">
        <Trash size={18} />
      </button>
    </>
  );
};
