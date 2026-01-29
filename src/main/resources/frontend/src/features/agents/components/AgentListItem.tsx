import React, { FC, memo, KeyboardEvent } from 'react';
import { Cpu } from 'lucide-react';
import { AgentDefinition } from '../../../types';
import { AgentLevelIndicator } from './AgentLevelIndicator';
import { formatDate } from '../../../utils/formatters';
import styles from './AgentListItem.module.css';

interface AgentListItemProps {
  agent: AgentDefinition;
  onTest: () => void;
}

export const AgentListItem: FC<AgentListItemProps> = memo(({ agent, onTest }) => {

  const handleKeyDown = (e: KeyboardEvent<HTMLDivElement>) => {
    if (e.key === 'Enter' || e.key === ' ') {
      e.preventDefault();
      onTest();
    }
  };

  return (
      <div
        role="row"
        className={styles.row}
        onClick={onTest}
        title={`Нажмите для тестирования агента ${agent.name}`}
        tabIndex={0}
        onKeyDown={handleKeyDown}
        aria-label={`${agent.name}, уровень ${agent.level}`}
      >
        <div role="gridcell">
            <div className={styles.mainInfo}>
              <div className={styles.iconWrapper} aria-hidden="true">
                <Cpu size={18} />
              </div>
              <h3 className={styles.agentName}>{agent.name}</h3>
            </div>
        </div>

        <div role="gridcell">
            <p className={styles.agentDescription}>{agent.description}</p>
        </div>

        {/* Новые колонки с датами */}
        <div role="gridcell">
            <span className={styles.dateText}>
                {agent.lastRunAt ? formatDate(agent.lastRunAt) : '—'}
            </span>
        </div>

        <div role="gridcell">
             <span className={styles.dateText}>
                 {agent.updatedAt ? formatDate(agent.updatedAt) : '—'}
             </span>
        </div>

        <div role="gridcell">
             <span className={styles.dateText}>
                 {agent.createdAt ? formatDate(agent.createdAt) : '—'}
             </span>
        </div>

        <div role="gridcell" className={styles.levelCell}>
            <AgentLevelIndicator level={agent.level} />
        </div>
      </div>
  );
});

AgentListItem.displayName = 'AgentListItem';
