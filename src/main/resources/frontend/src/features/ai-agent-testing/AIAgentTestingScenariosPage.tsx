import React, { useMemo, useState } from 'react';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import toast from 'react-hot-toast';
import { ArrowLeft, Bot, ClipboardCheck, GitCompare, Play, Plus, RefreshCw, Search, ShieldCheck, TriangleAlert } from 'lucide-react';
import { useRouter } from '../../hooks/useRouter';
import { getAIAgentTestingScenarios, launchAIAgentTestingScenario } from './api';
import { ScenarioSummaryDto } from './types';
import {
  getComparePath,
  getRunDetailPath,
  getScenarioBuilderPath,
  getScenarioDetailPath,
} from './testingNavigation';
import styles from './AIAgentTestingRunAnalysis.module.css';

type ReadinessFilter = 'all' | 'ready' | 'needs-work' | 'without-baseline' | 'failed';
type PrimaryScenarioAction = 'launch' | 'open-run' | 'open-scenario';

const readinessFilters: Array<{ value: ReadinessFilter; label: string }> = [
  { value: 'all', label: 'Все' },
  { value: 'ready', label: 'Готовы' },
  { value: 'needs-work', label: 'Доработать' },
  { value: 'without-baseline', label: 'Без эталона' },
  { value: 'failed', label: 'Проваленные' },
];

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

const isActiveOutcome = (scenario: ScenarioSummaryDto): boolean => {
  const normalized = `${scenario.lastVerdict ?? ''} ${scenario.lastRiskLevel ?? ''}`.toUpperCase();
  return ['RUNNING', 'QUEUED', 'IN_PROGRESS'].some((status) => normalized.includes(status));
};

const isFailedOutcome = (scenario: ScenarioSummaryDto): boolean => {
  const normalized = `${scenario.lastVerdict ?? ''} ${scenario.lastRiskLevel ?? ''}`.toUpperCase();
  return ['FAIL', 'FAILED', 'FAILURE', 'HIGH'].some((status) => normalized.includes(status));
};

const primaryActionFor = (scenario: ScenarioSummaryDto): { kind: PrimaryScenarioAction; label: string; title: string } => {
  if (!scenario.hasOracle) {
    return {
      kind: 'open-scenario',
      label: 'Довести до готовности',
      title: 'Сначала заполните оракул, ожидаемый результат и критерии проверки',
    };
  }
  if (scenario.lastRunId && isActiveOutcome(scenario)) {
    return {
      kind: 'open-run',
      label: 'Открыть текущий прогон',
      title: 'Вернуться к выполняющемуся запуску',
    };
  }
  if (scenario.lastRunId) {
    return {
      kind: 'open-run',
      label: 'Посмотреть результат',
      title: scenario.baselineRunId ? 'Открыть последний результат' : 'Открыть результат и принять первый эталон',
    };
  }
  return {
    kind: 'launch',
    label: 'Запустить',
    title: 'Запустить сценарий и открыть результат',
  };
};

const scenarioMatchesFilter = (scenario: ScenarioSummaryDto, filter: ReadinessFilter): boolean => {
  if (filter === 'ready') return scenario.hasOracle;
  if (filter === 'needs-work') return !scenario.hasOracle;
  if (filter === 'without-baseline') return !scenario.baselineRunId;
  if (filter === 'failed') return isFailedOutcome(scenario);
  return true;
};

