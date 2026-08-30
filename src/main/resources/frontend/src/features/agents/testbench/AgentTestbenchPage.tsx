import { useEffect, useState } from 'react';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import {
  BadgeCheck,
  Bell,
  CheckCircle2,
  ChevronDown,
  ChevronRight,
  ClipboardCheck,
  Copy,
  FileText,
  Filter,
  GitCompareArrows,
  Maximize2,
  Play,
  Settings,
  ShieldCheck,
  UserCircle,
  X,
} from 'lucide-react';
import { useRouter } from '../../../hooks/useRouter';
import { Button, Field, Input, Modal, SearchInput, Select, Tabs, platformToast } from '../../../components';
import {
  approveTestbenchBaseline,
  compareTestbenchRuns,
  createTestbenchRun,
  createTestbenchRunSet,
  getAgentTestbenchCatalog,
  getTestbenchRuns,
  getTestbenchScenarioPackages,
  getTestbenchScenarios,
  getTestbenchScenarioVersions,
  getTestbenchRun,
} from './api';
import { useTestbenchRunEvents } from './hooks/useTestbenchRunEvents';
import {
  AgentCatalogGroupDto,
  TestbenchQualityCheckDto,
  TestbenchRunDto,
  TestbenchScenarioVersionDto,
} from './types';
import styles from './AgentTestbenchPage.module.css';

const DEFAULT_AGENT = 'test-case-draft-generator';
const HISTORY_LIMIT = 8;

type MainTab = 'input' | 'prompt' | 'trace' | 'output' | 'artifacts';

const tabs: Array<{ id: MainTab; label: string }> = [
  { id: 'input', label: 'Вход' },
  { id: 'prompt', label: 'Промпт' },
  { id: 'trace', label: 'Трассировка' },
  { id: 'output', label: 'Результат' },
  { id: 'artifacts', label: 'Артефакты' },
];

const stageLabels: Record<string, string> = {
  QUEUED: 'Ожидание',
  CONNECTED: 'Соединение',
  LOAD_SCENARIO: 'Загрузка сценария',
  BUILD_INPUT: 'Сборка входа',
  RENDER_PROMPT: 'Рендер промпта',
  CALL_MODEL: 'Вызов агента',
  PARSE_OUTPUT: 'Парсинг ответа',
  QUALITY_CHECKS: 'Проверки качества',
  SAVE_ARTIFACTS: 'Сохранение артефактов',
  FINALIZE: 'Финализация',
  FAILED: 'Ошибка',
};

const statusLabels: Record<string, string> = {
  QUEUED: 'В очереди',
  RUNNING: 'Выполняется',
  COMPLETED: 'Завершен',
  FAILED: 'Ошибка',
  CANCELLED: 'Отменен',
};

const verdictLabels: Record<string, string> = {
  PASS: 'ПРОЙДЕН',
  WARNING: 'ПРЕДУПР.',
  WARN: 'ПРЕДУПР.',
  FAIL: 'ПРОВАЛЕН',
};

const catalogTitleLabels: Record<string, string> = {
  'L6 Core': 'L6 Ядро',
  'L5 Governors': 'L5 Управляющие',
  'L4 Orchestrators': 'L4 Оркестраторы',
  'L3 Specialists': 'L3 Специалисты',
  'L2 Tools': 'L2 Инструменты',
};

const priorityLabels: Record<string, string> = {
  High: 'Высокий',
  HIGH: 'Высокий',
  Medium: 'Средний',
  MEDIUM: 'Средний',
  Low: 'Низкий',
  LOW: 'Низкий',
  AUTO: 'Авто',
};

const categoryLabels: Record<string, string> = {
  TMS: 'Управление тестами',
  XAI: 'Объяснимый ИИ',
  Functional: 'Функциональные',
  FUNCTIONAL: 'Функциональные',
  Security: 'Безопасность',
  SECURITY: 'Безопасность',
  Integration: 'Интеграционные',
  INTEGRATION: 'Интеграционные',
  Performance: 'Производительность',
  PERFORMANCE: 'Производительность',
};

const packageTitleLabels: Record<string, string> = {
  'Software Testing Pack': 'Пакет тестирования ПО',
};

const scenarioTitleLabels: Record<string, string> = {
  'CRUD API - позитивные кейсы': 'API управления заказами - позитивные кейсы',
};

