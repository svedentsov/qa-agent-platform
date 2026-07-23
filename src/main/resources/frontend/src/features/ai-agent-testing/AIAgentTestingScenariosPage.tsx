import { useMemo, useState, type MouseEvent } from 'react';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import toast from 'react-hot-toast';
import {
  Button,
  Field,
  Input,
  Link,
  Menu,
  MenuItem,
  MenuList,
  MenuPopover,
  MenuTrigger,
  SearchBox,
  Tab,
  TabList,
} from '@fluentui/react-components';
import {
  Add20Regular,
  ArrowClockwise20Regular,
  MoreHorizontal20Regular,
  Open20Regular,
  Play20Regular,
  Search20Regular,
} from '@fluentui/react-icons';
import {
  AppDataGrid,
  AppFilterBar,
  AppPageHeader,
  AppPageState,
  AppStatusBadge,
  type AppDataGridColumn,
} from '../../components/fluent';
import { useRouter } from '../../hooks/useRouter';
import { getAIAgentTestingScenarios, launchAIAgentTestingScenario } from './api';
import type { ScenarioSummaryDto } from './types';
import {
  getComparePath,
  getRunDetailPath,
  getScenarioBuilderPath,
  getScenarioDetailPath,
} from './testingNavigation';
import { RunStatusBadge } from './components/RunStatusBadge';
import styles from './AIAgentTestingRunAnalysis.module.css';

type ReadinessFilter = 'all' | 'ready' | 'needs-work' | 'without-baseline' | 'failed';
type PrimaryScenarioAction = 'launch' | 'open-run' | 'open-scenario';
type ScenarioGridRow = {
  packageTitle: string;
  packageVersion: string;
  scenario: ScenarioSummaryDto;
};

const readinessFilters: Array<{ value: ReadinessFilter; label: string }> = [
  { value: 'all', label: 'Все' },
  { value: 'ready', label: 'Готовы' },
  { value: 'needs-work', label: 'Доработать' },
  { value: 'without-baseline', label: 'Без эталона' },
  { value: 'failed', label: 'Проваленные' },
];

const formatPercent = (value?: number | null): string => (
  value == null ? 'Нет данных' : `${value.toFixed(1)}%`
);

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
    return { kind: 'open-run', label: 'Открыть текущий прогон', title: 'Вернуться к выполняющемуся запуску' };
  }
  if (scenario.lastRunId) {
    return {
      kind: 'open-run',
      label: 'Посмотреть результат',
      title: scenario.baselineRunId ? 'Открыть последний результат' : 'Открыть результат и принять первый эталон',
    };
  }
  return { kind: 'launch', label: 'Запустить', title: 'Запустить сценарий и открыть результат' };
};

const scenarioMatchesFilter = (scenario: ScenarioSummaryDto, filter: ReadinessFilter): boolean => {
  if (filter === 'ready') return scenario.hasOracle;
  if (filter === 'needs-work') return !scenario.hasOracle;
  if (filter === 'without-baseline') return !scenario.baselineRunId;
  if (filter === 'failed') return isFailedOutcome(scenario);
  return true;
};

const shouldUseClientNavigation = (event: MouseEvent<HTMLAnchorElement>) => (
  event.button === 0 && !event.metaKey && !event.ctrlKey && !event.shiftKey && !event.altKey
);

