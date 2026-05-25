import React, { useMemo, useState } from 'react';
import { useQuery } from '@tanstack/react-query';
import { ArrowLeft, Bot, ClipboardCheck, Play, Plus, Search, ShieldCheck, TriangleAlert } from 'lucide-react';
import { useRouter } from '../../hooks/useRouter';
import { getAIAgentTestingScenarios } from './api';
import { ScenarioSummaryDto } from './types';
import styles from './AIAgentTestingRunAnalysis.module.css';

const riskClass = (level?: string | null): string => {
  const normalized = (level || '').toUpperCase();
  if (normalized === 'LOW' || normalized === 'PASS') return styles.badgeSuccess;
  if (normalized === 'MEDIUM' || normalized === 'WARN' || normalized === 'WARNING') return styles.badgeWarning;
  if (normalized === 'HIGH' || normalized === 'FAIL') return styles.badgeDanger;
  return '';
};

const formatPercent = (value?: number | null): string => (
  value == null ? 'нет данных' : `${value.toFixed(1)}%`
);

const outcomeLabel = (value?: string | null): string => {
  const normalized = (value || '').toUpperCase();
  if (normalized === 'LOW') return 'Низкий риск';
  if (normalized === 'MEDIUM') return 'Средний риск';
  if (normalized === 'HIGH') return 'Высокий риск';
  if (normalized === 'PASS' || normalized === 'PASSED' || normalized === 'SUCCESS') return 'Пройден';
  if (normalized === 'WARN' || normalized === 'WARNING') return 'Требует внимания';
  if (normalized === 'FAIL' || normalized === 'FAILED' || normalized === 'FAILURE') return 'Провален';
  return value || 'нет прогона';
};

const ScenarioRow: React.FC<{
  scenario: ScenarioSummaryDto;
  onOpenScenario: (scenarioId: string) => void;
  onOpenRun: (runId: string) => void;
  onOpenTestbench: (agent: string) => void;
}> = ({
  scenario,
  onOpenScenario,
  onOpenRun,
  onOpenTestbench,
}) => (
  <div className={styles.scenarioRow}>
    <div className={styles.scenarioTop}>
      <button type="button" className={styles.scenarioNameButton} onClick={() => onOpenScenario(scenario.id)}>
        {scenario.title}
      </button>
      <span className={`${styles.badge} ${riskClass(scenario.lastRiskLevel || scenario.lastVerdict)}`}>
        {outcomeLabel(scenario.lastRiskLevel || scenario.lastVerdict)}
      </span>
    </div>
    <div className={styles.scenarioMeta}>
      {scenario.code} · {scenario.agentName} · версия {scenario.activeVersion || 'не задана'} · запусков {scenario.runCount} · успешность {formatPercent(scenario.successRate)}
    </div>
    <div className={styles.headerActions} style={{ justifyContent: 'flex-start', marginTop: 10 }}>
      <span className={`${styles.badge} ${scenario.hasOracle ? styles.badgeSuccess : styles.badgeWarning}`}>
        {scenario.hasOracle ? 'Оракул задан' : 'Оракул не задан'}
      </span>
      <span className={`${styles.badge} ${scenario.baselineRunId ? styles.badgeSuccess : ''}`}>
        {scenario.baselineRunId ? 'Эталон есть' : 'Эталона нет'}
      </span>
      <button type="button" className={styles.actionButton} onClick={() => onOpenScenario(scenario.id)}>
        <ClipboardCheck size={15} />
        Открыть сценарий
      </button>
      <button
        type="button"
        className={styles.actionButton}
        onClick={() => scenario.lastRunId ? onOpenRun(scenario.lastRunId) : onOpenTestbench(scenario.agentName)}
      >
        <ShieldCheck size={15} />
        {scenario.lastRunId ? 'Открыть прогон' : 'Открыть стенд'}
      </button>
      <button type="button" className={styles.primaryButton} onClick={() => onOpenTestbench(scenario.agentName)}>
        <Play size={15} />
        Запустить
      </button>
    </div>
  </div>
);

