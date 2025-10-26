import React, { FC, useState, useMemo } from 'react';
import { Info, Plus } from 'lucide-react';
import { AgentLevel } from '../../../types';
import { Tooltip } from '../../../components/Tooltip';
import { SearchInput } from '../../../components/SearchInput';
import { AddAgentModal } from './AddAgentModal';
import { useAgentsPageStore } from '../useAgentsPageStore';
import styles from './AgentsPageToolbar.module.css';

const LEVELS: (AgentLevel | 'ALL')[] = ['ALL', 'L2', 'L3', 'L4', 'L5', 'L6'];

const LevelTooltipContent = () => (
    <div className={styles.tooltipContent}>
        <h4>Иерархия Агентов</h4>
        <p><strong>L6 (Ядро):</strong> Мета-когнитивный слой самоанализа.</p>
        <p><strong>L5 (Губернаторы):</strong> Стратегические мета-агенты.</p>
        <p><strong>L4 (Оркестраторы):</strong> Мета-агенты для сложных задач.</p>
        <p><strong>L3 (Специалисты):</strong> Агенты с глубокой экспертизой.</p>
        <p><strong>L2 (Инструменты):</strong> Атомарные "инструменты".</p>
    </div>
);

/**
 * Единая панель инструментов для страницы "Каталог Агентов".
 * Содержит все локальные действия: поиск, фильтрацию и добавление нового агента.
 * @returns {React.ReactElement}
 */
export const AgentsPageToolbar: FC = () => {
    const [isAddModalOpen, setIsAddModalOpen] = useState(false);
    const { searchTerm, setSearchTerm, levelFilter, setLevelFilter } = useAgentsPageStore();

    return (
    <>
      <div className={styles.toolbar}>
          <div className={styles.searchWrapper}>
              <SearchInput
                  value={searchTerm}
                  onChange={setSearchTerm}
                  placeholder="Найти агента..."
              />
          </div>
          <Tooltip content={<LevelTooltipContent />} position="bottom">
              <button className={styles.infoButton} aria-label="Информация об уровнях агентов">
                  <Info size={18} />
              </button>
          </Tooltip>
          <div className={styles.filterGroup}>
              {LEVELS.map(level => (
                  <button
                      key={level}
                      onClick={() => setLevelFilter(level)}
                      className={`${styles.filterButton} ${levelFilter === level ? styles.active : ''}`}
                  >
                      {level === 'ALL' ? 'Все' : level}
                  </button>
              ))}
          </div>
          <button className={styles.addButton} onClick={() => setIsAddModalOpen(true)}>
            <Plus size={16} /> Добавить
          </button>
      </div>
      <AddAgentModal isOpen={isAddModalOpen} onClose={() => setIsAddModalOpen(false)} />
    </>
  );
};
