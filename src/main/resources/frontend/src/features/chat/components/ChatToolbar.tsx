import React, { FC } from 'react';
import { SearchInput } from '../../../components/SearchInput';
import styles from './ChatToolbar.module.css';

/**
 * @interface ChatToolbarProps
 * @description Пропсы для панели инструментов чата.
 */
interface ChatToolbarProps {
  /** @param searchTerm - Текущее значение поискового запроса. */
  searchTerm: string;
  /** @param onSearchTermChange - Колбэк для обновления поискового запроса. */
  onSearchTermChange: (term: string) => void;
}

/**
 * Панель инструментов для страницы чата, содержащая поле поиска по сообщениям.
 * @param {ChatToolbarProps} props - Пропсы компонента.
 * @returns {React.ReactElement}
 */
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