export const AIAgentTestingScenariosPage: React.FC = () => {
  const { navigate, search } = useRouter();
  const initialAgent = new URLSearchParams(search).get('agentName') || '';
  const [agentName, setAgentName] = useState(initialAgent);
  const [query, setQuery] = useState('');
  const scenariosQuery = useQuery({
    queryKey: ['ai-agent-testing', 'scenarios', agentName],
    queryFn: () => getAIAgentTestingScenarios(agentName || undefined),
  });

  const packages = useMemo(() => {
    const normalized = query.trim().toLowerCase();
    if (!normalized) {
      return scenariosQuery.data?.packages ?? [];
    }
    return (scenariosQuery.data?.packages ?? [])
      .map((pkg) => ({
        ...pkg,
        scenarios: pkg.scenarios.filter((scenario) => (
          scenario.title.toLowerCase().includes(normalized)
          || scenario.code.toLowerCase().includes(normalized)
          || scenario.agentName.toLowerCase().includes(normalized)
        )),
      }))
      .filter((pkg) => pkg.scenarios.length > 0);
  }, [query, scenariosQuery.data]);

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
            <h1>Сценарии тестирования AI-агентов</h1>
            <div className={styles.subtitle}>
              <span>Пакеты сценариев, покрытие оракула, эталоны и последние результаты.</span>
            </div>
          </div>
          <div className={styles.headerActions}>
            <button type="button" className={styles.primaryButton} onClick={() => navigate('/ai-agent-testing/scenarios/new')}>
              <Plus size={15} />
              Новый сценарий
            </button>
          </div>
        </header>

        <section className={styles.scenariosLayout}>
          <div className={styles.filterRow}>
            <Bot size={17} />
            <input
              className={styles.filterInput}
              value={agentName}
              onChange={(event) => setAgentName(event.target.value)}
              placeholder="Фильтр по имени агента"
            />
            <Search size={17} />
            <input
              className={styles.filterInput}
              value={query}
              onChange={(event) => setQuery(event.target.value)}
              placeholder="Поиск по сценарию"
            />
            <button type="button" className={styles.filterButton} onClick={() => scenariosQuery.refetch()}>
              Обновить
            </button>
          </div>

          {scenariosQuery.isLoading && (
            <div className={styles.loadingState}>
              <div className={styles.stateCard}>
                <ShieldCheck size={22} />
                <h2>Загружаем сценарии</h2>
                <p>Собираем пакеты, активные версии, последние прогоны и эталоны.</p>
              </div>
            </div>
          )}

          {scenariosQuery.isError && (
            <div className={styles.errorState}>
              <div className={styles.stateCard}>
                <TriangleAlert size={22} />
                <h2>Сценарии недоступны</h2>
                <p>Повторите запрос или откройте стенд выбранного агента.</p>
                <button type="button" className={styles.actionButton} onClick={() => scenariosQuery.refetch()}>Повторить</button>
              </div>
            </div>
          )}

          {!scenariosQuery.isLoading && !scenariosQuery.isError && packages.length === 0 && (
            <div className={styles.emptyState}>
              <div className={styles.stateCard}>
                <Search size={22} />
                <h2>Сценарии не найдены</h2>
                <p>Измените фильтр агента или поисковый запрос.</p>
              </div>
            </div>
          )}

          {packages.map((pkg) => (
            <section key={pkg.id} className={`${styles.panel} ${styles.scenarioPackage}`}>
              <div className={styles.panelHeader}>
                <div className={styles.scenarioPackageHeader}>
                  <h2>{pkg.title}</h2>
                  <span className={styles.badge}>{pkg.version || pkg.status}</span>
                </div>
              </div>
              <div className={styles.panelBody}>
                <div className={styles.scenarioList}>
                  {pkg.scenarios.map((scenario) => (
                    <ScenarioRow
                      key={scenario.id}
                      scenario={scenario}
                      onOpenScenario={(scenarioId) => navigate(`/ai-agent-testing/scenarios/${scenarioId}`)}
                      onOpenRun={(runId) => navigate(`/ai-agent-testing/runs/${runId}`)}
                      onOpenTestbench={(agent) => navigate(`/agents/${encodeURIComponent(agent)}/testbench`)}
                    />
                  ))}
                </div>
              </div>
            </section>
          ))}
        </section>
      </div>
    </main>
  );
};
