import React, { memo } from 'react';
import styles from './ChatListLoading.module.css';

export interface ChatListLoadingProps {
  /** Дополнительный className */
  className?: string;
}

/**
 * Молекула: ChatListLoading
 * Состояние загрузки списка чатов
 * 
 * Использование:
 * <ChatListLoading />
 */
export const ChatListLoading: React.FC<ChatListLoadingProps> = memo(({
  className,
}) => {
  return (
    <div className={`${styles.loading} ${className || ''}`}>
      <div
        className={styles.spinner}
        role="status"
        aria-label="Загрузка чатов"
      />
    </div>
  );
});

ChatListLoading.displayName = 'ChatListLoading';

export default ChatListLoading;