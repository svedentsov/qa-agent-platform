import React, { FC, useRef } from 'react';
import { AgentLevel } from '../../../types';
import { Tooltip } from '../../../components/Tooltip';
import { useSuperellipse } from '../../../hooks/useSuperellipse';
import containerStyles from '../../../components/SuperellipseContainer.module.css';
import styles from './AgentLevelIndicator.module.css';

/**
 * @interface AgentLevelIndicatorProps
 * @description Пропсы для компонента индикатора уровня агента.
 */
interface AgentLevelIndicatorProps {
  /** @param {AgentLevel} level - Уровень агента (L2-L6). */
  level: AgentLevel;
}

const LEVEL_CONFIG: Record<AgentLevel, { count: number; description: React.ReactNode }> = {
    'L2': { count: 2, description: (
        <>
            <h4>Уровень L2: Инструменты (Tools)</h4>
            <p>Атомарные, детерминированные или AI-управляемые "инструменты", выполняющие одну простую, четко определенную функцию (например, получить diff из Git, создать тикет в Jira).</p>
        </>
    )},
    'L3': { count: 3, description: (
        <>
            <h4>Уровень L3: Специалисты (Specialists)</h4>
            <p>Агенты, обладающие глубокой экспертизой в одной узкой области (например, анализ безопасности, оценка производительности). Они выполняют сложный анализ и генерируют отчеты или артефакты.</p>
        </>
    )},
    'L4': { count: 4, description: (
        <>
            <h4>Уровень L4: Оркестраторы (Orchestrators)</h4>
            <p>Мета-агенты, отвечающие за решение одной сложной, многоэтапной задачи. Они декомпозируют цель, строят динамический план (DAG) из L2/L3-агентов и контролируют его выполнение.</p>
        </>
    )},
    'L5': { count: 5, description: (
        <>
            <h4>Уровень L5: Губернаторы (Governors)</h4>
            <p>Стратегические мета-агенты, оперирующие на уровне всего портфеля проектов. Они принимают бизнес-цели, анализируют сводные данные и формируют высокоуровневые роадмапы.</p>
        </>
    )},
    'L6': { count: 6, description: (
        <>
            <h4>Уровень L6: Ядро Сознания (Core)</h4>
            <p>Мета-когнитивный слой, отвечающий за саморефлексию, автономную постановку целей и управление "эмоциональным" состоянием всей системы.</p>
        </>
    )},
};

/**
 * @description Внутренний компонент для одного сегмента индикатора.
 */
const Segment: FC<{ isActive: boolean; levelIndex: number }> = ({ isActive, levelIndex }) => {
    const ref = useRef<HTMLDivElement>(null);
    useSuperellipse(ref);
    return (
        <div
            ref={ref}
            className={`${styles.segment} ${containerStyles.container} ${isActive ? styles.active : ''}`}
            style={{ '--level-index': levelIndex } as React.CSSProperties}
        />
    );
};


/**
 * Атомарный компонент для визуального отображения иерархического уровня агента.
 * Использует шкалу из сегментов с цветовой градацией для интуитивного восприятия.
 *
 * @param {AgentLevelIndicatorProps} props - Пропсы компонента.
 * @returns {React.ReactElement}
 */
export const AgentLevelIndicator: FC<AgentLevelIndicatorProps> = ({ level }) => {
    const config = LEVEL_CONFIG[level] || LEVEL_CONFIG['L2'];
    const segments = Array.from({ length: 6 }, (_, i) => i);

    return (
        <Tooltip content={<div className={styles.tooltipContent}>{config.description}</div>} position="top">
            <div className={styles.indicatorContainer} aria-label={`Уровень ${level}`}>
                {segments.map(index => (
                    <Segment
                        key={index}
                        isActive={index < config.count}
                        levelIndex={index}
                    />
                ))}
            </div>
        </Tooltip>
    );
};
