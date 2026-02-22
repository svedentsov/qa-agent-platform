import React, { FC, useEffect, useState } from 'react';
import { AgentDefinition } from '../../types';
import { useAgentsPageStore, useFilteredAgents } from './useAgentsPageStore';
import { useThemeStore } from '../../state/useThemeStore';
import { usePageTitleStore } from '../../state/usePageTitleStore';
import { AgentListItem } from './components/AgentListItem';
import { AgentTestModal } from './components/AgentTestModal';
import { AgentDetails } from './AgentDetails';
import sharedStyles from '../knowledge/styles/shared.module.css';
import styles from './AgentsPage.module.css';

export const AgentsPage: FC = () => {
  const fetchAgents = useAgentsPageStore(state => state.fetchAgents);
  const resetFilters = useAgentsPageStore(state => state.resetFilters);
  const selectedAgent = useAgentsPageStore(state => state.selectedAgent);
  const selectAgent = useAgentsPageStore(state => state.selectAgent);

  const { filteredAgents, isLoading, error, isAnyFilterActive } = useFilteredAgents();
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
