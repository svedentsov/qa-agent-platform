import React, { FC, useMemo, useState } from 'react';
import { useQuery, useMutation, useQueryClient } from '@tanstack/react-query';
import toast from 'react-hot-toast';
import { api } from '../../api';
import { AgentDefinition } from '../../types';
import { useAgentsPageStore } from './useAgentsPageStore'; 
import { useThemeStore } from '../../state/useThemeStore'; // <-- Импортируем стор
import { AgentListItem } from './components/AgentListItem';
import { AgentTestModal } from './components/AgentTestModal';
import { AgentsPageToolbar } from './components/AgentsPageToolbar';
import styles from './AgentsPage.module.css';

/**
 * Компонент-страница для раздела "Управление Агентами".
 * @returns {React.ReactElement}
 */
export const AgentsPage: FC = () => {
  const queryClient = useQueryClient();
  const { searchTerm, levelFilter } = useAgentsPageStore();
  const [testingAgent, setTestingAgent] = useState<AgentDefinition | null>(null);

  // Подписываемся на изменение режима макета
  const contentLayout = useThemeStore(state => state.contentLayout);

  const { data, isLoading, error } = useQuery({
    queryKey: ['agents'],
    queryFn: api.getAgents,
  });

  const deleteMutation = useMutation({
    mutationFn: api.deleteAgent,
    onSuccess: (_, agentName) => {
      toast.success(`Агент "${agentName}" удален.`);
      queryClient.invalidateQueries({ queryKey: ['agents'] });
    },
    onError: (err: Error, agentName) => {
      toast.error(`Не удалось удалить агента "${agentName}": ${err.message}`);
    },
  });

  const filteredAgents = useMemo(() => {
    if (!data) return [];
    let filtered = [...data];
    if (levelFilter !== 'ALL') {
      filtered = filtered.filter(agent => agent.level === levelFilter);
    }
    if (searchTerm) {
      filtered = filtered.filter(agent =>
        agent.name.toLowerCase().includes(searchTerm.toLowerCase()) ||
        agent.description.toLowerCase().includes(searchTerm.toLowerCase())
      );
    }
    return filtered.sort((a, b) => a.name.localeCompare(b.name));
  }, [data, searchTerm, levelFilter]);

  const handleDelete = (agent: AgentDefinition) => {
    if (window.confirm(`Вы уверены, что хотите удалить агента "${agent.name}"?`)) {
      deleteMutation.mutate(agent.name);
    }
  };
  
  const totalAgents = data?.length ?? 0;
  const shownAgents = filteredAgents.length;
  const isFiltered = searchTerm || levelFilter !== 'ALL';
  const titleCount = useMemo(() => {
    if (isLoading || totalAgents === 0) return '';
    if (isFiltered) return `(${shownAgents}/${totalAgents})`;
    return `(${totalAgents})`;
  }, [totalAgents, shownAgents, isFiltered, isLoading]);

  const renderContent = () => {
    if (isLoading) return <div className={styles.centered}><div className={styles.spinner} /></div>;
    if (error) return <div className={styles.centered}><div className={styles.errorAlert}>Не удалось загрузить список агентов: {error.message}</div></div>;
    if (filteredAgents.length === 0) return <div className={styles.centered}><p>{searchTerm || levelFilter !== 'ALL' ? 'Агенты не найдены.' : 'Нет зарегистрированных агентов.'}</p></div>;
    return (
      <div className={styles.agentListContainer}>
        <div className={styles.listHeader}>
          <div>Агент</div>
          <div>Класс реализации</div>
        </div>
        <div className={styles.agentList}>
          {filteredAgents.map(agent => (
            <AgentListItem
              key={agent.name}
              agent={agent}
              onTest={() => setTestingAgent(agent)}
              onDelete={() => handleDelete(agent)}
            />
          ))}
        </div>
      </div>
    );
  };
  
  // Динамически применяем класс для центрирования
  const containerClass = `${styles.agentsContainer} ${contentLayout === 'centered' ? styles.centeredLayout : ''}`;

  return (
    <div className={containerClass}>
        <div className={styles.pageHeader}>
            <h1 className={styles.pageTitle}>Каталог агентов {titleCount}</h1>
            <AgentsPageToolbar />
        </div>
      {renderContent()}
      <AgentTestModal
        isOpen={!!testingAgent}
        onClose={() => setTestingAgent(null)}
        agent={testingAgent}
      />
    </div>
  );
};
