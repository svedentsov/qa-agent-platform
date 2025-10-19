import React, { FC, useState, useMemo } from 'react';
import { useQuery, useMutation, useQueryClient } from '@tanstack/react-query';
import toast from 'react-hot-toast';
import { api } from '../../api';
import { AgentDefinition, AgentLevel } from '../../types';
import { AgentListItem } from './components/AgentListItem';
import { AgentTestModal } from './components/AgentTestModal';
import { AgentsToolbar } from './components/AgentsToolbar';
import styles from './AgentsPage.module.css';

/**
 * Компонент-страница для раздела "Управление Агентами".
 * Отвечает за загрузку данных о зарегистрированных агентах и их отображение.
 * @returns {React.ReactElement}
 */
export const AgentsPage: FC = () => {
  const queryClient = useQueryClient();
  const [searchTerm, setSearchTerm] = useState('');
  const [levelFilter, setLevelFilter] = useState<AgentLevel | 'ALL'>('ALL');
  const [testingAgent, setTestingAgent] = useState<AgentDefinition | null>(null);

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

  const renderContent = () => {
    if (isLoading) return <div className={styles.centered}><div className={styles.spinner} /></div>;
    if (error) return <div className={styles.centered}><div className={styles.errorAlert}>Не удалось загрузить список агентов: {error.message}</div></div>;
    if (filteredAgents.length === 0) return <div className={styles.centered}><p>{searchTerm || levelFilter !== 'ALL' ? 'Агенты не найдены.' : 'Нет зарегистрированных агентов.'}</p></div>;

    return (
      <div className={`${styles.agentListContainer} customScrollbar`}>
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

  const totalAgents = data?.length || 0;
  const shownAgents = filteredAgents.length;
  const isFiltered = searchTerm || levelFilter !== 'ALL';
  const titleCount = isFiltered ? `(${shownAgents}/${totalAgents})` : `(${totalAgents})`;

  return (
    <>
      <div className={styles.agentsContainer}>
        <header className={styles.header}>
            <div className={styles.headerContent}>
                <h1 className={styles.title}>
                    Каталог агентов {totalAgents > 0 ? titleCount : ''}
                </h1>
                <AgentsToolbar
                    searchTerm={searchTerm}
                    onSearchChange={setSearchTerm}
                    levelFilter={levelFilter}
                    onLevelChange={setLevelFilter}
                />
            </div>
        </header>
        <main className={styles.content}>
            {renderContent()}
        </main>
      </div>
      <AgentTestModal
        isOpen={!!testingAgent}
        onClose={() => setTestingAgent(null)}
        agent={testingAgent}
      />
    </>
  );
};
