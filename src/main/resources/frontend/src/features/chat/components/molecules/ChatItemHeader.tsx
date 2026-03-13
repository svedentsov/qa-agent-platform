import React, { memo, useMemo } from 'react';
import { formatChatDateSmart } from '../../../../utils/formatters';
import styles from './ChatItemHeader.module.css';

export interface ChatItemHeaderProps {
  /** Название чата */
  title: string;
  /** Дата последнего сообщения */
  timestamp?: string;
}

/**
 * Молекула: ChatItemHeader
 * Заголовок элемента чата с названием и датой
 * 
 * Использование:
 * <ChatItemHeader title="Мой чат" timestamp="2024-01-15T10:30:00Z" />
 */
export const ChatItemHeader: React.FC<ChatItemHeaderProps> = memo(({
  title,
  timestamp,
}) => {
  const formattedDate = useMemo(() =>
    timestamp ? formatChatDateSmart(timestamp) : '',
    [timestamp]
  );

  return (
    <div className={styles.header}>
      <span className={styles.title} title={title}>
        {title}
      </span>
      {formattedDate && (
        <span className={styles.date}>
          {formattedDate}
        </span>
      )}
    </div>
  );
});

ChatItemHeader.displayName = 'ChatItemHeader';

export default ChatItemHeader;