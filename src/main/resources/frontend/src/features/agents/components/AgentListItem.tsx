import React, { FC } from 'react';
import { Cpu } from 'lucide-react';
import { AgentDefinition } from '../../../types';
import { AgentLevelIndicator } from './AgentLevelIndicator';
import styles from './AgentListItem.module.css';

/**
 * @interface AgentListItemProps
 * @description Пропсы для компонента AgentListItem.
 */
interface AgentListItemProps {
  /** @param {AgentDefinition} agent - Объект с данными об агенте. */
  agent: AgentDefinition;
  onTest: () => void;
}

/**
 * Презентационный компонент для отображения одного AI-агента в виде строки списка.
 * @param {AgentListItemProps} props - Пропсы компонента.
 * @returns {React.ReactElement}
 */
export const AgentListItem: FC<AgentListItemProps> = ({ agent, onTest }) => {
  return (
      <button className={styles.agentRowButton} onClick={onTest} title={`Тестировать агент ${agent.name}`}>
        <div className={styles.mainInfo}>
          <div className={styles.iconWrapper}>
            <Cpu size={20} />
          </div>
          <div className={styles.textInfo}>
            <h3 className={styles.agentName}>{agent.name}</h3>
          </div>
        </div>
        <p className={styles.agentDescription}>{agent.description}</p>
        <div className={styles.levelCell}>
            <AgentLevelIndicator level={agent.level} />
        </div>
      </button>
  );
};