const qualityTitleLabels: Record<string, string> = {
  JSON_SCHEMA: 'Валидность JSON-схемы',
  EXPECTED_BEHAVIOR: 'Соответствие ожидаемому поведению',
  POLICY_COMPLIANCE: 'Соответствие политикам',
  TRACEABILITY: 'Трассируемость',
  LATENCY_SLA: 'Норматив задержки',
  TOKEN_BUDGET: 'Бюджет токенов',
  REPRODUCIBILITY: 'Воспроизводимость',
  RUN_EXECUTION: 'Выполнение прогона',
};

const environmentLabels: Record<string, string> = {
  'prod-like (eu-central-1)': 'Прод-подобное окружение (eu-central-1)',
  'stage-local': 'Локальный стенд',
};

function stringifyJson(value: unknown): string {
  if (!value || (typeof value === 'object' && Object.keys(value as Record<string, unknown>).length === 0)) {
    return '{\n  "состояние": "пусто"\n}';
  }
  return JSON.stringify(value, null, 2);
}

function formatDateTime(value?: string): string {
  if (!value) {
    return '-';
  }
  return new Intl.DateTimeFormat('ru-RU', {
    day: '2-digit',
    month: '2-digit',
    year: 'numeric',
    hour: '2-digit',
    minute: '2-digit',
  }).format(new Date(value));
}

function formatDuration(value?: unknown): string {
  const ms = typeof value === 'number' ? value : 0;
  if (!ms) {
    return '-';
  }
  if (ms < 1000) {
    return `${ms} мс`;
  }
  return `${(ms / 1000).toFixed(2)} сек`;
}

function numberValue(value: unknown, fallback = 0): number {
  if (typeof value === 'number') {
    return value;
  }
  if (typeof value === 'string') {
    const parsed = Number(value);
    return Number.isFinite(parsed) ? parsed : fallback;
  }
  return fallback;
}

function getTestCases(output: Record<string, unknown>): Array<Record<string, unknown>> {
  return Array.isArray(output.testCases) ? output.testCases as Array<Record<string, unknown>> : [];
}

function translateValue(value: unknown, dictionary: Record<string, string>): string {
  const normalized = String(value || '-');
  return dictionary[normalized] || normalized;
}

function getProgress(run?: TestbenchRunDto, eventProgress?: number): number {
  return Math.max(0, Math.min(100, eventProgress ?? run?.progress ?? 0));
}

function statusClass(status?: string): string {
  if (status === 'COMPLETED') {
    return styles.statusCompleted;
  }
  if (status === 'FAILED' || status === 'CANCELLED') {
    return styles.statusFailed;
  }
  if (status === 'RUNNING' || status === 'QUEUED') {
    return styles.statusRunning;
  }
  return '';
}

function verdictClass(verdict?: string): string {
  if (verdict === 'PASS') {
    return styles.pass;
  }
  if (verdict === 'FAIL') {
    return styles.fail;
  }
  if (verdict === 'WARN' || verdict === 'WARNING') {
    return styles.warn;
  }
  return styles.neutral;
}

function canApproveBaseline(run?: TestbenchRunDto): boolean {
  if (!run || run.status !== 'COMPLETED' || run.verdict !== 'PASS') {
    return false;
  }
  return !run.qualityChecks.some((check) => check.blocking && check.status !== 'PASS');
}

async function copyText(text: string) {
  await navigator.clipboard?.writeText(text);
  platformToast.success('Скопировано');
}

function CodeBlock({
  title,
  text,
  dark = true,
  formatButton,
}: {
  title: string;
  text: string;
  dark?: boolean;
  formatButton?: boolean;
}) {
  const lines = text.split('\n');
  return (
    <section className={styles.codeBlock}>
      <header className={styles.codeHeader}>
        <strong>{title}</strong>
        <div className={styles.codeActions}>
          {formatButton ? <Button type="button" appearance="transparent" size="small">Форматировать</Button> : null}
          <Button type="button" appearance="subtle" size="small" iconOnly aria-label={`Копировать: ${title}`} onClick={() => copyText(text)} icon={<Copy size={14} />} />
          <Button type="button" appearance="subtle" size="small" iconOnly aria-label={`Развернуть: ${title}`} icon={<Maximize2 size={14} />} />
        </div>
      </header>
      <div className={`${styles.codePanel} ${dark ? styles.codePanelDark : styles.codePanelLight}`}>
        {lines.map((line, index) => (
          <div className={styles.codeLine} key={`${title}-${index}-${line}`}>
            <span>{index + 1}</span>
            <code>{line || ' '}</code>
          </div>
        ))}
      </div>
    </section>
  );
}

