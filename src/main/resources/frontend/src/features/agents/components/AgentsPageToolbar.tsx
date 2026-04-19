import React, { FC, useRef, useEffect } from 'react';
import { AgentLevel, AgentCategory } from '../../../types';
import { useAgentsPageStore, useFilteredAgents } from '../useAgentsPageStore';
import { useSlidingHighlight } from '../../../hooks/useSlidingHighlight';
import { SearchInput } from '../../../components/SearchInput';
import { ScrollOverlay } from '../../../components/scroll/organisms/ScrollOverlay';
import { ChevronDown } from 'lucide-react';
import styles from './AgentsPageToolbar.module.css';

const LEVELS: (AgentLevel | 'ALL')[] = ['ALL', 'L2', 'L3', 'L4', 'L5', 'L6'];

export const AgentsPageToolbar: FC = () => {
    const searchTerm = useAgentsPageStore(state => state.searchTerm);
    const levelFilter = useAgentsPageStore(state => state.levelFilter);
    const categoryFilter = useAgentsPageStore(state => state.categoryFilter);
    const categories = useAgentsPageStore(state => state.categories);
    
    const setSearchTerm = useAgentsPageStore(state => state.setSearchTerm);
    const setLevelFilter = useAgentsPageStore(state => state.setLevelFilter);
    const setCategoryFilter = useAgentsPageStore(state => state.setCategoryFilter);
    const fetchCategories = useAgentsPageStore(state => state.fetchCategories);

    const { totalCount, filteredCount, isAnyFilterActive } = useFilteredAgents();

    const filterGroupRef = useRef<HTMLDivElement>(null);
    const highlightStyle = useSlidingHighlight(filterGroupRef, levelFilter, { direction: 'horizontal' });

    useEffect(() => {
        fetchCategories();
    }, []);

    return (
      <div className={styles.toolbar} role="toolbar" aria-label="Фильтрация и поиск агентов">
          <div className={styles.titleSection}>
              <h1 className={styles.title}>
                  Каталог агентов{isAnyFilterActive ? ` (${filteredCount}/${totalCount})` : ` (${totalCount})`}
              </h1>
          </div>
          <ScrollOverlay className={styles.filtersScroll}>
            <div className={styles.filtersRow}>
              {/* Search Input */}
              <div className={styles.searchWrapper}>
                  <SearchInput
                      value={searchTerm}
                      onChange={setSearchTerm}
                      placeholder="Найти агента..."
                  />
              </div>

              {/* Level Filter */}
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
                          {level === 'ALL' ? 'Все уровни' : level}
                      </button>
                  ))}
              </div>

              {/* Category Filter */}
              <div className={styles.categoryFilter}>
                  <select
                      value={categoryFilter}
                      onChange={(e) => setCategoryFilter(e.target.value as AgentCategory | 'ALL')}
                      className={styles.categorySelect}
                      aria-label="Фильтр по категории"
                  >
                      <option value="ALL">Все категории</option>
                      {categories.map(cat => (
                          <option key={cat.name} value={cat.name}>
                              {cat.displayName} ({cat.agentCount})
                          </option>
                      ))}
                  </select>
                  <ChevronDown size={16} className={styles.selectIcon} />
              </div>
            </div>
          </ScrollOverlay>
      </div>
  );
};
