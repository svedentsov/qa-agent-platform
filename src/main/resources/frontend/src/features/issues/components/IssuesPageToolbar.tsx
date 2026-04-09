import React from 'react';
import { Search, Plus, LayoutList, Table, Filter } from 'lucide-react';
import styles from './IssuesPageToolbar.module.css';

interface IssuesPageToolbarProps {
  totalCount: number;
  viewMode: 'table' | 'list';
  onViewModeChange: (mode: 'table' | 'list') => void;
  onSearch: (query: string) => void;
  onCreateIssue: () => void;
  onToggleFilters: () => void;
}

export const IssuesPageToolbar: React.FC<IssuesPageToolbarProps> = ({
  totalCount,
  viewMode,
  onViewModeChange,
  onSearch,
  onCreateIssue,
  onToggleFilters
}) => {
  return (
    <div className={styles.toolbar}>
      <div className={styles.leftSection}>
        <h2 className={styles.title}>Задачи</h2>
        <span className={styles.counter}>{totalCount} задач</span>
      </div>

      <div className={styles.rightSection}>
        <div className={styles.searchBox}>
          <Search size={16} className={styles.searchIcon} />
          <input
            type="text"
            placeholder="Поиск задач..."
            onChange={(e) => onSearch(e.target.value)}
            className={styles.searchInput}
          />
        </div>

        <div className={styles.viewToggle}>
          <button
            className={`${styles.viewButton} ${viewMode === 'list' ? styles.active : ''}`}
            onClick={() => onViewModeChange('list')}
            title="Список"
          >
            <LayoutList size={16} />
          </button>
          <button
            className={`${styles.viewButton} ${viewMode === 'table' ? styles.active : ''}`}
            onClick={() => onViewModeChange('table')}
            title="Таблица"
          >
            <Table size={16} />
          </button>
          <button
            className={`${styles.viewButton}`}
            onClick={onToggleFilters}
            title="Фильтры"
          >
            <Filter size={16} />
          </button>
        </div>

        <button
          className={styles.createButton}
          onClick={onCreateIssue}
        >
          <Plus size={16} />
          Создать задачу
        </button>
      </div>
    </div>
  );
};