function AgentCatalogSidebar({
  groups,
  agentName,
}: {
  groups: AgentCatalogGroupDto[];
  agentName: string;
}) {
  const { navigate } = useRouter();
  const [searchTerm, setSearchTerm] = useState('');
  const normalizedSearch = searchTerm.trim().toLocaleLowerCase('ru-RU');
  const visibleGroups = groups
    .map((group) => ({
      ...group,
      agents: group.agents.filter((agent) => agent.name.toLocaleLowerCase('ru-RU').includes(normalizedSearch)),
    }))
    .filter((group) => group.agents.length > 0);

  return (
    <aside className={styles.agentCatalog}>
      <div className={styles.catalogBrand}>
        <div className={styles.logo}>ИИ</div>
        <strong>Платформа ИИ-агентов</strong>
      </div>
      <div className={styles.catalogSearch}>
        <SearchInput value={searchTerm} onChange={setSearchTerm} placeholder="Поиск агентов..." aria-label="Поиск агентов" />
        <Button type="button" appearance="subtle" iconOnly aria-label="Фильтр агентов" icon={<Filter size={15} />} />
      </div>
      <div className={styles.catalogScroll}>
        {visibleGroups.map((group) => (
          <section className={styles.catalogGroup} key={group.level}>
            <header>
              <span>{catalogTitleLabels[group.title] || group.title}</span>
              <small>{group.agents.length} агентов</small>
            </header>
            {group.agents.map((agent) => (
              <Button
                type="button"
                appearance="subtle"
                className={`${styles.agentRow} ${agent.name === agentName ? styles.agentRowActive : ''}`}
                key={agent.name}
                aria-current={agent.name === agentName ? 'page' : undefined}
                onClick={() => navigate(`/agents/${encodeURIComponent(agent.name)}/testbench`)}
              >
                <span className={styles.agentGlyph}>◇</span>
                <span>{agent.name}</span>
                <i />
              </Button>
            ))}
          </section>
        ))}
      </div>
      <footer>v1.4.2 · © 2025 Платформа ИИ-агентов</footer>
    </aside>
  );
}

function QualityCard({ check }: { check: TestbenchQualityCheckDto }) {
  return (
    <details className={styles.qualityCard}>
      <summary>
        <span className={`${styles.checkIcon} ${verdictClass(check.status)}`}>
          <CheckCircle2 size={15} />
        </span>
        <strong>{check.sortOrder}. {qualityTitleLabels[check.code] || check.title}</strong>
        <em className={verdictClass(check.status)}>{verdictLabels[check.status] || check.status}</em>
        <ChevronDown size={15} />
      </summary>
      <p>{check.summary || 'Детали проверки появятся после выполнения прогона.'}</p>
      <pre>{stringifyJson(check.details)}</pre>
    </details>
  );
}

function BaselineDialog({
  run,
  onClose,
  onApprove,
  pending,
}: {
  run: TestbenchRunDto;
  onClose: () => void;
  onApprove: () => void;
  pending: boolean;
}) {
  return (
    <Modal
      isOpen
      title="Утвердить базовую версию?"
      onClose={onClose}
      beforeClose={() => !pending}
      footer={(
        <>
          <Button appearance="secondary" onClick={onClose} disabled={pending}>Отмена</Button>
          <Button appearance="primary" onClick={onApprove} loading={pending} icon={<BadgeCheck size={15} />}>
            {pending ? 'Утверждаем…' : 'Утвердить базовую версию'}
          </Button>
        </>
      )}
    >
        <dl>
          <dt>Агент</dt>
          <dd>{run.agentName}</dd>
          <dt>Прогон</dt>
          <dd>{run.runId}</dd>
          <dt>Вердикт</dt>
          <dd>{verdictLabels[run.verdict || ''] || run.verdict}</dd>
        </dl>
        <p>Текущая активная базовая версия сценария будет заменена этим прогоном.</p>
    </Modal>
  );
}

