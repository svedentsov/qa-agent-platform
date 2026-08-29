import React, { useState, useRef, useEffect, FC } from 'react';
import { useClickOutside } from '../../../hooks/useClickOutside';
import { CHAT_QUERY_LIMIT } from '../hooks/chatInputTypes';
import styles from './ChatMessage.module.css';

export interface MessageEditorProps {
  initialText: string;
  onSave: (newContent: string) => void;
  onCancel: () => void;
  saveButtonText?: string;
}

export const MessageEditor: FC<MessageEditorProps> = ({
  initialText,
  onSave,
  onCancel,
  saveButtonText = "Сохранить"
}) => {
  const [editText, setEditText] = useState(initialText);
  const editorRef = useRef<HTMLDivElement>(null);
  const textareaRef = useRef<HTMLTextAreaElement>(null);
  const normalizedEditText = editText.trim();
  const isOverLimit = normalizedEditText.length > CHAT_QUERY_LIMIT;
  const showCharacterCount = normalizedEditText.length > CHAT_QUERY_LIMIT * 0.8;

  useClickOutside(editorRef, onCancel);

  useEffect(() => {
    const textarea = textareaRef.current;
    if (textarea) {
      textarea.focus();
      textarea.style.height = 'auto';
      textarea.style.height = `${textarea.scrollHeight}px`;
      textarea.setSelectionRange(textarea.value.length, textarea.value.length);
    }
  }, []);

  const handleSave = () => {
    if (isOverLimit) return;
    if (normalizedEditText && normalizedEditText !== initialText.trim()) {
      onSave(normalizedEditText);
    } else {
      onCancel();
    }
  };

  const handleKeyDown = (e: React.KeyboardEvent<HTMLTextAreaElement>) => {
    if (e.key === 'Enter' && !e.shiftKey) {
      e.preventDefault();
      handleSave();
    } else if (e.key === 'Escape') {
      e.preventDefault();
      onCancel();
    }
  };

  const handleTextareaInput = (e: React.FormEvent<HTMLTextAreaElement>) => {
    const textarea = e.currentTarget;
    textarea.style.height = 'auto';
    textarea.style.height = `${textarea.scrollHeight}px`;
  };

  return (
    <div ref={editorRef} className={styles.editContainer}>
        <div className={styles.bubbleContent}>
            <textarea
                ref={textareaRef}
                value={editText}
                onChange={(e) => setEditText(e.target.value)}
                onKeyDown={handleKeyDown}
                onInput={handleTextareaInput}
                className={styles.editTextarea}
                aria-label="Редактирование сообщения"
                aria-invalid={isOverLimit}
                aria-describedby={showCharacterCount ? 'chat-message-edit-character-count' : undefined}
            />
        </div>
        <div className={styles.editActions}>
            {showCharacterCount && (
              <span
                id="chat-message-edit-character-count"
                role="status"
                aria-live="polite"
                className={`${styles.editCharacterCounter} ${isOverLimit ? styles.editCharacterCounterError : ''}`}
              >
                {normalizedEditText.length.toLocaleString('ru-RU')} / {CHAT_QUERY_LIMIT.toLocaleString('ru-RU')}
              </span>
            )}
            <button onClick={handleSave} className={styles.saveButton} disabled={isOverLimit}>{saveButtonText}</button>
            <button onClick={onCancel} className={styles.cancelButton}>Отмена</button>
        </div>
    </div>
  );
};
