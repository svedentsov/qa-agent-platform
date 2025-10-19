import React, { FC } from 'react';
import { Cpu, Trash2, TestTube } from 'lucide-react';
import { AgentDefinition } from '../../../types';
import styles from './AgentCard.module.css';

/**
 * @interface AgentCardProps
 * @description Пропсы для компонента AgentCard.
 */
interface AgentCardProps {
  /** @param {AgentDefinition} agent - Объект с данными об агенте. */
  agent: AgentDefinition;
  onTest: () => void;
  onDelete: () => void;
}

/**
 * Презентационный компонент для отображения карточки одного AI-агента.
 * @param {AgentCardProps} props - Пропсы компонента.
 * @returns {React.ReactElement}
 */
export const AgentCard: FC<AgentCardProps> = ({ agent, onTest, onDelete }) => {
  return (
    <div className={styles.agentCard}>
      <header className={styles.cardHeader}>
        <div className={styles.iconWrapper}>
          <Cpu size={20} />
        </div>
        <h3 className={styles.agentName}>{agent.name}</h3>
      </header>
      <p className={styles.agentDescription}>{agent.description}</p>
      <footer className={styles.cardFooter}>
        <code className={styles.agentClass}>{agent.implementationClass}</code>
        <div className={styles.actions}>
          <button onClick={onDelete} className={`${styles.actionButton} ${styles.deleteButton}`} title="Удалить агента">
            <Trash2 size={16} />
          </button>
          <button onClick={onTest} className={styles.actionButton} title="Тестировать агента">
            <TestTube size={16} />
          </button>
        </div>
      </footer>
    </div>
  );
};
