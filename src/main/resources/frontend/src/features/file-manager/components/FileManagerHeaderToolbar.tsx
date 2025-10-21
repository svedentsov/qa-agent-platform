import React, { FC } from 'react';
import { SearchInput } from '../../../components/SearchInput';
import { useFileManagerStore } from '../useFileManagerStore';
import styles from './FileManagerHeaderToolbar.module.css';

/**
 * Панель инструментов для файлового менеджера, отображаемая в глобальном заголовке.
 * Отвечает только за поиск/фильтрацию.
 * @returns {React.ReactElement}
 */
export const FileManagerHeaderToolbar: FC = () => {
  const { searchTerm, setSearchTerm } = useFileManagerStore();

  return (
    <div className={styles.toolbar}>
        <div className={styles.searchWrapper}>
            <SearchInput
                value={searchTerm}
                onChange={setSearchTerm}
                placeholder="Поиск по файлам..."
            />
        </div>
    </div>
  );
};
