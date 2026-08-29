import {
  Activity,
  Bot,
  BookOpen,
  Bug,
  Database,
  ShieldAlert,
  Target,
} from 'lucide-react';
import { cspClassName } from '../../../../security/cspDynamicStyles';
import { ScenarioGeneratorContext } from '../types';
import styles from '../styles/ScenarioGeneratorPage.module.css';

interface ScenarioContextStripProps {
  context?: ScenarioGeneratorContext;
  loading?: boolean;
}

export function ScenarioContextStrip({ context, loading }: ScenarioContextStripProps) {
  if (loading && !context) {
    return (
      <section className={styles.contextStrip}>
        {Array.from({ length: 7 }).map((_, index) => (
          <div className={styles.contextPanelSkeleton} key={index} />
        ))}
      </section>
    );
  }

  if (!context) {
    return (
      <section className={styles.contextStrip} aria-label="Контекст генерации">
        <article className={styles.contextPanel}>
          <div className={styles.panelTitle}>
            <Bot size={16} />
            <span>Контекст генерации</span>
          </div>
          <strong>Данные не загружены</strong>
          <p>Выберите агента из реестра, чтобы загрузить фактический контекст.</p>
        </article>
      </section>
    );
  }

  const trend = context.recentRuns.trend ?? [];
  const agent = context.selectedAgent;
  const domainChannels = context.domain.channels ?? [];

  return (
    <section className={styles.contextStrip} aria-label="Контекст генерации">
      <article className={styles.contextPanel}>
        <div className={styles.panelTitle}>
          <Bot size={16} />
          <span>Выбранный агент</span>
        </div>
        <strong>{agent?.name || 'Агент не выбран'}</strong>
        {agent?.description && <p>{agent.description}</p>}
        {(agent?.version || agent?.level) && (
          <div className={styles.tagRow}>
            {agent?.version && <span>{agent.version}</span>}
            {agent?.level && <span>{agent.level}</span>}
          </div>
        )}
      </article>

      <article className={styles.contextPanel}>
        <div className={styles.panelTitle}>
          <Target size={16} />
          <span>Цель тестирования</span>
        </div>
        <strong>{context.testingGoal.title || 'Цель задается при запуске генерации'}</strong>
        {context.testingGoal.description && <p>{context.testingGoal.description}</p>}
      </article>

      <article className={styles.contextPanel}>
        <div className={styles.panelTitle}>
          <Database size={16} />
          <span>Домен</span>
        </div>
        <strong>{context.domain.name || 'Домен не выбран'}</strong>
        <div className={styles.tagRow}>
          {domainChannels.map((channel) => (
            <span key={channel}>{channel}</span>
          ))}
        </div>
      </article>

      <article className={styles.contextPanel}>
        <div className={styles.panelTitle}>
          <BookOpen size={16} />
          <span>Источники знаний</span>
        </div>
        <strong>{context.knowledgeSources.totalSources} источников</strong>
        <p>{context.knowledgeSources.activeSources} активных</p>
        <div className={styles.iconDots} aria-hidden="true">
          <span />
          <span />
          <span />
          <span />
        </div>
      </article>

      <article className={styles.contextPanel}>
        <div className={styles.panelTitle}>
          <Bug size={16} />
          <span>История дефектов</span>
        </div>
        <dl className={styles.miniStats}>
          <div>
            <dt>Открыто</dt>
            <dd>{context.defectHistory.openCount}</dd>
          </div>
          <div>
            <dt>Критичных</dt>
            <dd>{context.defectHistory.criticalCount}</dd>
          </div>
        </dl>
        <p>{context.defectHistory.periodLabel}</p>
      </article>

      <article className={styles.contextPanel}>
        <div className={styles.panelTitle}>
          <Activity size={16} />
          <span>Последние прогоны</span>
        </div>
        <strong>{context.recentRuns.totalRuns} прогонов</strong>
        <p>Успешность {formatPercent(context.recentRuns.successRate, false)}</p>
        <div className={styles.trendLine} aria-hidden="true">
          {trend.length > 0 ? trend.map((value, index) => (
            <i key={`${value}-${index}`} className={cspClassName({ height: `${Math.max(10, Math.min(34, value / 3))}px` })} />
          )) : null}
        </div>
      </article>

      <article className={styles.contextPanel}>
        <div className={styles.panelTitle}>
          <ShieldAlert size={16} />
          <span>Риски</span>
        </div>
        <div className={styles.riskBadges}>
          <span className={styles.highRisk}>Высокие {context.risks.highCount}</span>
          <span className={styles.mediumRisk}>Средние {context.risks.mediumCount}</span>
        </div>
        {context.risks.summary && <p>{context.risks.summary}</p>}
      </article>
    </section>
  );
}

function formatPercent(value: number, ratio = true) {
  const number = ratio && value <= 1 ? value * 100 : value;
  return `${number.toFixed(0)}%`;
}
