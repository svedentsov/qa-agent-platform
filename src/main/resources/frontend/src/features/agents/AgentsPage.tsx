import React, { FC, useEffect, useState } from 'react';
import { useMutation, useQueryClient } from '@tanstack/react-query';
import toast from 'react-hot-toast';
import { api } from '../../api';
import { AgentDefinition } from '../../types';
import { useAgentsPageStore, useFilteredAgents } from './useAgentsPageStore';
import { useThemeStore } from '../../state/useThemeStore';
import { usePageTitleStore } from '../../state/usePageTitleStore';
import { AgentListItem } from './components/AgentListItem';
import { AgentTestModal } from './components/AgentTestModal';
import styles from './AgentsPage.module.css';

export const AgentsPage: FC = () => {
  const queryClient = useQueryClient();
  const fetchAgents = useAgentsPageStore(state => state.fetchAgents);
  const resetFilters = useAgentsPageStore(state => state.resetFilters);
  const { filteredAgents, isLoading, error, totalCount, filteredCount, isLevelFilterActive } = useFilteredAgents();
  const [testingAgent, setTestingAgent] = useState<AgentDefinition | null>(null);
  const setTitle = usePageTitleStore(state => state.setTitle);

  const contentLayout = useThemeStore(state => state.contentLayout);

  useEffect(() => {
    fetchAgents();
    return () => {
      resetFilters();
      setTitle(null);
    };
  }, [fetchAgents, resetFilters, setTitle]);

  useEffect(() => {
    const countSuffix = isLevelFilterActive ? ` (${filteredCount}/${totalCount})` : ` (${totalCount})`;
    setTitle(`Каталог агентов${countSuffix}`);
  }, [totalCount, filteredCount, isLevelFilterActive, setTitle]);

  const renderContent = () => {
    if (isLoading) return <div className={styles.centered}><div className={styles.spinner} /></div>;
    if (error) return <div className={styles.centered}><div className={styles.errorAlert}>Не удалось загрузить список агентов: {error.message}</div></div>;

    const { searchTerm, levelFilter } = useAgentsPageStore.getState();
    const isFiltered = searchTerm || levelFilter !== 'ALL';

    if (filteredAgents.length === 0) {
        return <div className={styles.centered}><p>{isFiltered ? 'Агенты не найдены.' : 'Нет зарегистрированных агентов.'}</p></div>;
    }

    return (
      <div className={styles.agentListContainer}>
        <div role="grid" className={styles.grid}>
            <div role="row" className={styles.listHeader}>
              <div role="columnheader" className={styles.headerCell}>Название</div>
              <div role="columnheader" className={styles.headerCell}>Описание</div>
              <div role="columnheader" className={styles.headerCell}>Слой</div>
            </div>
            <div className={styles.agentList}>
              {filteredAgents.map(agent => (
                <AgentListItem
                  key={agent.name}
                  agent={agent}
                  onTest={() => setTestingAgent(agent)}
                />
              ))}
            </div>
        </div>
      </div>
    );
  };

  const containerClass = `${styles.agentsContainer} ${contentLayout === 'centered' ? styles.centeredLayout : ''}`;

  return (
    <div className={containerClass}>
      {renderContent()}
      <AgentTestModal
        isOpen={!!testingAgent}
        onClose={() => setTestingAgent(null)}
        agent={testingAgent}
      />
    </div>
  );
};
