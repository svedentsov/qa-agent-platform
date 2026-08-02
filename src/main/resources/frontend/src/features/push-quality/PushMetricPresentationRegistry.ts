import type { PushMetricResult, PushRowFilters } from './types';

export const PUSH_METRIC_PRESENTATION_REGISTRY_VERSION =
  'push-metric-presentation-v1';

export type PushMetricPresentation = 'KPI' | 'CHART' | 'TABLE';

export type PushMetricGroup =
  | 'verdict'
  | 'quality'
  | 'content'
  | 'diversity'
  | 'safety';

export type PushMetricPresentationDefinition = {
  metricKey: string;
  label: string;
  group: PushMetricGroup;
  presentation: PushMetricPresentation;
  drilldownFilter?: keyof PushRowFilters;
  visible?: boolean;
};

const definitions: PushMetricPresentationDefinition[] = [
  {
    metricKey: 'batch_system_verdict',
    label: 'Системный вердикт',
    group: 'verdict',
    presentation: 'KPI',
  },
  {
    metricKey: 'batch_effective_verdict',
    label: 'Итоговый вердикт',
    group: 'verdict',
    presentation: 'KPI',
  },
  {
    metricKey: 'batch_quality_score',
    label: 'Итоговая оценка качества',
    group: 'quality',
    presentation: 'KPI',
  },
  {
    metricKey: 'total_rows',
    label: 'Всего строк',
    group: 'verdict',
    presentation: 'KPI',
  },
  {
    metricKey: 'ready_rows',
    label: 'Готовы',
    group: 'verdict',
    presentation: 'KPI',
  },
  {
    metricKey: 'review_rows',
    label: 'Нужна проверка',
    group: 'verdict',
    presentation: 'KPI',
  },
  {
    metricKey: 'blocked_rows',
    label: 'Заблокированы',
    group: 'safety',
    presentation: 'KPI',
  },
  {
    metricKey: 'row_verdict_distribution',
    label: 'Распределение вердиктов',
    group: 'verdict',
    presentation: 'CHART',
    drilldownFilter: 'effectiveVerdict',
  },
  {
    metricKey: 'finding_severity_distribution',
    label: 'Критичность замечаний',
    group: 'safety',
    presentation: 'CHART',
    drilldownFilter: 'severity',
  },
  {
    metricKey: 'soft_score_quantiles',
    label: 'Квантили оценки качества',
    group: 'quality',
    presentation: 'KPI',
    visible: false,
  },
  {
    metricKey: 'soft_score_histogram',
    label: 'Распределение оценки качества',
    group: 'quality',
    presentation: 'CHART',
  },
  {
    metricKey: 'quality_dimension_summary',
    label: 'Измерения качества',
    group: 'quality',
    presentation: 'CHART',
  },
  {
    metricKey: 'issue_code_distribution',
    label: 'Основные коды проблем',
    group: 'safety',
    presentation: 'CHART',
    drilldownFilter: 'ruleCode',
  },
  {
    metricKey: 'claim_type_distribution',
    label: 'Типы утверждений',
    group: 'content',
    presentation: 'CHART',
    drilldownFilter: 'claimType',
  },
  {
    metricKey: 'detected_language_distribution',
    label: 'Языки',
    group: 'content',
    presentation: 'CHART',
    drilldownFilter: 'language',
  },
  {
    metricKey: 'cta_distribution',
    label: 'CTA',
    group: 'content',
    presentation: 'CHART',
  },
  {
    metricKey: 'topic_distribution',
    label: 'Темы',
    group: 'content',
    presentation: 'CHART',
  },
  {
    metricKey: 'discount_distribution',
    label: 'Скидки',
    group: 'content',
    presentation: 'CHART',
  },
  {
    metricKey: 'tone_distribution',
    label: 'Тон коммуникации',
    group: 'content',
    presentation: 'CHART',
  },
  {
    metricKey: 'title_grapheme_histogram',
    label: 'Длина заголовка',
    group: 'content',
    presentation: 'CHART',
  },
  {
    metricKey: 'description_grapheme_histogram',
    label: 'Длина описания',
    group: 'content',
    presentation: 'CHART',
  },
  {
    metricKey: 'provider_limit_margin_histogram',
    label: 'Запас до ограничения провайдера',
    group: 'content',
    presentation: 'CHART',
  },
  {
    metricKey: 'exact_duplicate_rate',
    label: 'Доля точных дубликатов',
    group: 'diversity',
    presentation: 'KPI',
  },
  {
    metricKey: 'near_duplicate_rate',
    label: 'Доля близких дубликатов',
    group: 'diversity',
    presentation: 'KPI',
  },
  {
    metricKey: 'effective_variant_count',
    label: 'Эффективных вариантов',
    group: 'diversity',
    presentation: 'KPI',
  },
  {
    metricKey: 'top_cluster_share',
    label: 'Доля крупнейшего кластера',
    group: 'diversity',
    presentation: 'KPI',
  },
  {
    metricKey: 'semantic_cluster_size_distribution',
    label: 'Размеры семантических кластеров',
    group: 'diversity',
    presentation: 'CHART',
  },
  {
    metricKey: 'not_evaluated_dimension_distribution',
    label: 'Что не удалось оценить',
    group: 'quality',
    presentation: 'CHART',
  },
  {
    metricKey: 'hard_gate_rule_distribution',
    label: 'Блокирующие правила',
    group: 'safety',
    presentation: 'CHART',
    drilldownFilter: 'ruleCode',
  },
  {
    metricKey: 'outlier_rows',
    label: 'Строки-выбросы',
    group: 'quality',
    presentation: 'TABLE',
    drilldownFilter: 'outlier',
  },
];

if (definitions.length !== 30) {
  throw new Error('Push presentation registry must cover exactly 30 metrics');
}

const registry = new Map(
  definitions.map((definition) => [definition.metricKey, definition]),
);

export const pushMetricPresentationDefinitions = ():
PushMetricPresentationDefinition[] => [...definitions];

export const pushMetricPresentation = (
  metric: Pick<PushMetricResult, 'metricKey'>,
): PushMetricPresentationDefinition => registry.get(metric.metricKey) ?? {
  metricKey: metric.metricKey,
  label: metric.metricKey,
  group: 'quality',
  presentation: 'TABLE',
};

export const isPushMetricVisible = (
  metric: Pick<PushMetricResult, 'metricKey'>,
): boolean => pushMetricPresentation(metric).visible !== false;

export const pushMetricPresentationCoverage = (
  metrics: PushMetricResult[],
): {
  registered: number;
  presented: number;
  unknown: string[];
} => {
  const unknown = metrics
    .filter((metric) => !registry.has(metric.metricKey))
    .map((metric) => metric.metricKey);
  return {
    registered: metrics.length,
    presented: metrics.length,
    unknown,
  };
};
