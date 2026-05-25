import React, { FC, useState } from 'react';
import { RefreshCw, Edit, Trash, ThumbsUp, ThumbsDown, Square, Copy, Check, FilePlus } from 'lucide-react';
import { useQueryClient } from '@tanstack/react-query';
import toast from 'react-hot-toast';
import { Message } from '../../../types';
import * as promptApi from '../../prompts/api/promptApi';
import { PromptInspector } from './PromptInspector';
import { ActionButton } from './ActionButton';
import { QueryFormationSteps } from './QueryFormationSteps';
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

export const MessageActions: FC<MessageActionsProps> = ({
  message, isLastInTurn, isFeedbackSending, onRegenerate, onStartEdit, onDelete, onStop, onSendFeedback,
}) => {
  const isUser = message.type === 'user';
  const queryClient = useQueryClient();
  const [isCopied, setIsCopied] = useState(false);
  const [isCreatingPrompt, setIsCreatingPrompt] = useState(false);

  const handleCopy = () => {
    navigator.clipboard.writeText(message.text)
      .then(() => {
        setIsCopied(true);
        setTimeout(() => setIsCopied(false), 2000);
      });
  };

  const handleCreatePrompt = async () => {
    const content = message.text.trim();
    if (!content) return;

    const firstLine = content.split(/\r?\n/).find(line => line.trim())?.trim() || 'Сообщение из чата';
    const name = firstLine.length > 48 ? `${firstLine.slice(0, 45)}...` : firstLine;

    setIsCreatingPrompt(true);
    try {
      await promptApi.createPrompt({
        name,
        content,
        description: 'Создано из сообщения чата',
      });
      queryClient.invalidateQueries({ queryKey: ['chat-prompts'] });
      toast.success('Промпт создан');
    } catch (error) {
      toast.error((error as Error).message || 'Не удалось создать промпт');
    } finally {
      setIsCreatingPrompt(false);
    }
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

      {isUser && (
        <ActionButton
          onClick={handleCreatePrompt}
          disabled={isCreatingPrompt || !message.text.trim()}
          tooltip="Создать промпт из сообщения"
          aria-label="Создать промпт из сообщения"
        >
          <FilePlus size={18} />
        </ActionButton>
      )}

      {!isUser && message.requestId && (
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
