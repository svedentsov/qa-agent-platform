import React, { FC, useRef } from 'react';
import { Cpu, Trash2 } from 'lucide-react';
import { AgentDefinition, AgentLevel } from '../../../types';
import { useContextMenu } from '../../../hooks/useContextMenu';
import styles from './AgentListItem.module.css';

/**
 * @interface AgentListItemProps
 * @description Пропсы для компонента AgentListItem.
 */
interface AgentListItemProps {
  /** @param {AgentDefinition} agent - Объект с данными об агенте. */
  agent: AgentDefinition;
  onTest: () => void;
  onDelete: () => void;
}

/**
 * Возвращает CSS-класс для цветового кодирования уровня агента.
 * @param {AgentLevel} level - Уровень агента.
 * @returns {string} Имя CSS-класса.
 */
const getLevelColorClass = (level: AgentLevel): string => {
    switch (level) {
        case 'L2': return styles.l2;
        case 'L3': return styles.l3;
        case 'L4': return styles.l4;
        case 'L5': return styles.l5;
        case 'L6': return styles.l6;
        default: return '';
    }
};

/**
 * Презентационный компонент для отображения одного AI-агента в виде строки списка.
 * @param {AgentListItemProps} props - Пропсы компонента.
 * @returns {React.ReactElement}
 */
export const AgentListItem: FC<AgentListItemProps> = ({ agent, onTest, onDelete }) => {
  const menuRef = useRef<HTMLDivElement>(null);
  const { menuState, openMenu, closeMenu } = useContextMenu<AgentDefinition>(menuRef);

  const handleContextMenu = (e: React.MouseEvent) => {
    e.preventDefault();
    e.stopPropagation();
    openMenu(e, agent);
  };

  const handleDelete = () => {
    onDelete();
    closeMenu();
  };

  return (
    <>
      <button className={styles.agentRowButton} onClick={onTest} onContextMenu={handleContextMenu}>
        <div className={styles.mainInfo}>
          <div className={styles.iconWrapper}>
            <Cpu size={20} />
          </div>
          <div className={styles.textInfo}>
            <div className={styles.agentNameWrapper}>
                <h3 className={styles.agentName}>{agent.name}</h3>
                <span className={`${styles.levelBadge} ${getLevelColorClass(agent.level)}`}>{agent.level}</span>
            </div>
            <p className={styles.agentDescription}>{agent.description}</p>
          </div>
        </div>
        <code className={styles.agentClass}>{agent.implementationClass}</code>
      </button>

      {menuState.show && menuState.item?.name === agent.name && (
        <div ref={menuRef} className={styles.contextMenu} style={{ top: menuState.y, left: menuState.x }}>
          <button className={`${styles.contextMenuItem} ${styles.danger}`} onClick={handleDelete}>
            <Trash2 size={14} /> Удалить
          </button>
        </div>
      )}
    </>
  );
};
