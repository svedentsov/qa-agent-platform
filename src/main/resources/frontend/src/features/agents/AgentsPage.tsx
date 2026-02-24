import React, { FC, useEffect, useState, useRef } from 'react';
import { AgentDefinition, AgentLevel, AgentCategory } from '../../types';
import { useAgentsPageStore, useFilteredAgents } from './useAgentsPageStore';
import { useThemeStore } from '../../state/useThemeStore';
import { usePageTitleStore } from '../../state/usePageTitleStore';
import { AgentListItem } from './components/AgentListItem';
import { AgentTestModal } from './components/AgentTestModal';
import { AgentDetails } from './AgentDetails';
import { SectionHeader, SearchInput, Heading } from '../../components';
import { useSlidingHighlight } from '../../hooks/useSlidingHighlight';
import { ChevronDown } from 'lucide-react';
import sharedStyles from '../knowledge/styles/shared.module.css';
import styles from './AgentsPage.module.css';

const LEVELS: (AgentLevel | 'ALL')[] = ['ALL', 'L2', 'L3', 'L4', 'L5', 'L6'];

export const AgentsPage: FC = () => {
  const fetchAgents = useAgentsPageStore(state => state.fetchAgents);
  const resetFilters = useAgentsPageStore(state => state.resetFilters);
  const selectedAgent = useAgentsPageStore(state => state.selectedAgent);
  const selectAgent = useAgentsPageStore(state => state.selectAgent);
  
  const searchTerm = useAgentsPageStore(state => state.searchTerm);
  const levelFilter = useAgentsPageStore(state => state.levelFilter);
  const categoryFilter = useAgentsPageStore(state => state.categoryFilter);
  const categories = useAgentsPageStore(state => state.categories);
  
  const setSearchTerm = useAgentsPageStore(state => state.setSearchTerm);
  const setLevelFilter = useAgentsPageStore(state => state.setLevelFilter);
  const setCategoryFilter = useAgentsPageStore(state => state.setCategoryFilter);
  const fetchCategories = useAgentsPageStore(state => state.fetchCategories);

  const { filteredAgents, isLoading, error, isAnyFilterActive, totalCount, filteredCount } = useFilteredAgents();
  const [testingAgent, setTestingAgent] = useState<AgentDefinition | null>(null);
  const setTitle = usePageTitleStore(state => state.setTitle);

  const contentLayout = useThemeStore(state => state.contentLayout);

  const filterGroupRef = useRef<HTMLDivElement>(null);
  const highlightStyle = useSlidingHighlight(filterGroupRef, levelFilter, { direction: 'horizontal' });

  useEffect(() => {
    fetchAgents();
    fetchCategories();
    return () => {
      resetFilters();
      setTitle(null);
    };
  }, [fetchAgents, fetchCategories, resetFilters, setTitle]);

  useEffect(() => {
    if (selectedAgent) {
        setTitle(selectedAgent.name);
    } else {
        setTitle(null);
    }
  }, [setTitle, selectedAgent]);

  if (selectedAgent) {
      return (
          <AgentDetails
              agent={selectedAgent}
              onBack={() => selectAgent(null)}
          />
      );
  }

  const renderList = () => {
    if (isLoading) return <div className={styles.centered}><div className={styles.spinner} /></div>;
    if (error) return <div className={styles.centered}><div className={styles.errorAlert}>Не удалось загрузить список агентов: {error.message}</div></div>;

    if (filteredAgents.length === 0) {
        return <div className={styles.centered}><p>{isAnyFilterActive ? 'Агенты не найдены по заданным фильтрам.' : 'Нет зарегистрированных агентов.'}</p></div>;
    }

    return (
      <div className={styles.listWrapper}>
        <div role="grid" className={styles.grid}>
            <div role="row" className={styles.headerRow}>
              <div role="columnheader" className={styles.headerCell}>Имя агента</div>
              <div role="columnheader" className={styles.headerCell}>Описание</div>
              <div role="columnheader" className={styles.headerCell}>Последний запуск</div>
              <div role="columnheader" className={styles.headerCell}>Изменен</div>
              <div role="columnheader" className={styles.headerCell}>Создан</div>
              <div role="columnheader" className={styles.headerCell}>Слой</div>
            </div>
            <div className={styles.agentList}>
              {filteredAgents.map(agent => (
                <AgentListItem
                  key={agent.name}
                  agent={agent}
                  onTest={() => selectAgent(agent)}
                />
              ))}
            </div>
        </div>
      </div>
    );
  };

  const containerClass = `${sharedStyles.pageContainer} ${contentLayout === 'centered' ? sharedStyles.centeredLayout : ''}`;

  return (
    <div className={containerClass}>
      <SectionHeader
        isPageHeader
        title={<Heading level={2}>Каталог агентов{isAnyFilterActive ? ` (${filteredCount}/${totalCount})` : ` (${totalCount})`}</Heading>}
        actions={
          <>
            <SearchInput
              value={searchTerm}
              onChange={setSearchTerm}
              placeholder="Найти агента..."
              size="small"
            />
            
            {/* Level Filter */}
            <div ref={filterGroupRef} style={{ 
              position: 'relative', 
              display: 'inline-flex', 
              alignItems: 'center',
              backgroundColor: 'hsl(var(--secondary))',
              borderRadius: 'var(--radius)',
              padding: '0.25rem',
              border: '1px solid hsl(var(--border))'
            }} role="radiogroup" aria-label="Фильтр по уровню">
              <div style={{
                position: 'absolute',
                top: '0.25rem',
                bottom: '0.25rem',
                left: 0,
                backgroundColor: 'hsl(var(--background))',
                borderRadius: 'calc(var(--radius) - 2px)',
                boxShadow: '0 1px 3px 0 rgb(0 0 0 / 0.1), 0 1px 2px -1px rgb(0 0 0 / 0.1)',
                transition: 'transform 0.3s cubic-bezier(0.4, 0, 0.2, 1), width 0.3s cubic-bezier(0.4, 0, 0.2, 1)',
                zIndex: 1,
                ...highlightStyle
              }} aria-hidden="true" />
              {LEVELS.map(level => (
                <button
                  key={level}
                  type="button"
                  role="radio"
                  aria-checked={levelFilter === level}
                  data-highlight-id={level}
                  onClick={() => setLevelFilter(level)}
                  style={{
                    padding: '0.375rem 0.875rem',
                    border: 'none',
                    backgroundColor: 'transparent',
                    cursor: 'pointer',
                    fontSize: 'var(--font-size-sm)',
                    fontWeight: 500,
                    color: levelFilter === level ? 'hsl(var(--foreground))' : 'hsl(var(--muted-foreground))',
                    transition: 'color 0.3s ease-in-out',
                    position: 'relative',
                    zIndex: 2,
                    borderRadius: 'calc(var(--radius) - 2px)'
                  }}
                >
                  {level === 'ALL' ? 'Все уровни' : level}
                </button>
              ))}
            </div>

            {/* Category Filter */}
            <div style={{ position: 'relative', display: 'flex', alignItems: 'center' }}>
              <select
                value={categoryFilter}
                onChange={(e) => setCategoryFilter(e.target.value as AgentCategory | 'ALL')}
                style={{
                  appearance: 'none',
                  backgroundColor: 'hsl(var(--secondary))',
                  border: '1px solid hsl(var(--border))',
                  borderRadius: 'var(--radius)',
                  padding: '0.5rem 2rem 0.5rem 0.75rem',
                  fontSize: 'var(--font-size-sm)',
                  fontWeight: 500,
                  color: 'hsl(var(--foreground))',
                  cursor: 'pointer',
                  minWidth: '180px'
                }}
                aria-label="Фильтр по категории"
              >
                <option value="ALL">Все категории</option>
                {categories.map(cat => (
                  <option key={cat.name} value={cat.name}>
                    {cat.displayName} ({cat.agentCount})
                  </option>
                ))}
              </select>
              <ChevronDown size={16} style={{ 
                position: 'absolute', 
                right: '0.5rem', 
                pointerEvents: 'none',
                color: 'hsl(var(--muted-foreground))'
              }} />
            </div>
          </>
        }
      />
      <div className={sharedStyles.layout}>
        <div className={sharedStyles.content}>
          <div className={sharedStyles.contentInner}>
            {renderList()}
          </div>
        </div>
      </div>

      <AgentTestModal
        isOpen={!!testingAgent}
        onClose={() => setTestingAgent(null)}
        agent={testingAgent}
      />
    </div>
  );
};
