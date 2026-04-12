import React, { FC, memo, useCallback, useLayoutEffect, useMemo, useRef, useState } from 'react';
import { createPortal } from 'react-dom';
import { AgentLevel } from '../../../types';
import tooltipStyles from '../../../components/shared/tooltip.module.css';
import styles from './AgentLevelIndicator.module.css';

interface AgentLevelIndicatorProps {
  level: AgentLevel;
}

interface LevelConfig {
  count: number;
  title: string;
  description: string;
}

const LEVEL_MAP: Record<AgentLevel, LevelConfig> = {
  L2: {
    count: 2,
    title: 'Уровень L2: Инструменты (Tools)',
    description:
      'Атомарные, детерминированные или AI-управляемые инструменты, выполняющие одну простую и четко определенную функцию.',
  },
  L3: {
    count: 3,
    title: 'Уровень L3: Специалисты (Specialists)',
    description:
      'Агенты с глубокой экспертизой в узкой области, выполняют сложный анализ и генерируют специализированные отчеты.',
  },
  L4: {
    count: 4,
    title: 'Уровень L4: Оркестраторы (Orchestrators)',
    description:
      'Мета-агенты, декомпозирующие сложную задачу на этапы, строящие план и контролирующие выполнение workflow.',
  },
  L5: {
    count: 5,
    title: 'Уровень L5: Губернаторы (Governors)',
    description:
      'Стратегические мета-агенты, анализирующие данные на уровне портфеля проектов и формирующие роадмапы.',
  },
  L6: {
    count: 6,
    title: 'Уровень L6: Ядро Сознания (Core)',
    description:
      'Мета-когнитивный слой, отвечающий за саморефлексию, автономную постановку целей и управление состоянием системы.',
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
  const config = LEVEL_MAP[level] || LEVEL_MAP.L2;
  const [showTooltip, setShowTooltip] = useState(false);
  const [tooltipPos, setTooltipPos] = useState({ top: 0, left: 0 });
  const triggerRef = useRef<HTMLDivElement>(null);
  const tooltipRef = useRef<HTMLDivElement>(null);
  const tooltipRoot = document.getElementById('tooltip-root');

  const calculatePosition = useCallback(() => {
    if (!triggerRef.current || !tooltipRef.current) return;

    const triggerRect = triggerRef.current.getBoundingClientRect();
    const tooltipRect = tooltipRef.current.getBoundingClientRect();
    const space = 8;

    let top = triggerRect.top - tooltipRect.height - space;
    let left = triggerRect.left + (triggerRect.width - tooltipRect.width) / 2;

    if (left < space) left = space;
    if (left + tooltipRect.width > window.innerWidth - space) {
      left = window.innerWidth - tooltipRect.width - space;
    }
    if (top < space) top = triggerRect.bottom + space;

    setTooltipPos({ top, left });
  }, []);

  useLayoutEffect(() => {
    if (showTooltip) calculatePosition();
  }, [showTooltip, calculatePosition]);

  const tooltipContent = useMemo(
    () => (
      <div className={tooltipStyles.tooltipSection}>
        <div className={tooltipStyles.tooltipTitle}>{config.title}</div>
        <div>{config.description}</div>
      </div>
    ),
    [config]
  );

  return (
    <>
      <div
        ref={triggerRef}
        className={styles.cellContainer}
        onMouseEnter={() => setShowTooltip(true)}
        onMouseLeave={() => setShowTooltip(false)}
        role="img"
        aria-label={`Уровень агента: ${level}. ${config.title}`}
      >
        <div className={styles.indicatorContainer}>
          {SEGMENTS.map((index) => (
            <Segment key={index} isActive={index < config.count} levelIndex={index} />
          ))}
        </div>
      </div>

      {tooltipRoot &&
        createPortal(
          <div
            ref={tooltipRef}
            className={`${tooltipStyles.tooltipPortal} ${showTooltip ? tooltipStyles.visible : ''}`}
            style={{ top: tooltipPos.top, left: tooltipPos.left }}
            role="tooltip"
          >
            <div className={tooltipStyles.tooltipBody}>{tooltipContent}</div>
          </div>,
          tooltipRoot
        )}
    </>
  );
});