const ScenarioRow: React.FC<{
  scenario: ScenarioSummaryDto;
  onOpenScenario: (scenarioId: string) => void;
  onOpenRun: (runId: string) => void;
  onLaunchScenario: (scenario: ScenarioSummaryDto) => void;
  onCompareScenario: (candidateRunId: string, baselineRunId: string) => void;
  isLaunching: boolean;
}> = ({
  scenario,
  onOpenScenario,
  onOpenRun,
  onLaunchScenario,
  onCompareScenario,
  isLaunching,
}) => {
  const primary = primaryActionFor(scenario);
  const readinessText = scenario.hasOracle
    ? (scenario.baselineRunId ? 'Готов к повторному запуску и сравнению с эталоном' : 'Готов к первому эталону')
    : 'Нужно заполнить оракул и ожидаемый результат перед запуском';
  const runButtonLabel = isActiveOutcome(scenario) ? 'Текущий прогон' : 'Последний результат';

  const runPrimaryAction = () => {
    if (primary.kind === 'open-run' && scenario.lastRunId) {
      onOpenRun(scenario.lastRunId);
      return;
    }
    if (primary.kind === 'launch') {
      onLaunchScenario(scenario);
      return;
    }
    onOpenScenario(scenario.id);
  };

  return (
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
      <div className={styles.scenarioReadiness}>
        <span className={`${styles.badge} ${scenario.hasOracle ? styles.badgeSuccess : styles.badgeWarning}`}>
          {scenario.hasOracle ? 'Оракул задан' : 'Оракул не задан'}
        </span>
        <span className={`${styles.badge} ${scenario.baselineRunId ? styles.badgeSuccess : styles.badgeWarning}`}>
          {scenario.baselineRunId ? 'Эталон есть' : 'Нужен первый эталон'}
        </span>
        <span>{readinessText}</span>
      </div>
      <div className={styles.scenarioActions}>
        <button type="button" className={styles.actionButton} onClick={() => onOpenScenario(scenario.id)}>
          <ClipboardCheck size={15} />
          Открыть сценарий
        </button>
        {scenario.lastRunId && primary.kind !== 'open-run' ? (
          <button type="button" className={styles.actionButton} onClick={() => onOpenRun(scenario.lastRunId ?? '')}>
            <ShieldCheck size={15} />
            {runButtonLabel}
          </button>
        ) : null}
        {scenario.lastRunId && scenario.baselineRunId && scenario.lastRunId !== scenario.baselineRunId ? (
          <button type="button" className={styles.actionButton} onClick={() => onCompareScenario(scenario.lastRunId ?? '', scenario.baselineRunId ?? '')}>
            <GitCompare size={15} />
            Сравнить
          </button>
        ) : null}
        {scenario.hasOracle && scenario.lastRunId ? (
          <button type="button" className={styles.actionButton} onClick={() => onLaunchScenario(scenario)} disabled={isLaunching}>
            <RefreshCw size={15} />
            {isLaunching ? 'Запускаем...' : 'Запустить снова'}
          </button>
        ) : null}
        <button
          type="button"
          className={styles.primaryButton}
          onClick={runPrimaryAction}
          disabled={isLaunching}
          title={primary.title}
        >
          <Play size={15} />
          {isLaunching ? 'Запускаем...' : primary.label}
        </button>
      </div>
    </div>
  );
};

