import React, { FC } from 'react';
import { Info } from 'lucide-react';
import { SearchInput } from '../../../components/SearchInput';
import { AgentLevel } from '../../../types';
import { Tooltip } from '../../../components/Tooltip';
import styles from './AgentsToolbar.module.css';

/**
 * @interface AgentsToolbarProps
 * @description Пропсы для панели инструментов на странице агентов.
 */
interface AgentsToolbarProps {
  searchTerm: string;
  onSearchChange: (value: string) => void;
  levelFilter: AgentLevel | 'ALL';
  onLevelChange: (level: AgentLevel | 'ALL') => void;
}

const LEVELS: (AgentLevel | 'ALL')[] = ['ALL', 'L2', 'L3', 'L4', 'L5'];

/**
 * @description Контент для всплывающей подсказки, объясняющей уровни агентов.
 */
const LevelTooltipContent = () => (
    <div className={styles.tooltipContent}>
        <h4>Иерархия Агентов</h4>
        <p><strong>L5 (Губернаторы):</strong> Стратегические мета-агенты, оперирующие на уровне всего портфеля проектов.</p>
        <p><strong>L4 (Оркестраторы):</strong> Мета-агенты для решения одной сложной, многоэтапной задачи.</p>
        <p><strong>L3 (Специалисты):</strong> Агенты с глубокой экспертизой в одной узкой области (например, анализ безопасности).</p>
        <p><strong>L2 (Инструменты):</strong> Атомарные "инструменты", выполняющие одну простую функцию (например, получить diff из Git).</p>
    </div>
);

/**
 * Компонент панели инструментов для страницы "Управление Агентами".
 * @param {AgentsToolbarProps} props - Пропсы компонента.
 * @returns {React.ReactElement}
 */
export const AgentsToolbar: FC<AgentsToolbarProps> = ({ searchTerm, onSearchChange, levelFilter, onLevelChange }) => {
  return (
    <div className={styles.toolbar}>
        <div className={styles.leftSection}>
            <Tooltip content={<LevelTooltipContent />} position="bottom">
                <button className={styles.infoButton} aria-label="Информация об уровнях агентов">
                    <Info size={18} />
                </button>
            </Tooltip>
            <div className={styles.filterGroup}>
                {LEVELS.map(level => (
                    <button
                        key={level}
                        onClick={() => onLevelChange(level)}
                        className={`${styles.filterButton} ${levelFilter === level ? styles.active : ''}`}
                    >
                        {level === 'ALL' ? 'Все' : level}
                    </button>
                ))}
            </div>
        </div>
        <div className={styles.searchWrapper}>
            <SearchInput value={searchTerm} onChange={onSearchChange} placeholder="Найти агента..." />
        </div>
    </div>
  );
};
