import React from 'react';
import { useQuery } from '@tanstack/react-query';
import { ArrowLeft, GitCompare, TriangleAlert } from 'lucide-react';
import { useRouter } from '../../hooks/useRouter';
import { compareAIAgentTestingRuns } from './api';
import { RunComparisonSideDto } from './types';
import styles from './AIAgentTestingRunAnalysis.module.css';

const formatDuration = (ms?: number | null): string => {
  if (ms == null) return 'нет данных';
  if (ms < 1000) return `${ms} мс`;
  return `${(ms / 1000).toFixed(2)}с`;
};

const formatNumber = (value?: number | null): string => (
  value == null || Number.isNaN(value) ? 'нет данных' : value.toLocaleString('ru-RU', { maximumFractionDigits: 2 })
);

const formatMoney = (value?: number | null): string => (
  value == null || Number.isNaN(value) ? 'нет данных' : `$${value.toFixed(4)}`
);

const toneClass = (value?: string | null): string => {
  const normalized = (value || '').toUpperCase();
  if (['PASS', 'PASSED', 'LOW', 'COMPLETED'].includes(normalized)) return styles.badgeSuccess;
  if (['WARN', 'WARNING', 'MEDIUM'].includes(normalized)) return styles.badgeWarning;
  if (['FAIL', 'FAILED', 'HIGH'].includes(normalized)) return styles.badgeDanger;
  return '';
};

const riskLabel = (value?: string | null): string => {
  const normalized = (value || '').toUpperCase();
  if (normalized === 'LOW') return 'Низкий риск';
  if (normalized === 'MEDIUM') return 'Средний риск';
  if (normalized === 'HIGH') return 'Высокий риск';
  return 'Риск не рассчитан';
};

const verdictLabel = (value?: string | null): string => {
  const normalized = (value || '').toUpperCase();
  if (normalized === 'PASS' || normalized === 'PASSED' || normalized === 'SUCCESS') return 'Пройден';
  if (normalized === 'IMPROVEMENT' || normalized === 'IMPROVED') return 'Есть улучшения';
  if (normalized === 'REGRESSION') return 'Есть ухудшения';
  if (normalized === 'STABLE') return 'Без существенных изменений';
  if (normalized === 'WARN' || normalized === 'WARNING') return 'Требует внимания';
  if (normalized === 'FAIL' || normalized === 'FAILED' || normalized === 'FAILURE') return 'Провален';
  return value || '-';
};

const directionLabel = (value?: string | null): string => {
  const normalized = (value || '').toLowerCase();
  if (normalized === 'improved') return 'улучшилось';
  if (normalized === 'degraded') return 'ухудшилось';
  if (normalized === 'changed') return 'изменилось';
  if (normalized === 'unchanged') return 'без изменений';
  return value || '-';
};

const SidePanel: React.FC<{ side: RunComparisonSideDto; label: string }> = ({ side, label }) => (
  <section className={styles.panel}>
    <div className={styles.panelHeader}>
      <span className={styles.panelTitle}>{label}</span>
      <span className={`${styles.badge} ${toneClass(side.riskLevel)}`}>{riskLabel(side.riskLevel)}</span>
    </div>
    <div className={styles.panelBody}>
      <div className={styles.compareSide}>
        <div>
          <h2 className={styles.sectionTitle}>{side.title || side.agentName}</h2>
          <div className={styles.criterionMeta}>{side.agentName} · {side.runId}</div>
        </div>
        <div className={styles.breakdownGrid}>
          <div className={styles.metricBox}>
            <span>Оценка</span>
            <strong>{formatNumber(side.totalScore)}</strong>
          </div>
          <div className={styles.metricBox}>
            <span>Вердикт</span>
            <strong>{verdictLabel(side.verdict)}</strong>
          </div>
          <div className={styles.metricBox}>
            <span>Задержка</span>
            <strong>{formatDuration(side.durationMs)}</strong>
          </div>
          <div className={styles.metricBox}>
            <span>Токены</span>
            <strong>{formatNumber(side.totalTokens)}</strong>
          </div>
          <div className={styles.metricBox}>
            <span>Стоимость</span>
            <strong>{formatMoney(side.estimatedCostUsd)}</strong>
          </div>
        </div>
      </div>
    </div>
  </section>
);

