import React, { memo, useRef, useEffect } from 'react';
import styles from './ChatItemRenameForm.module.css';

export interface ChatItemRenameFormProps {
  /** Текущее значение */
  value: string;
  /** Callback при изменении значения */
  onChange: (value: string) => void;
  /** Callback при отправке формы */
  onSubmit: () => void;
  /** Callback при отмене */
  onCancel: () => void;
  /** Дополнительный className */
  className?: string;
}

/**
 * Молекула: ChatItemRenameForm
 * Форма для переименования чата
 * 
 * Использование:
 * <ChatItemRenameForm
 *   value={name}
 *   onChange={setName}
 *   onSubmit={handleRename}
 *   onCancel={handleCancel}
 * />
 */
export const ChatItemRenameForm: React.FC<ChatItemRenameFormProps> = memo(({
  value,
  onChange,
  onSubmit,
  onCancel,
  className,
}) => {
  const inputRef = useRef<HTMLInputElement>(null);

  useEffect(() => {
    if (inputRef.current) {
      inputRef.current.focus();
      inputRef.current.select();
    }
  }, []);

  const handleSubmit = (e: React.FormEvent) => {
    e.preventDefault();
    onSubmit();
  };

  const handleKeyDown = (e: React.KeyboardEvent<HTMLInputElement>) => {
    if (e.key === 'Escape') {
      e.preventDefault();
      e.stopPropagation();
      onCancel();
    }
  };

  return (
    <form onSubmit={handleSubmit} className={`${styles.form} ${className || ''}`}>
      <input
        ref={inputRef}
        type="text"
        value={value}
        onChange={(e) => onChange(e.target.value)}
        onBlur={onSubmit}
        onKeyDown={handleKeyDown}
        onClick={(e) => e.stopPropagation()}
        className={styles.input}
        aria-label="Новое имя чата"
      />
    </form>
  );
});

ChatItemRenameForm.displayName = 'ChatItemRenameForm';

export default ChatItemRenameForm;