function ScenarioPanel({
  packages,
  scenarios,
  versions,
  packageId,
  scenarioId,
  versionId,
  activeVersion,
  model,
  environment,
  confidence,
  tokenBudget,
  onPackageChange,
  onScenarioChange,
  onVersionChange,
  onModelChange,
  onEnvironmentChange,
  onConfidenceChange,
  onTokenBudgetChange,
}: {
  packages: Array<{ id: string; title: string; version: string }>;
  scenarios: Array<{ id: string; code: string; title: string }>;
  versions: TestbenchScenarioVersionDto[];
  packageId: string;
  scenarioId: string;
  versionId: string;
  activeVersion?: TestbenchScenarioVersionDto;
  model: string;
  environment: string;
  confidence: number;
  tokenBudget: number;
  onPackageChange: (value: string) => void;
  onScenarioChange: (value: string) => void;
  onVersionChange: (value: string) => void;
  onModelChange: (value: string) => void;
  onEnvironmentChange: (value: string) => void;
  onConfidenceChange: (value: number) => void;
  onTokenBudgetChange: (value: number) => void;
}) {
  return (
    <aside className={styles.scenarioPanel}>
      <section>
        <h2>Сценарий</h2>
        <Field label="Пакет сценариев">
        <Select
          value={packageId}
          onChange={(event) => onPackageChange(event.target.value)}
          options={packages.map((item) => ({
            value: item.id,
            label: `${translateValue(item.title, packageTitleLabels)} ${item.version}`,
          }))}
        />
        </Field>

        <Field label="Сценарий">
        <Select
          value={scenarioId}
          onChange={(event) => onScenarioChange(event.target.value)}
          options={scenarios.map((item) => ({
            value: item.id,
            label: `${item.code}: ${translateValue(item.title, scenarioTitleLabels)}`,
          }))}
        />
        </Field>

        <Field label="Версия">
        <Select
          value={versionId}
          onChange={(event) => onVersionChange(event.target.value)}
          options={versions.map((item) => ({
            value: item.id,
            label: `${item.version}${item.active ? ' (активная)' : ''}`,
          }))}
        />
        </Field>
        <Button type="button" appearance="transparent" className={styles.linkButton}>Просмотр сценария</Button>
      </section>

      <section>
        <header className={styles.panelHeader}>
          <h3>Входные данные (JSON)</h3>
          <Button type="button" appearance="subtle" size="small" iconOnly aria-label="Копировать входные данные" onClick={() => copyText(stringifyJson(activeVersion?.inputPayload))} icon={<Copy size={14} />} />
        </header>
        <pre className={styles.payloadPreview}>{stringifyJson(activeVersion?.inputPayload)}</pre>
      </section>

      <section>
        <h3>Конфигурация запуска</h3>
        <Field label="Модель">
        <Select
          value={model}
          onChange={(event) => onModelChange(event.target.value)}
          options={Array.from(new Set([model, 'gpt-4o-2024-05-13', 'local-ollama-qwen2.5']))
            .map((value) => ({ value, label: value }))}
        />
        </Field>

        <Field label="Окружение">
        <Select
          value={environment}
          onChange={(event) => onEnvironmentChange(event.target.value)}
          options={[
            { value: 'prod-like (eu-central-1)', label: environmentLabels['prod-like (eu-central-1)'] },
            { value: 'stage-local', label: environmentLabels['stage-local'] },
          ]}
        />
        </Field>

        <strong>Доступ к инструментам</strong>
        <div className={styles.toolAccess}>
          <span>Разрешенные инструменты (6)</span>
          <Button type="button" appearance="transparent">Настроить</Button>
        </div>

        <div className={styles.dualFields}>
          <Field label="Порог уверенности">
            <Input type="number" min={0} max={1} step={0.01} value={String(confidence)} onChange={(event) => onConfidenceChange(Number(event.target.value))} />
          </Field>
          <Field label="Бюджет токенов">
            <Input type="number" min={100} max={20000} value={String(tokenBudget)} onChange={(event) => onTokenBudgetChange(Number(event.target.value))} />
          </Field>
        </div>
        <details className={styles.disclosure}>
          <summary>Дополнительные параметры</summary>
          <p>Параметры сценария наследуются из активной версии.</p>
        </details>
      </section>
    </aside>
  );
}

