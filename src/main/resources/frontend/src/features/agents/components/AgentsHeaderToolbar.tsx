import React, { FC } from 'react';
import { SearchInput } from '../../../components/SearchInput';
import { useAgentsPageStore } from '../useAgentsPageStore';
import styles from './AgentsHeaderToolbar.module.css';

/**
 * Панель инструментов для страницы "Каталог Агентов", отображаемая в глобальном заголовке.
 * Отвечает только за поиск.
 * @returns {React.ReactElement}
 */
export const AgentsHeaderToolbar: FC = () => {
  const { searchTerm, setSearchTerm } = useAgentsPageStore();

  return (
    <div className={styles.toolbar}>
      <div className={styles.searchWrapper}>
        <SearchInput
          value={searchTerm}
          onChange={setSearchTerm}
          placeholder="Найти агента по имени или описанию..."
        />
      </div>
    </div>
  );
};
