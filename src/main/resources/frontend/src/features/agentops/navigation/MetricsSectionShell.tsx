import type { MouseEvent as ReactMouseEvent, ReactNode } from 'react';
import { Field, Link, Select } from '@fluentui/react-components';
import { useRouter } from '../../../hooks/useRouter';
import styles from './MetricsSectionShell.module.css';

interface MetricsDestination {
  href: string;
  label: string;
}

interface MetricsDirection {
  id: string;
  label: string;
  landingHref: string;
  destinations: MetricsDestination[];
}

export const metricsDirections: MetricsDirection[] = [
  {
    id: 'overview',
    label: 'Обзор и оценивание',
    landingHref: '/agentops/metrics-hub',
    destinations: [
      { href: '/agentops/metrics-hub', label: 'Центр метрик' },
      { href: '/agentops/agents/evaluation', label: 'Метрики агентов' },
      { href: '/agentops/metrics', label: 'Риски метрик' },
      { href: '/agentops/observability', label: 'Стоимость и производительность' },
    ],
  },
  {
    id: 'profiles',
    label: 'Профили и формулы',
    landingHref: '/agentops/domains-profiles',
    destinations: [
      { href: '/agentops/domains-profiles', label: 'Домены и профили' },
      { href: '/agentops/evaluation-models', label: 'Политики оценки' },
      { href: '/agentops/evaluation-profiles/new', label: 'Новый профиль оценки' },
      { href: '/agentops/formula-lab', label: 'Лаборатория формул' },
      { href: '/agentops/normalization', label: 'Нормализация' },
      { href: '/agentops/profile-comparison', label: 'Сравнение профилей' },
      { href: '/agentops/ab-experiments', label: 'A/B-эксперименты' },
      { href: '/agentops/metric-domains', label: 'Домены метрик' },
      { href: '/agentops/domain-management', label: 'Управление доменами' },
    ],
  },
  {
    id: 'catalog',
    label: 'Каталог метрик',
    landingHref: '/agentops/metric-catalog',
    destinations: [
      { href: '/agentops/metric-catalog', label: 'Каталог метрик' },
      { href: '/agentops/metric-library', label: 'Библиотека метрик' },
      { href: '/agentops/metric-relations', label: 'Связи метрик' },
    ],
  },
  {
    id: 'signals',
    label: 'Сигналы и контракты',
    landingHref: '/agentops/raw-signals',
    destinations: [
      { href: '/agentops/raw-signals', label: 'Каталог сигналов' },
      { href: '/agentops/signal-contracts', label: 'Схемы и контракты' },
      { href: '/agentops/signal-coverage-matrix', label: 'Матрица покрытия' },
      { href: '/agentops/signal-domain-usage-matrix', label: 'Сигналы по доменам' },
      { href: '/agentops/signal-metric-mappings', label: 'Маппинг сигналов' },
    ],
  },
  {
    id: 'monitoring',
    label: 'Мониторинг и контроль',
    landingHref: '/agentops/evaluation-alerts',
    destinations: [
      { href: '/agentops/evaluation-alerts', label: 'Оповещения об оценках' },
      { href: '/agentops/alerts-escalations', label: 'Алерты и эскалации' },
      { href: '/agentops/trends-drift', label: 'Тренды и дрейф' },
      { href: '/agentops/signal-anomalies', label: 'Аномалии сигналов' },
      { href: '/agentops/signal-quality-rules', label: 'Правила качества сигналов' },
      { href: '/agentops/source-health', label: 'Здоровье источников' },
      { href: '/agentops/security-compliance', label: 'Безопасность и соответствие' },
    ],
  },
];

const matchesDestination = (pathname: string, href: string) => (
  pathname === href || pathname.startsWith(`${href}/`)
);

export const isMetricsSectionPath = (pathname: string): boolean => metricsDirections.some((direction) => (
  direction.destinations.some((destination) => matchesDestination(pathname, destination.href))
));

export const MetricsSectionShell = ({ children }: { children: ReactNode }) => {
  const { pathname, navigate } = useRouter();
  const currentDirection = metricsDirections.find((direction) => (
    direction.destinations.some((destination) => matchesDestination(pathname, destination.href))
  )) ?? metricsDirections[0];
  const currentDestination = [...currentDirection.destinations]
    .sort((left, right) => right.href.length - left.href.length)
    .find((destination) => matchesDestination(pathname, destination.href))
    ?? currentDirection.destinations[0];

  const handleDirectionClick = (event: ReactMouseEvent<HTMLAnchorElement>, href: string) => {
    if (
      event.button !== 0
      || event.ctrlKey
      || event.metaKey
      || event.shiftKey
      || event.altKey
    ) {
      return;
    }
    event.preventDefault();
    navigate(href);
  };

  return (
    <div className={styles.shell} data-metrics-section="true">
      <section className={styles.navigation} aria-label="Метрики">
        <div className={styles.directionLinks}>
          {metricsDirections.map((direction) => (
            <Link
              key={direction.id}
              as="a"
              href={direction.landingHref}
              className={styles.directionLink}
              aria-current={direction.id === currentDirection.id ? 'page' : undefined}
              onClick={(event) => handleDirectionClick(event, direction.landingHref)}
            >
              {direction.label}
            </Link>
          ))}
        </div>
        <Field label="Страница направления" className={styles.destinationField}>
          <Select
            aria-label="Страница направления метрик"
            value={currentDestination.href}
            onChange={(event) => navigate(event.target.value)}
          >
            {currentDirection.destinations.map((destination) => (
              <option key={destination.href} value={destination.href}>
                {destination.label}
              </option>
            ))}
          </Select>
        </Field>
      </section>
      <div className={styles.content}>{children}</div>
    </div>
  );
};