function CenterPanel({
  activeTab,
  onTabChange,
  inputPayload,
  prompt,
  rawOutput,
  parsedOutput,
  run,
}: {
  activeTab: MainTab;
  onTabChange: (tab: MainTab) => void;
  inputPayload: Record<string, unknown>;
  prompt: string;
  rawOutput: string;
  parsedOutput: Record<string, unknown>;
  run?: TestbenchRunDto;
}) {
  const testCases = getTestCases(parsedOutput);
  return (
    <section className={styles.centerPanel}>
      <Tabs
        id="agent-testbench-tabs"
        className={styles.tabs}
        activeTab={activeTab}
        onChange={(value) => onTabChange(value as MainTab)}
        ariaLabel="Данные прогона"
        tabs={tabs.map((tab) => ({ ...tab, panelId: 'agent-testbench-panel' }))}
      />

      <div
        id="agent-testbench-panel"
        role="tabpanel"
        aria-labelledby={`agent-testbench-tabs-tab-${activeTab}-${tabs.findIndex((tab) => tab.id === activeTab)}`}
        className={styles.centerContent}
      >
        {activeTab === 'input' ? (
          <>
            <CodeBlock title="Вход (сырой)" text={stringifyJson(inputPayload)} formatButton />
            <CodeBlock title="Ответ модели (сырой)" text={rawOutput} />
            <CodeBlock title="Ответ (разобранный) - структурированный результат" text={stringifyJson(parsedOutput)} dark={false} formatButton />
          </>
        ) : null}

        {activeTab === 'prompt' ? <CodeBlock title="Сформированный промпт" text={prompt} /> : null}

        {activeTab === 'trace' ? (
          <div className={styles.traceList}>
            {(run?.trace ?? []).length === 0 ? <div className={styles.emptyState}>Трассировка появится после запуска.</div> : null}
            {(run?.trace ?? []).map((event, index) => (
              <div className={styles.traceRow} key={`${event.stage}-${index}`}>
                <span className={`${styles.traceDot} ${statusClass(event.status)}`} />
                <div>
                  <strong>{stageLabels[event.stage] || event.stage}</strong>
                  <p>{event.message}</p>
                </div>
                <em>{event.progress}%</em>
                <time>{formatDateTime(event.timestamp)}</time>
              </div>
            ))}
          </div>
        ) : null}

        {activeTab === 'output' ? (
          <div className={styles.outputTableShell}>
            <table className={styles.outputTable}>
              <thead>
                <tr>
                  <th>ID</th>
                  <th>Название</th>
                  <th>Приоритет</th>
                  <th>Категория</th>
                  <th>Предусловия</th>
                  <th>Шаги</th>
                </tr>
              </thead>
              <tbody>
                {testCases.map((testCase, index) => (
                  <tr key={`${testCase.id}-${index}`}>
                    <td>{String(testCase.id || '-')}</td>
                    <td>{String(testCase.title || '-')}</td>
                    <td>{translateValue(testCase.priority, priorityLabels)}</td>
                    <td>{translateValue(testCase.category, categoryLabels)}</td>
                    <td>{Array.isArray(testCase.preconditions) ? testCase.preconditions.join(', ') : '-'}</td>
                    <td>{Array.isArray(testCase.steps) ? testCase.steps.length : 0}</td>
                  </tr>
                ))}
              </tbody>
            </table>
            {testCases.length === 0 ? <div className={styles.emptyState}>Структурированные тест-кейсы появятся после выполнения.</div> : null}
          </div>
        ) : null}

        {activeTab === 'artifacts' ? (
          <div className={styles.artifactList}>
            {(run?.artifacts ?? []).map((artifact) => (
              <Button appearance="subtle" type="button" key={artifact.id} onClick={() => copyText(artifact.internalUri)}>
                <FileText size={16} />
                <span>
                  <strong>{artifact.title}</strong>
                  <small>{artifact.internalUri}</small>
                </span>
              </Button>
            ))}
            {(run?.artifacts ?? []).length === 0 ? <div className={styles.emptyState}>Внутренние артефакты появятся после прогона.</div> : null}
          </div>
        ) : null}
      </div>
    </section>
  );
}