export const AIAgentTestingComparePage: React.FC = () => {
  const { navigate, search } = useRouter();
  const params = new URLSearchParams(search);
  const leftRunId = params.get('leftRunId') || params.get('left') || '';
  const rightRunId = params.get('rightRunId') || params.get('right') || '';
  const compareQuery = useQuery({
    queryKey: ['ai-agent-testing', 'compare', leftRunId, rightRunId],
    queryFn: () => compareAIAgentTestingRuns(leftRunId, rightRunId),
    enabled: Boolean(leftRunId && rightRunId),
  });

  if (!leftRunId || !rightRunId) {
    return (
      <main className={styles.page}>
        <div className={styles.content}>
          <div className={styles.errorState}>
            <div className={styles.stateCard}>
              <TriangleAlert size={22} />
              <h2>Не выбраны прогоны</h2>
              <p>Для сравнения нужны параметры левого и правого прогона.</p>
              <button type="button" className={styles.actionButton} onClick={() => navigate('/ai-agent-testing')}>Открыть обзор</button>
            </div>
          </div>
        </div>
      </main>
    );
  }

  return (
    <main className={styles.page}>
      <div className={styles.content}>
        <header className={styles.header}>
          <div className={styles.titleStack}>
            <div className={styles.eyebrow}>
              <button type="button" className={styles.backButton} onClick={() => navigate('/ai-agent-testing')}>
                <ArrowLeft size={15} />
                Обзор
              </button>
            </div>
            <h1>Сравнение прогонов</h1>
            <div className={styles.subtitle}>
              <span>{leftRunId}</span>
              <span>·</span>
              <span>{rightRunId}</span>
            </div>
          </div>
        </header>

        {compareQuery.isLoading && (
          <div className={styles.loadingState}>
            <div className={styles.stateCard}>
              <GitCompare size={22} />
              <h2>Сравниваем прогоны</h2>
              <p>Собираем оценку, риск, проверки и различия телеметрии.</p>
            </div>
          </div>
        )}

        {compareQuery.isError && (
          <div className={styles.errorState}>
            <div className={styles.stateCard}>
              <TriangleAlert size={22} />
              <h2>Сравнение недоступно</h2>
              <p>Проверьте идентификаторы прогонов или повторите запрос.</p>
              <button type="button" className={styles.actionButton} onClick={() => compareQuery.refetch()}>Повторить</button>
            </div>
          </div>
        )}

        {compareQuery.data && (
          <>
            <section className={styles.summaryBand} aria-label="Сводка сравнения">
              <div className={styles.summaryCell}>
                <span className={styles.cellLabel}>{compareQuery.data.summary.title}</span>
                <span className={styles.cellHint}>{compareQuery.data.summary.message}</span>
                <div className={styles.scoreValue}>{verdictLabel(compareQuery.data.summary.verdict)}</div>
              </div>
              <div className={styles.summaryCell}>
                <span className={styles.cellLabel}>Улучшения</span>
                <div className={styles.scoreValue}>{compareQuery.data.summary.improved}</div>
              </div>
              <div className={styles.summaryCell}>
                <span className={styles.cellLabel}>Ухудшения</span>
                <div className={styles.scoreValue}>{compareQuery.data.summary.degraded}</div>
              </div>
              <div className={styles.summaryCell}>
                <span className={styles.cellLabel}>Без изменений</span>
                <div className={styles.scoreValue}>{compareQuery.data.summary.unchanged}</div>
              </div>
              <div className={styles.summaryCell}>
                <span className={styles.cellLabel}>Сформировано</span>
                <span className={styles.cellHint}>{new Date(compareQuery.data.generatedAt).toLocaleString('ru-RU')}</span>
              </div>
            </section>

            <section className={styles.compareGrid}>
              <SidePanel side={compareQuery.data.left} label="Эталонный прогон" />
              <SidePanel side={compareQuery.data.right} label="Текущий прогон" />
            </section>

            <section className={`${styles.panel} ${styles.bottomPanel}`}>
              <div className={styles.panelHeader}>
                <span className={styles.panelTitle}><GitCompare size={16} /> Различия</span>
              </div>
              <div className={styles.panelBody}>
                <div className={styles.deltaList}>
                  {compareQuery.data.deltas.map((delta) => (
                    <div key={`${delta.group}-${delta.label}`} className={styles.deltaRow}>
                      <div className={styles.deltaTop}>
                        <span className={styles.deltaName}>{delta.label}</span>
                        <span className={`${styles.badge} ${delta.severity === 'positive' ? styles.badgeSuccess : delta.severity === 'negative' ? styles.badgeDanger : delta.severity === 'attention' ? styles.badgeWarning : ''}`}>
                          {directionLabel(delta.direction)}
                        </span>
                      </div>
                      <div className={styles.deltaExplanation}>
                        {delta.leftValue} → {delta.rightValue} · {delta.explanation}
                      </div>
                    </div>
                  ))}
                </div>
              </div>
            </section>
          </>
        )}
      </div>
    </main>
  );
};