export const AIAgentTestingScenariosPage: React.FC = () => {
  const { navigate, search } = useRouter();
  const queryParams = useMemo(() => new URLSearchParams(search), [search]);
  const initialAgent = queryParams.get('agent') || queryParams.get('agentName') || '';
  const [agentName, setAgentName] = useState(initialAgent);
  const [query, setQuery] = useState('');
  const [readinessFilter, setReadinessFilter] = useState<ReadinessFilter>('all');
  const queryClient = useQueryClient();
  const scenariosQuery = useQuery({
    queryKey: ['ai-agent-testing', 'scenarios', agentName],
    queryFn: () => getAIAgentTestingScenarios(agentName || undefined),
  });
  const launchMutation = useMutation({
    mutationFn: (scenario: ScenarioSummaryDto) => launchAIAgentTestingScenario(scenario.id),
    onSuccess: (run) => {
      toast.success('Сценарий поставлен в очередь');
      queryClient.invalidateQueries({ queryKey: ['ai-agent-testing'] });
      queryClient.invalidateQueries({ queryKey: ['ai-agent-testing', 'scenarios'] });
      queryClient.invalidateQueries({ queryKey: ['ai-agent-testing', 'run-detail', run.runId] });
      navigate(run.runDetailPath || getRunDetailPath(run.runId));
    },
    onError: () => toast.error('Не удалось запустить сценарий'),
  });

  const allScenarios = useMemo(
    () => (scenariosQuery.data?.packages ?? []).flatMap((pkg) => pkg.scenarios),
    [scenariosQuery.data?.packages]
  );
  const scenarioStats = useMemo(() => ({
    total: allScenarios.length,
    ready: allScenarios.filter((scenario) => scenario.hasOracle).length,
    needsWork: allScenarios.filter((scenario) => !scenario.hasOracle).length,
    withoutBaseline: allScenarios.filter((scenario) => !scenario.baselineRunId).length,
    failed: allScenarios.filter(isFailedOutcome).length,
  }), [allScenarios]);

  const packages = useMemo(() => {
    const normalized = query.trim().toLowerCase();
    return (scenariosQuery.data?.packages ?? [])
      .map((pkg) => ({
        ...pkg,
        scenarios: pkg.scenarios.filter((scenario) => (
          scenarioMatchesFilter(scenario, readinessFilter)
          && (
            !normalized
            || scenario.title.toLowerCase().includes(normalized)
            || scenario.code.toLowerCase().includes(normalized)
            || scenario.agentName.toLowerCase().includes(normalized)
          )
        )),
      }))
      .filter((pkg) => pkg.scenarios.length > 0);
  }, [query, readinessFilter, scenariosQuery.data]);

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
            <h1>Сценарии тестирования ИИ-агентов</h1>
            <div className={styles.subtitle}>
              <span>Операционный каталог для выбора сценария, запуска теста и перехода к итоговому результату.</span>
            </div>
          </div>
          <div className={styles.headerActions}>
            <button type="button" className={styles.primaryButton} onClick={() => navigate(getScenarioBuilderPath(agentName))}>
              <Plus size={15} />
              Новый сценарий
            </button>
          </div>
        </header>

        <section className={styles.scenariosLayout}>
          <div className={styles.scenarioContextStrip}>
            <div className={styles.contextMetric}>
              <span>Агент</span>
              <strong>{agentName || 'Все агенты'}</strong>
            </div>
            <div className={styles.contextMetric}>
              <span>Сценарии</span>
              <strong>{scenarioStats.total}</strong>
            </div>
            <div className={styles.contextMetric}>
              <span>Готовы</span>
              <strong>{scenarioStats.ready}</strong>
            </div>
            <div className={styles.contextMetric}>
              <span>Доработать</span>
              <strong>{scenarioStats.needsWork}</strong>
            </div>
            <div className={styles.contextMetric}>
              <span>Без эталона</span>
              <strong>{scenarioStats.withoutBaseline}</strong>
            </div>
          </div>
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
          <div className={styles.filterTabs} aria-label="Фильтр готовности сценариев">
            {readinessFilters.map((filter) => (
              <button
                key={filter.value}
                type="button"
                className={`${styles.filterTab} ${readinessFilter === filter.value ? styles.filterTabActive : ''}`}
                onClick={() => setReadinessFilter(filter.value)}
              >
                {filter.label}
                {filter.value === 'ready' ? <span>{scenarioStats.ready}</span> : null}
                {filter.value === 'needs-work' ? <span>{scenarioStats.needsWork}</span> : null}
                {filter.value === 'without-baseline' ? <span>{scenarioStats.withoutBaseline}</span> : null}
                {filter.value === 'failed' ? <span>{scenarioStats.failed}</span> : null}
              </button>
            ))}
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
                <p>Измените фильтр агента или создайте сценарий для текущего агента.</p>
                <button type="button" className={styles.primaryButton} onClick={() => navigate(getScenarioBuilderPath(agentName))}>
                  <Plus size={15} />
                  Создать сценарий
                </button>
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
                      onOpenScenario={(scenarioId) => navigate(getScenarioDetailPath(scenarioId))}
                      onOpenRun={(runId) => navigate(getRunDetailPath(runId))}
                      onLaunchScenario={(item) => launchMutation.mutate(item)}
                      onCompareScenario={(candidateRunId, baselineRunId) => {
                        const comparePath = getComparePath(baselineRunId, candidateRunId);
                        if (comparePath) navigate(comparePath);
                      }}
                      isLaunching={launchMutation.isPending && launchMutation.variables?.id === scenario.id}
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