export function AgentTestbenchPage({ agentName = DEFAULT_AGENT }: { agentName?: string }) {
  const queryClient = useQueryClient();
  const [selectedPackageId, setSelectedPackageId] = useState('');
  const [selectedScenarioId, setSelectedScenarioId] = useState('');
  const [selectedVersionId, setSelectedVersionId] = useState('');
  const [activeRunId, setActiveRunId] = useState<string | null>(null);
  const [activeTab, setActiveTab] = useState<MainTab>('input');
  const [baselineDialogOpen, setBaselineDialogOpen] = useState(false);
  const [model, setModel] = useState('gpt-4o-2024-05-13');
  const [environment, setEnvironment] = useState('prod-like (eu-central-1)');
  const [confidence, setConfidence] = useState(0.75);
  const [tokenBudget, setTokenBudget] = useState(4000);

  const catalogQuery = useQuery({
    queryKey: ['agent-testbench', 'catalog', agentName],
    queryFn: () => getAgentTestbenchCatalog(agentName),
  });

  const packagesQuery = useQuery({
    queryKey: ['agent-testbench', 'packages', agentName],
    queryFn: () => getTestbenchScenarioPackages(agentName),
  });

  const packages = packagesQuery.data ?? [];

  useEffect(() => {
    if (!selectedPackageId && packages.length > 0) {
      setSelectedPackageId(packages[0].id);
    }
  }, [packages, selectedPackageId]);

  const scenariosQuery = useQuery({
    queryKey: ['agent-testbench', 'scenarios', selectedPackageId, agentName],
    queryFn: () => getTestbenchScenarios(selectedPackageId, agentName),
    enabled: !!selectedPackageId,
  });

  const scenarios = scenariosQuery.data ?? [];

  useEffect(() => {
    if (scenarios.length > 0 && !scenarios.some((scenario) => scenario.id === selectedScenarioId)) {
      setSelectedScenarioId(scenarios[0].id);
    }
  }, [scenarios, selectedScenarioId]);

  const versionsQuery = useQuery({
    queryKey: ['agent-testbench', 'versions', selectedScenarioId],
    queryFn: () => getTestbenchScenarioVersions(selectedScenarioId),
    enabled: !!selectedScenarioId,
  });

  const versions = versionsQuery.data ?? [];

  useEffect(() => {
    if (versions.length > 0 && !versions.some((version) => version.id === selectedVersionId)) {
      setSelectedVersionId((versions.find((version) => version.active) ?? versions[0]).id);
    }
  }, [versions, selectedVersionId]);

  const activeVersion = versions.find((version) => version.id === selectedVersionId);

  useEffect(() => {
    if (!activeVersion) {
      return;
    }
    const config = activeVersion.modelConfig || {};
    const profile = activeVersion.qualityProfile || {};
    setModel(String(config.model || 'gpt-4o-2024-05-13'));
    setEnvironment(String(config.environment || 'prod-like (eu-central-1)'));
    setConfidence(numberValue(profile.confidenceThreshold, 0.75));
    setTokenBudget(numberValue(profile.defaultTokenBudget, 4000));
  }, [activeVersion?.id]);

  const historyQuery = useQuery({
    queryKey: ['agent-testbench', 'runs', agentName, selectedScenarioId],
    queryFn: () => getTestbenchRuns({ agentName, scenarioId: selectedScenarioId, limit: HISTORY_LIMIT }),
    enabled: !!selectedScenarioId,
    refetchInterval: 8000,
  });

  const historyRuns = historyQuery.data ?? [];

  useEffect(() => {
    if (!activeRunId && historyRuns.length > 0) {
      setActiveRunId(historyRuns[0].runId);
    }
  }, [activeRunId, historyRuns]);

  const runQuery = useQuery({
    queryKey: ['agent-testbench', 'run', activeRunId],
    queryFn: () => getTestbenchRun(activeRunId as string),
    enabled: !!activeRunId,
    refetchInterval: (query) => {
      const status = query.state.data?.status;
      return status === 'RUNNING' || status === 'QUEUED' ? 3000 : false;
    },
  });

  const { progressEvent } = useTestbenchRunEvents(activeRunId);
  const activeRun = runQuery.data ?? historyRuns.find((run) => run.runId === activeRunId);
  const progress = getProgress(activeRun, progressEvent?.progress);
  const currentStage = progressEvent?.stage || activeRun?.currentStage || 'QUEUED';
  const inputPayload = activeRun?.inputPayload ?? activeVersion?.inputPayload ?? {};
  const prompt = activeRun?.renderedPrompt || 'Промпт будет построен после запуска сценария.';
  const rawOutput = activeRun?.rawModelOutput || 'Ответ модели появится после выполнения прогона.';
  const parsedOutput = activeRun?.parsedOutput ?? {};
  const metrics = activeRun?.metrics ?? {};

  const createRunMutation = useMutation({
    mutationFn: createTestbenchRun,
    onSuccess: (run) => {
      setActiveRunId(run.runId);
      setActiveTab('trace');
      platformToast.success('Тест запущен');
      queryClient.invalidateQueries({ queryKey: ['agent-testbench', 'runs'] });
    },
    onError: (error: Error) => platformToast.error(`Не удалось запустить тест: ${error.message}`),
  });

  const createRunSetMutation = useMutation({
    mutationFn: createTestbenchRunSet,
    onSuccess: (response) => {
      setActiveRunId(response.runs[0]?.runId ?? null);
      setActiveTab('trace');
      platformToast.success(`Набор запущен: ${response.totalRuns}`);
      queryClient.invalidateQueries({ queryKey: ['agent-testbench', 'runs'] });
    },
    onError: (error: Error) => platformToast.error(`Не удалось запустить набор: ${error.message}`),
  });

  const compareMutation = useMutation({
    mutationFn: () => compareTestbenchRuns(historyRuns[0].runId, historyRuns[1].runId),
    onSuccess: () => platformToast.success('Прогоны сравнены'),
    onError: (error: Error) => platformToast.error(`Не удалось сравнить прогоны: ${error.message}`),
  });

  const approveBaselineMutation = useMutation({
    mutationFn: () => approveTestbenchBaseline(activeRunId as string),
    onSuccess: () => {
      setBaselineDialogOpen(false);
      platformToast.success('Базовая версия утверждена');
      queryClient.invalidateQueries({ queryKey: ['agent-testbench'] });
    },
    onError: (error: Error) => platformToast.error(`Не удалось утвердить базовую версию: ${error.message}`),
  });

  const readyToRun = !!selectedVersionId && !createRunMutation.isPending;
  const verdict = activeRun?.verdict || (activeRun?.status === 'COMPLETED' ? 'PASS' : undefined);

  return (
    <div className={styles.root}>
      <AgentCatalogSidebar groups={catalogQuery.data ?? []} agentName={agentName} />

      <div className={styles.mainShell}>
        <header className={styles.topBar}>
          <div className={styles.productTitle}>
            <strong>Стенд</strong>
            <span>Универсальный</span>
          </div>
          <nav className={styles.topNav}>
            <Button type="button" appearance="transparent" icon={<Bell size={15} />}>Уведомления</Button>
            <Button type="button" appearance="transparent" icon={<FileText size={15} />}>Документация</Button>
            <Button type="button" appearance="transparent" icon={<Settings size={15} />}>Настройки</Button>
            <Button type="button" appearance="transparent" className={styles.avatar} icon={<UserCircle size={20} />}>AD<ChevronDown size={13} /></Button>
          </nav>
        </header>

        <div className={styles.actionBar}>
          <div>
            <strong>Тестирование агента: {agentName} (L3 специалист)</strong>
            <span className={styles.readyPill}>Готов к запуску</span>
          </div>
          <div className={styles.actionButtons}>
            <Button
              type="button"
              appearance="primary"
              className={styles.primaryButton}
              disabled={!readyToRun}
              onClick={() => createRunMutation.mutate({
                agentName,
                scenarioVersionId: selectedVersionId,
                inputPayloadOverride: null,
                modelConfig: { model, environment, confidenceThreshold: confidence, tokenBudget },
              })}
              icon={<Play size={15} />}
            >
              Запустить тест
            </Button>
            <Button
              type="button"
              appearance="secondary"
              className={styles.secondaryButton}
              disabled={!selectedPackageId || createRunSetMutation.isPending}
              onClick={() => createRunSetMutation.mutate({
                agentName,
                packageId: selectedPackageId,
                modelConfig: { model, environment, confidenceThreshold: confidence, tokenBudget },
              })}
              icon={<ClipboardCheck size={15} />}
            >
              Запустить набор
            </Button>
            <Button type="button" appearance="secondary" className={styles.secondaryButton} disabled={historyRuns.length < 2 || compareMutation.isPending} onClick={() => compareMutation.mutate()} icon={<GitCompareArrows size={15} />}>
              Сравнить прогоны
            </Button>
            <Button type="button" appearance="primary" className={styles.primaryButton} disabled={!canApproveBaseline(activeRun)} onClick={() => setBaselineDialogOpen(true)} icon={<BadgeCheck size={15} />}>
              Утвердить базовую версию
            </Button>
          </div>
        </div>

        <div className={styles.workArea}>
          <ScenarioPanel
            packages={packages}
            scenarios={scenarios}
            versions={versions}
            packageId={selectedPackageId}
            scenarioId={selectedScenarioId}
            versionId={selectedVersionId}
            activeVersion={activeVersion}
            model={model}
            environment={environment}
            confidence={confidence}
            tokenBudget={tokenBudget}
            onPackageChange={(value) => {
              setSelectedPackageId(value);
              setSelectedScenarioId('');
              setSelectedVersionId('');
              setActiveRunId(null);
            }}
            onScenarioChange={(value) => {
              setSelectedScenarioId(value);
              setSelectedVersionId('');
              setActiveRunId(null);
            }}
            onVersionChange={setSelectedVersionId}
            onModelChange={setModel}
            onEnvironmentChange={setEnvironment}
            onConfidenceChange={setConfidence}
            onTokenBudgetChange={setTokenBudget}
          />

          <CenterPanel
            activeTab={activeTab}
            onTabChange={setActiveTab}
            inputPayload={inputPayload}
            prompt={prompt}
            rawOutput={rawOutput}
            parsedOutput={parsedOutput}
            run={activeRun}
          />

          <aside className={styles.qualityPanel}>
            <section className={styles.progressCard}>
              <div>
                <strong>{activeRun ? `Прогон ${activeRun.runId.slice(0, 8)}` : 'Прогон не выбран'}</strong>
                <span className={`${styles.statusBadge} ${statusClass(activeRun?.status)}`}>{statusLabels[activeRun?.status || 'QUEUED'] || activeRun?.status || 'В ожидании'}</span>
              </div>
              <p>{stageLabels[currentStage] || currentStage}</p>
              <progress className={styles.progressTrack} value={progress} max={100} aria-label="Ход выполнения прогона">{progress}%</progress>
            </section>

            <section>
              <header className={styles.qualityHeader}>
                <strong>Проверки качества</strong>
                <span>Итог</span>
              </header>
              <div className={styles.qualityList}>
                {(activeRun?.qualityChecks ?? []).map((check) => <QualityCard check={check} key={check.code} />)}
                {(activeRun?.qualityChecks ?? []).length === 0 ? <div className={styles.emptyState}>Проверки появятся после запуска.</div> : null}
              </div>
            </section>

            <section className={styles.verdictPanel}>
              <strong>Итоговый вердикт</strong>
              <div className={verdictClass(verdict)}>
                <ShieldCheck size={34} />
                <span>{verdictLabels[verdict || ''] || '-'}</span>
              </div>
              <p>Уверенность: {String(metrics.confidence ?? '-')} · Оценено: {formatDateTime(activeRun?.completedAt)}</p>
              <p>Базовая версия: {activeRun?.baseline?.baselineVersion || 'не утверждена'}</p>
            </section>

            <section className={styles.metricsGrid}>
              <div><span>Латентность</span><strong>{formatDuration(metrics.durationMs)}</strong></div>
              <div><span>Токены</span><strong>{String(metrics.totalTokens ?? 0)}</strong></div>
              <div><span>Сгенерировано</span><strong>{String(metrics.generated ?? getTestCases(parsedOutput).length)}</strong></div>
              <div><span>Детерминизм</span><strong>{String(metrics.determinism ?? '-')}</strong></div>
            </section>

            <section className={styles.historyPanel}>
              <header>
                <strong>История запусков</strong>
                <span>См. все</span>
              </header>
              {historyRuns.map((run) => (
                <Button appearance="subtle" type="button" className={run.runId === activeRunId ? styles.historyActive : undefined} key={run.runId} onClick={() => setActiveRunId(run.runId)}>
                  <span>{formatDateTime(run.startedAt)}</span>
                  <strong>{run.runId.slice(0, 8)}</strong>
                  <em className={verdictClass(run.verdict)}>{verdictLabels[run.verdict || ''] || statusLabels[run.status] || run.status}</em>
                </Button>
              ))}
            </section>

            <section className={styles.relatedArtifacts}>
              <strong>Связанные артефакты</strong>
              <span>{activeRun?.artifacts.length ?? 0}</span>
              <ChevronRight size={16} />
            </section>
          </aside>
        </div>
      </div>

      {compareMutation.data ? (
        <div className={styles.compareDock}>
          <header>
            <strong>Сравнение прогонов</strong>
            <Button type="button" appearance="subtle" iconOnly aria-label="Закрыть сравнение" onClick={() => compareMutation.reset()} icon={<X size={16} />} />
          </header>
          <pre>{stringifyJson(compareMutation.data.differences)}</pre>
        </div>
      ) : null}

      {baselineDialogOpen && activeRun ? (
        <BaselineDialog
          run={activeRun}
          pending={approveBaselineMutation.isPending}
          onClose={() => setBaselineDialogOpen(false)}
          onApprove={() => approveBaselineMutation.mutate()}
        />
      ) : null}
    </div>
  );
}
