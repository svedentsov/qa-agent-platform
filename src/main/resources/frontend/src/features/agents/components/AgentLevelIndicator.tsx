import React, { FC, useMemo, memo } from 'react';
import { AgentLevel } from '../../../types';
import { Tooltip } from '../../../components/Tooltip';
import styles from './AgentLevelIndicator.module.css';

/**
 * Пропсы компонента индикатора уровня.
 */
interface AgentLevelIndicatorProps {
  /** Уровень агента (L2-L6). */
  level: AgentLevel;
}

interface LevelConfig {
  count: number;
  title: string;
  description: string;
}

const LEVEL_MAP: Record<AgentLevel, LevelConfig> = {
  'L2': {
    count: 2,
    title: 'Уровень L2: Инструменты (Tools)',
    description: 'Атомарные, детерминированные или AI-управляемые "инструменты", выполняющие одну простую, четко определенную функцию (например, получить diff из Git, создать тикет в Jira).'
  },
  'L3': {
    count: 3,
    title: 'Уровень L3: Специалисты (Specialists)',
    description: 'Агенты, обладающие глубокой экспертизой в одной узкой области (например, анализ безопасности, оценка производительности). Выполняют сложный анализ и генерируют отчеты.'
  },
  'L4': {
    count: 4,
    title: 'Уровень L4: Оркестраторы (Orchestrators)',
    description: 'Мета-агенты, отвечающие за решение одной сложной, многоэтапной задачи. Декомпозируют цель, строят динамический план (DAG) и контролируют его выполнение.'
  },
  'L5': {
    count: 5,
    title: 'Уровень L5: Губернаторы (Governors)',
    description: 'Стратегические мета-агенты, оперирующие на уровне всего портфеля проектов. Анализируют сводные данные и формируют высокоуровневые роадмапы.'
  },
  'L6': {
    count: 6,
    title: 'Уровень L6: Ядро Сознания (Core)',
    description: 'Мета-когнитивный слой, отвечающий за саморефлексию, автономную постановку целей и управление состоянием всей системы.'
  },
};

const SEGMENTS = Array.from({ length: 6 }, (_, i) => i);

const Segment = memo(({ isActive, levelIndex }: { isActive: boolean; levelIndex: number }) => (
  <div
    className={`${styles.segment} ${isActive ? styles.active : ''}`}
    style={{ '--level-index': levelIndex } as React.CSSProperties}
    aria-hidden="true"
  />
));

export const AgentLevelIndicator: FC<AgentLevelIndicatorProps> = memo(({ level }) => {
  const config = LEVEL_MAP[level] || LEVEL_MAP['L2'];

  const tooltipContent = useMemo(() => (
    <div className={styles.tooltipContent}>
      <h4>{config.title}</h4>
      <p>{config.description}</p>
    </div>
  ), [config]);

  return (
    <Tooltip content={tooltipContent} position="top">
      <div
        className={styles.indicatorContainer}
        role="img"
        aria-label={`Уровень агента: ${level}. ${config.title}`}
      >
        {SEGMENTS.map(index => (
          <Segment
            key={index}
            isActive={index < config.count}
            levelIndex={index}
          />
        ))}
      </div>
    </Tooltip>
  );
});
