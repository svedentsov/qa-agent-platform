import React, { FC } from 'react';
import { Cpu } from 'lucide-react';
import { AgentDefinition } from '../../../types';
import { AgentLevelIndicator } from './AgentLevelIndicator';
import styles from './AgentListItem.module.css';

interface AgentListItemProps {
  agent: AgentDefinition;
  onTest: () => void;
}

/**
 * Строка таблицы агентов.
 */
export const AgentListItem: FC<AgentListItemProps> = ({ agent, onTest }) => {
  return (
      <div
        role="row"
        className={styles.row}
        onClick={onTest}
        title={`Нажмите для тестирования агента ${agent.name}`}
        tabIndex={0}
        onKeyDown={(e) => (e.key === 'Enter' || e.key === ' ') && onTest()}
      >
        <div role="gridcell">
            <div className={styles.mainInfo}>
              <div className={styles.iconWrapper}>
                <Cpu size={18} />
              </div>
              <h3 className={styles.agentName}>{agent.name}</h3>
            </div>
        </div>

        <div role="gridcell">
            <p className={styles.agentDescription}>{agent.description}</p>
        </div>

        <div role="gridcell" className={styles.levelCell}>
            <AgentLevelIndicator level={agent.level} />
        </div>
      </div>
  );
};
