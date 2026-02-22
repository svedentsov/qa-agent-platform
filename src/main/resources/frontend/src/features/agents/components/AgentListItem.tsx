import React, { FC, memo, KeyboardEvent } from 'react';
import { Cpu } from 'lucide-react';
import { AgentDefinition } from '../../../types';
import { AgentLevelIndicator } from './AgentLevelIndicator';
import { CategoryBadge } from './CategoryBadge';
import { useAgentsPageStore } from '../useAgentsPageStore';
import { formatDate } from '../../../utils/formatters';
import styles from './AgentListItem.module.css';

interface AgentListItemProps {
  agent: AgentDefinition;
  onTest: () => void;
}

export const AgentListItem: FC<AgentListItemProps> = memo(({ agent, onTest }) => {
  const categories = useAgentsPageStore(state => state.categories);
  const setCategoryFilter = useAgentsPageStore(state => state.setCategoryFilter);
  
  const categoryInfo = categories.find(c => c.name === agent.category);

  const handleKeyDown = (e: KeyboardEvent<HTMLDivElement>) => {
    if (e.key === 'Enter' || e.key === ' ') {
      e.preventDefault();
      onTest();
    }
  };

  const handleCategoryClick = (e: React.MouseEvent) => {
    e.stopPropagation();
    if (agent.category) {
      setCategoryFilter(agent.category);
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
              <div className={styles.nameWrapper}>
                <h3 className={styles.agentName}>{agent.name}</h3>
                {agent.category && (
                  <CategoryBadge 
                    category={agent.category} 
                    categoryInfo={categoryInfo}
                    size="sm"
                    onClick={handleCategoryClick}
                  />
                )}
              </div>
            </div>
        </div>

        <div role="gridcell">
            <p className={styles.agentDescription}>{agent.description}</p>
            {agent.tags && agent.tags.length > 0 && (
              <div className={styles.tags}>
                {agent.tags.slice(0, 3).map((tag, idx) => (
                  <span key={idx} className={styles.tag}>{tag}</span>
                ))}
                {agent.tags.length > 3 && (
                  <span className={styles.tagMore}>+{agent.tags.length - 3}</span>
                )}
              </div>
            )}
        </div>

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