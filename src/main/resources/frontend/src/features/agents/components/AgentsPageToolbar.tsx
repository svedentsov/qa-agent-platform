import React, { FC, useEffect } from 'react';
import { Field, SearchInput, Select, Tabs } from '../../../components';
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
    }, [fetchCategories]);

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
                      aria-label="Поиск агентов"
                  />
              </div>

              {/* Level Filter */}
              <Tabs
                  className={styles.filterGroup}
                  activeTab={levelFilter}
                  ariaLabel="Фильтр по уровню"
                  onChange={(value) => setLevelFilter(value as AgentLevel | 'ALL')}
                  tabs={LEVELS.map((level) => ({
                      id: level,
                      label: level === 'ALL' ? 'Все уровни' : level,
                  }))}
              />

              {/* Category Filter */}
              <Field label="Категория" className={styles.categoryFilter}>
                  <Select
                      value={categoryFilter}
                      onChange={(e) => setCategoryFilter(e.target.value as AgentCategory | 'ALL')}
                      className={styles.categorySelect}
                      options={[
                          { value: 'ALL', label: 'Все категории' },
                          ...categories.map((category) => ({
                              value: category.name,
                              label: `${category.displayName} (${category.agentCount})`,
                          })),
                      ]}
                  />
              </Field>
            </div>
          </ScrollOverlay>
      </div>
  );
};
