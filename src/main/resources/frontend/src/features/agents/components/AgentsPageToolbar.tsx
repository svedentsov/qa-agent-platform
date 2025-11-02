import React, { FC, useRef, useEffect } from 'react';
import { AgentLevel } from '../../../types';
import { SearchInput } from '../../../components/SearchInput';
import { useAgentsPageStore } from '../useAgentsPageStore';
import { useSuperellipse } from '../../../hooks/useSuperellipse';
import containerStyles from '../../../components/SuperellipseContainer.module.css';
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
    const highlightRef = useRef<HTMLDivElement>(null);
    useSuperellipse(filterGroupRef);
    useSuperellipse(highlightRef);

    useEffect(() => {
        const group = filterGroupRef.current;
        const highlight = highlightRef.current;
        if (!group || !highlight) return;

        const activeButton = group.querySelector(`.${styles.active}`) as HTMLElement;
        if (activeButton) {
            highlight.style.width = `${activeButton.offsetWidth}px`;
            highlight.style.transform = `translateX(${activeButton.offsetLeft}px)`;
        }
    }, [levelFilter]);

    return (
      <div className={styles.toolbar}>
          <div className={styles.searchWrapper}>
              <SearchInput
                  value={searchTerm}
                  onChange={setSearchTerm}
                  placeholder="Найти агента..."
              />
          </div>
          <div ref={filterGroupRef} className={`${styles.filterGroup} ${containerStyles.container}`}>
              <div ref={highlightRef} className={`${styles.highlight} ${containerStyles.container}`}></div>
              {LEVELS.map(level => (
                  <button
                      key={level}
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
