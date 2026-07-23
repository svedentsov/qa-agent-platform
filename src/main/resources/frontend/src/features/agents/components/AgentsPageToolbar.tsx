import React, { FC, useEffect } from 'react';
import { Field, SearchBox, Select, Tab, TabList } from '@fluentui/react-components';
import type { AgentCategory, AgentLevel } from '../types';
import { useAgentsPageStore, useFilteredAgents } from '../useAgentsPageStore';
import { ScrollOverlay } from '../../../components/scroll/organisms/ScrollOverlay';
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
                  <SearchBox
                      value={searchTerm}
                      onChange={(_, data) => setSearchTerm(data.value)}
                      placeholder="Найти агента..."
                      aria-label="Поиск агентов"
                  />
              </div>

              {/* Level Filter */}
              <TabList
                  className={styles.filterGroup}
                  selectedValue={levelFilter}
                  aria-label="Фильтр по уровню"
                  onTabSelect={(_, data) => setLevelFilter(data.value as AgentLevel | 'ALL')}
              >
                  {LEVELS.map(level => (
                      <Tab
                          key={level}
                          value={level}
                          className={`${styles.filterButton} ${levelFilter === level ? styles.active : ''}`}
                      >
                          {level === 'ALL' ? 'Все уровни' : level}
                      </Tab>
                  ))}
              </TabList>

              {/* Category Filter */}
              <Field label="Категория" className={styles.categoryFilter}>
                  <Select
                      value={categoryFilter}
                      onChange={(e) => setCategoryFilter(e.target.value as AgentCategory | 'ALL')}
                      className={styles.categorySelect}
                  >
                      <option value="ALL">Все категории</option>
                      {categories.map(cat => (
                          <option key={cat.name} value={cat.name}>
                              {cat.displayName} ({cat.agentCount})
                          </option>
                      ))}
                  </Select>
              </Field>
            </div>
          </ScrollOverlay>
      </div>
  );
};
