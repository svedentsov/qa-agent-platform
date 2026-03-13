import React, { memo } from 'react';
import styles from './ChatListEmpty.module.css';

export interface ChatListEmptyProps {
  /** Есть ли поисковый запрос */
  hasSearchTerm?: boolean;
  /** Дополнительный className */
  className?: string;
}

/**
 * Молекула: ChatListEmpty
 * Пустое состояние списка чатов
 * 
 * Использование:
 * <ChatListEmpty hasSearchTerm={false} />
 */
export const ChatListEmpty: React.FC<ChatListEmptyProps> = memo(({
  hasSearchTerm = false,
  className,
}) => {
  return (
    <div className={`${styles.empty} ${className || ''}`}>
      <small>
        {hasSearchTerm ? 'Чаты не найдены.' : 'История чатов пуста.'}
      </small>
    </div>
  );
});

ChatListEmpty.displayName = 'ChatListEmpty';

export default ChatListEmpty;