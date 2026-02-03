import React, { FC } from 'react';
import { SearchInput } from '../../../components/SearchInput';
import styles from './ChatToolbar.module.css';

interface ChatToolbarProps {
  searchTerm: string;
  onSearchTermChange: (term: string) => void;
}

export const ChatToolbar: FC<ChatToolbarProps> = ({ searchTerm, onSearchTermChange }) => {
    return (
      <div className={styles.toolbar}>
        <div className={styles.searchWrapper}>
          <SearchInput
            value={searchTerm}
            onChange={onSearchTermChange}
            placeholder="Найти в сообщениях..."
            aria-label="Поиск по сообщениям в текущем чате"
          />
        </div>
      </div>
    );
};