export const AIAgentTestingScenariosPage = () => {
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
    placeholderData: (previousData) => previousData,
  });
  const launchMutation = useMutation({
    mutationFn: (scenario: ScenarioSummaryDto) => launchAIAgentTestingScenario(scenario.id),
    onSuccess: (run) => {
      toast.success('Сценарий поставлен в очередь');
      void queryClient.invalidateQueries({ queryKey: ['ai-agent-testing'] });
      void queryClient.invalidateQueries({ queryKey: ['ai-agent-testing', 'scenarios'] });
      void queryClient.invalidateQueries({ queryKey: ['ai-agent-testing', 'run-detail', run.runId] });
      navigate(run.runDetailPath || getRunDetailPath(run.runId));
    },
    onError: () => toast.error('Не удалось запустить сценарий'),
  });

  const allRows = useMemo<ScenarioGridRow[]>(() => (
    (scenariosQuery.data?.packages ?? []).flatMap((pkg) => pkg.scenarios.map((scenario) => ({
      packageTitle: pkg.title,
      packageVersion: pkg.version || pkg.status,
      scenario,
    })))
  ), [scenariosQuery.data?.packages]);
  const allScenarios = useMemo(() => allRows.map((row) => row.scenario), [allRows]);
  const scenarioStats = useMemo(() => ({
    total: allScenarios.length,
    ready: allScenarios.filter((scenario) => scenario.hasOracle).length,
    needsWork: allScenarios.filter((scenario) => !scenario.hasOracle).length,
    withoutBaseline: allScenarios.filter((scenario) => !scenario.baselineRunId).length,
    failed: allScenarios.filter(isFailedOutcome).length,
  }), [allScenarios]);
  const rows = useMemo(() => {
    const normalized = query.trim().toLowerCase();
    return allRows.filter(({ scenario, packageTitle }) => (
      scenarioMatchesFilter(scenario, readinessFilter)
      && (!normalized
        || scenario.title.toLowerCase().includes(normalized)
        || scenario.code.toLowerCase().includes(normalized)
        || scenario.agentName.toLowerCase().includes(normalized)
        || packageTitle.toLowerCase().includes(normalized))
    ));
  }, [allRows, query, readinessFilter]);

  const openScenario = (scenarioId: string) => navigate(getScenarioDetailPath(scenarioId));
  const openRun = (runId: string) => navigate(getRunDetailPath(runId));
  const runPrimaryAction = (scenario: ScenarioSummaryDto) => {
    const action = primaryActionFor(scenario);
    if (action.kind === 'open-run' && scenario.lastRunId) return openRun(scenario.lastRunId);
    if (action.kind === 'launch') return launchMutation.mutate(scenario);
    openScenario(scenario.id);
  };

  const columns = useMemo<AppDataGridColumn<ScenarioGridRow>[]>(() => [
    {
      columnId: 'scenario',
      label: 'Сценарий',
      minWidth: 220,
      compare: (left, right) => left.scenario.title.localeCompare(right.scenario.title),
      renderCell: ({ scenario }) => (
        <Link
          href={getScenarioDetailPath(scenario.id)}
          onClick={(event) => {
            if (!shouldUseClientNavigation(event)) return;
            event.preventDefault();
            openScenario(scenario.id);
          }}
        >
          {scenario.title}
        </Link>
      ),
    },
    {
      columnId: 'code',
      label: 'Код',
      minWidth: 140,
      compare: (left, right) => left.scenario.code.localeCompare(right.scenario.code),
      renderCell: ({ scenario }) => scenario.code,
    },
    {
      columnId: 'agent',
      label: 'Агент',
      minWidth: 160,
      compare: (left, right) => left.scenario.agentName.localeCompare(right.scenario.agentName),
      renderCell: ({ scenario }) => scenario.agentName,
    },
    {
      columnId: 'package',
      label: 'Пакет',
      minWidth: 180,
      compare: (left, right) => left.packageTitle.localeCompare(right.packageTitle),
      renderCell: (row) => row.packageTitle,
    },
    {
      columnId: 'packageVersion',
      label: 'Версия',
      minWidth: 100,
      compare: (left, right) => left.packageVersion.localeCompare(right.packageVersion),
      renderCell: (row) => row.packageVersion,
    },
    {
      columnId: 'oracle',
      label: 'Оракул',
      minWidth: 130,
      renderCell: ({ scenario }) => (
        <AppStatusBadge tone={scenario.hasOracle ? 'success' : 'warning'}>
          {scenario.hasOracle ? 'Задан' : 'Не задан'}
        </AppStatusBadge>
      ),
    },
    {
      columnId: 'baseline',
      label: 'Эталон',
      minWidth: 130,
      renderCell: ({ scenario }) => (
        <AppStatusBadge tone={scenario.baselineRunId ? 'success' : 'warning'}>
          {scenario.baselineRunId ? 'Есть' : 'Нет'}
        </AppStatusBadge>
      ),
    },
    {
      columnId: 'result',
      label: 'Последний результат',
      minWidth: 150,
      renderCell: ({ scenario }) => <RunStatusBadge status={scenario.lastRiskLevel || scenario.lastVerdict} />,
    },
    {
      columnId: 'successRate',
      label: 'Успешность',
      minWidth: 120,
      compare: (left, right) => (left.scenario.successRate ?? -1) - (right.scenario.successRate ?? -1),
      renderCell: ({ scenario }) => formatPercent(scenario.successRate),
    },
    {
      columnId: 'runCount',
      label: 'Запуски',
      minWidth: 100,
      compare: (left, right) => left.scenario.runCount - right.scenario.runCount,
      renderCell: ({ scenario }) => scenario.runCount,
    },
    {
      columnId: 'actions',
      label: 'Действия',
      minWidth: 230,
      renderCell: ({ scenario }) => {
        const primary = primaryActionFor(scenario);
        const isLaunching = launchMutation.isPending && launchMutation.variables?.id === scenario.id;
        return (
          <div className={styles.scenarioActions}>
            <Button
              size="small"
              appearance="primary"
              icon={primary.kind === 'launch' ? <Play20Regular /> : <Open20Regular />}
              disabled={isLaunching}
              title={primary.title}
              onClick={() => runPrimaryAction(scenario)}
            >
              {isLaunching ? 'Запускаем…' : primary.label}
            </Button>
            <Button size="small" appearance="subtle" onClick={() => openScenario(scenario.id)}>
              Открыть сценарий
            </Button>
            <Menu>
              <MenuTrigger disableButtonEnhancement>
                <Button
                  size="small"
                  appearance="subtle"
                  icon={<MoreHorizontal20Regular />}
                  aria-label={`Другие действия для сценария ${scenario.title}`}
                />
              </MenuTrigger>
              <MenuPopover>
                <MenuList>
                  {scenario.lastRunId && primary.kind !== 'open-run' ? (
                    <MenuItem onClick={() => openRun(scenario.lastRunId!)}>Открыть последний результат</MenuItem>
                  ) : null}
                  {scenario.lastRunId && scenario.baselineRunId && scenario.lastRunId !== scenario.baselineRunId ? (
                    <MenuItem onClick={() => {
                      const path = getComparePath(scenario.baselineRunId!, scenario.lastRunId!);
                      if (path) navigate(path);
                    }}>Сравнить с эталоном</MenuItem>
                  ) : null}
                  {scenario.hasOracle && scenario.lastRunId ? (
                    <MenuItem icon={<ArrowClockwise20Regular />} onClick={() => launchMutation.mutate(scenario)}>
                      Запустить снова
                    </MenuItem>
                  ) : null}
                </MenuList>
              </MenuPopover>
            </Menu>
          </div>
        );
      },
    },
  ], [launchMutation.isPending, launchMutation.variables]);

  return (
    <div className={styles.page} data-agent-testing-page="scenarios">
      <div className={styles.content}>
        <AppPageHeader
          title="Сценарии тестирования ИИ-агентов"
          description="Выберите сценарий, проверьте готовность и перейдите к запуску или результату."
          actions={(
            <>
              <Button appearance="secondary" onClick={() => navigate('/ai-agent-testing')}>К обзору</Button>
              <Button appearance="primary" icon={<Add20Regular />} onClick={() => navigate(getScenarioBuilderPath(agentName))}>
                Новый сценарий
              </Button>
            </>
          )}
        />

        <div className={styles.pageBody} data-agent-testing-body>
          <div data-agent-testing-filter>
            <AppFilterBar
              label="Фильтры сценариев"
              actions={(
                <Button appearance="secondary" icon={<ArrowClockwise20Regular />} onClick={() => scenariosQuery.refetch()}>
                  Обновить
                </Button>
              )}
            >
              <Field label="Агент">
                <Input value={agentName} onChange={(_, data) => setAgentName(data.value)} placeholder="Имя агента" />
              </Field>
              <Field label="Поиск">
                <SearchBox
                  value={query}
                  onChange={(_, data) => setQuery(data.value)}
                  contentBefore={<Search20Regular />}
                  placeholder="Сценарий, код или пакет"
                />
              </Field>
            </AppFilterBar>
          </div>

          <TabList
            selectedValue={readinessFilter}
            onTabSelect={(_, data) => setReadinessFilter(data.value as ReadinessFilter)}
            aria-label="Фильтр готовности сценариев"
          >
            {readinessFilters.map((filter) => {
              const count = filter.value === 'all' ? scenarioStats.total
                : filter.value === 'ready' ? scenarioStats.ready
                  : filter.value === 'needs-work' ? scenarioStats.needsWork
                    : filter.value === 'without-baseline' ? scenarioStats.withoutBaseline
                      : scenarioStats.failed;
              return <Tab key={filter.value} value={filter.value}>{filter.label} {count}</Tab>;
            })}
          </TabList>

          <div data-agent-testing-table>
            {scenariosQuery.isError ? (
              <AppPageState
                kind="error"
                title="Сценарии недоступны"
                description="Повторите запрос или проверьте доступ к выбранному агенту."
                actionLabel="Повторить"
                onAction={() => scenariosQuery.refetch()}
              />
            ) : (
              <AppDataGrid
                items={rows}
                columns={columns}
                getRowId={(row) => row.scenario.id}
                getRowLabel={(row) => row.scenario.title}
                ariaLabel="Сценарии тестирования ИИ-агентов"
                loading={scenariosQuery.isLoading}
                pageSize={25}
                pageResetKey={`${agentName}|${query}|${readinessFilter}`}
                responsiveCards
                emptyTitle="Сценарии не найдены"
                emptyDescription="Измените фильтры или создайте сценарий для выбранного агента."
                emptyAction={(
                  <Button appearance="primary" icon={<Add20Regular />} onClick={() => navigate(getScenarioBuilderPath(agentName))}>
                    Создать сценарий
                  </Button>
                )}
              />
            )}
          </div>
        </div>
      </div>
    </div>
  );
};
