import React, { FC } from 'react';
import { SearchInput } from '../../../components/SearchInput';
import { useChatSidebarStore } from '../../../state/useChatSidebarStore';
import styles from './ChatToolbar.module.css';

/**
 * Панель инструментов для страницы чата, содержащая поле поиска.
 * Управляет состоянием поиска через `useChatSidebarStore`.
 * @returns {React.ReactElement}
 */
export const ChatToolbar: FC = () => {
    const { searchTerm, setSearchTerm } = useChatSidebarStore();

    return (
      <div className={styles.toolbar}>
        <div className={styles.searchWrapper}>
          <SearchInput
            value={searchTerm}
            onChange={setSearchTerm}
            placeholder="Найти чат..."
          />
        </div>
      </div>
    );
};
