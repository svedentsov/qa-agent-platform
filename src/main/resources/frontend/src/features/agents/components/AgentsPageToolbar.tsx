import React, { FC, useRef } from 'react';
import { AgentLevel } from '../../../types';
import { SearchInput } from '../../../components/SearchInput';
import { useAgentsPageStore } from '../useAgentsPageStore';
import { useSlidingHighlight } from '../../../hooks/useSlidingHighlight';
import styles from './AgentsPageToolbar.module.css';

const LEVELS: (AgentLevel | 'ALL')[] = ['ALL', 'L2', 'L3', 'L4', 'L5', 'L6'];

export const AgentsPageToolbar: FC = () => {
    const searchTerm = useAgentsPageStore(state => state.searchTerm);
    const levelFilter = useAgentsPageStore(state => state.levelFilter);
    const setSearchTerm = useAgentsPageStore(state => state.setSearchTerm);
    const setLevelFilter = useAgentsPageStore(state => state.setLevelFilter);

    const filterGroupRef = useRef<HTMLDivElement>(null);
    const highlightStyle = useSlidingHighlight(filterGroupRef, levelFilter, { direction: 'horizontal' });

    return (
      <div className={styles.toolbar} role="toolbar" aria-label="Фильтрация и поиск агентов">
          <div className={styles.searchWrapper}>
              <SearchInput
                  value={searchTerm}
                  onChange={setSearchTerm}
                  placeholder="Найти агента..."
                  aria-label="Поиск агента по имени или описанию"
              />
          </div>
          <div ref={filterGroupRef} className={styles.filterGroup} role="radiogroup" aria-label="Фильтр по уровню">
              <div className={styles.highlight} style={highlightStyle} aria-hidden="true" />
              {LEVELS.map(level => (
                  <button
                      key={level}
                      type="button"
                      role="radio"
                      aria-checked={levelFilter === level}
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
