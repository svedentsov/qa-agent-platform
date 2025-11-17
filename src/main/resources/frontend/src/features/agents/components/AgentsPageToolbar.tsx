import React, { FC, useRef } from 'react';
import { AgentLevel } from '../../../types';
import { SearchInput } from '../../../components/SearchInput';
import { useAgentsPageStore } from '../useAgentsPageStore';
import { useSlidingHighlight } from '../../../hooks/useSlidingHighlight';
import styles from './AgentsPageToolbar.module.css';

const LEVELS: (AgentLevel | 'ALL')[] = ['ALL', 'L2', 'L3', 'L4', 'L5', 'L6'];

/**
 * Единая панель инструментов для страницы "Каталог Агентов".
 * Содержит поиск и анимированную фильтрацию.
 * @returns {React.ReactElement}
 */
export const AgentsPageToolbar: FC = () => {
    const { searchTerm, setSearchTerm, levelFilter, setLevelFilter } = useAgentsPageStore();
    const filterGroupRef = useRef<HTMLDivElement>(null);

    const highlightStyle = useSlidingHighlight(filterGroupRef, levelFilter, { direction: 'horizontal' });

    return (
      <div className={styles.toolbar}>
          <div className={styles.searchWrapper}>
              <SearchInput
                  value={searchTerm}
                  onChange={setSearchTerm}
                  placeholder="Найти агента..."
              />
          </div>
          <div ref={filterGroupRef} className={styles.filterGroup}>
              <div className={styles.highlight} style={highlightStyle}></div>
              {LEVELS.map(level => (
                  <button
                      key={level}
                      data-highlight-id={level}
                      onClick={() => setLevelFilter(level)}
                      className={`${styles.filterButton} ${levelFilter === level ? styles.active : ''}`}
                  >
                      {level === 'ALL' ? 'Все' : level}
                  </button>
              ))}
          </div>
      </div>
  );
};
