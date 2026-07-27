import { createContext, useContext, type ReactNode } from 'react';
import { AppHeaderLayoutProvider } from '../../../components/containers/AppHeader';
import searchIconPolicyStyles from '../../../components/fluent/SectionSearchIconPolicy.module.css';
import styles from './MetricsSectionShell.module.css';

const MetricsSectionContext = createContext(false);

export const useMetricsSection = (): boolean => useContext(MetricsSectionContext);

interface MetricsDestination {
  href: string;
  label: string;
  aliases?: string[];
}

interface MetricsWorkspace {
  id: string;
  label: string;
  landingHref: string;
  destinations: MetricsDestination[];
}

interface MetricsDirection {
  id: string;
  label: string;
  landingHref: string;
  workspaces: MetricsWorkspace[];
}

export const metricsDirections: MetricsDirection[] = [
  {
    id: 'overview',
    label: 'Обзор и оценивание',
    landingHref: '/agentops/metrics-hub',
    workspaces: [
      {
        id: 'metrics-center',
        label: 'Центр метрик',
        landingHref: '/agentops/metrics-hub',
        destinations: [
          {
            href: '/agentops/metrics-hub',
            label: 'Обзор',
            aliases: ['/agentops/metrics'],
          },
          { href: '/agentops/agents/evaluation', label: 'Агенты' },
        ],
      },
      {
        id: 'observability',
        label: 'Стоимость и скорость',
        landingHref: '/agentops/observability',
        destinations: [
          { href: '/agentops/observability', label: 'Стоимость и скорость' },
        ],
      },
    ],
  },
  {
    id: 'profiles',
    label: 'Профили и формулы',
    landingHref: '/agentops/domains-profiles',
    workspaces: [
      {
        id: 'policies',
        label: 'Политики оценки',
        landingHref: '/agentops/evaluation-models',
        destinations: [
          {
            href: '/agentops/evaluation-models',
            label: 'Политики',
            aliases: ['/agentops/evaluation-profiles/new'],
          },
          { href: '/agentops/profile-comparison', label: 'Сравнение' },
        ],
      },
      {
        id: 'domains',
        label: 'Домены и профили',
        landingHref: '/agentops/domains-profiles',
        destinations: [
          { href: '/agentops/domains-profiles', label: 'Профили' },
          { href: '/agentops/metric-domains', label: 'Домены' },
          { href: '/agentops/domain-management', label: 'Модель расчёта' },
        ],
      },
      {
        id: 'formulas',
        label: 'Формулы и нормализация',
        landingHref: '/agentops/formula-lab',
        destinations: [
          { href: '/agentops/formula-lab', label: 'Формулы' },
          { href: '/agentops/normalization', label: 'Нормализация' },
        ],
      },
      {
        id: 'experiments',
        label: 'A/B-эксперименты',
        landingHref: '/agentops/ab-experiments',
        destinations: [
          { href: '/agentops/ab-experiments', label: 'A/B-эксперименты' },
        ],
      },
    ],
  },
  {
    id: 'catalog',
    label: 'Каталог метрик',
    landingHref: '/agentops/metric-catalog',
    workspaces: [
      {
        id: 'catalog',
        label: 'Каталог',
        landingHref: '/agentops/metric-catalog',
        destinations: [
          { href: '/agentops/metric-catalog', label: 'Метрики' },
          { href: '/agentops/metric-library', label: 'Шаблоны' },
          { href: '/agentops/metric-relations', label: 'Связи' },
        ],
      },
    ],
  },
  {
    id: 'signals',
    label: 'Сигналы и контракты',
    landingHref: '/agentops/raw-signals',
    workspaces: [
      {
        id: 'signals',
        label: 'Сигналы',
        landingHref: '/agentops/raw-signals',
        destinations: [
          { href: '/agentops/raw-signals', label: 'Реестр' },
          { href: '/agentops/signal-contracts', label: 'Контракты' },
          { href: '/agentops/signal-metric-mappings', label: 'Маппинг' },
        ],
      },
      {
        id: 'coverage',
        label: 'Покрытие сигналов',
        landingHref: '/agentops/signal-coverage-matrix',
        destinations: [
          { href: '/agentops/signal-coverage-matrix', label: 'По агентам' },
          { href: '/agentops/signal-domain-usage-matrix', label: 'По доменам' },
        ],
      },
    ],
  },
  {
    id: 'monitoring',
    label: 'Мониторинг и контроль',
    landingHref: '/agentops/evaluation-alerts',
    workspaces: [
      {
        id: 'alerts',
        label: 'Оповещения',
        landingHref: '/agentops/evaluation-alerts',
        destinations: [
          { href: '/agentops/evaluation-alerts', label: 'Активные' },
          { href: '/agentops/alerts-escalations', label: 'Правила и эскалации' },
        ],
      },
      {
        id: 'trends',
        label: 'Тренды и аномалии',
        landingHref: '/agentops/trends-drift',
        destinations: [
          { href: '/agentops/trends-drift', label: 'Тренды' },
          { href: '/agentops/signal-anomalies', label: 'Аномалии' },
        ],
      },
      {
        id: 'data-quality',
        label: 'Качество данных',
        landingHref: '/agentops/source-health',
        destinations: [
          { href: '/agentops/source-health', label: 'Источники' },
          { href: '/agentops/signal-quality-rules', label: 'Правила качества' },
        ],
      },
      {
        id: 'compliance',
        label: 'Безопасность и соответствие',
        landingHref: '/agentops/security-compliance',
        destinations: [
          { href: '/agentops/security-compliance', label: 'Безопасность и соответствие' },
        ],
      },
    ],
  },
];

const matchesDestination = (pathname: string, href: string) => (
  pathname === href || pathname.startsWith(`${href}/`)
);

const destinationMatchesPath = (pathname: string, destination: MetricsDestination): boolean => (
  [destination.href, ...(destination.aliases ?? [])].some((href) => matchesDestination(pathname, href))
);

const workspaceMatchesPath = (pathname: string, workspace: MetricsWorkspace): boolean => (
  workspace.destinations.some((destination) => destinationMatchesPath(pathname, destination))
);

export const isMetricsSectionPath = (pathname: string): boolean => metricsDirections.some((direction) => (
  direction.workspaces.some((workspace) => workspaceMatchesPath(pathname, workspace))
));

export const MetricsSectionShell = ({ children }: { children: ReactNode }) => (
  <MetricsSectionContext.Provider value>
    <AppHeaderLayoutProvider compact sticky>
      <div
        className={`${styles.shell} ${searchIconPolicyStyles.withoutDecorativeSearchIcons}`}
        data-metrics-section="true"
      >
        <div className={styles.content}>{children}</div>
      </div>
    </AppHeaderLayoutProvider>
  </MetricsSectionContext.Provider>
);
