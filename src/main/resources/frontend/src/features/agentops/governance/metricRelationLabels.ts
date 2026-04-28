export const relationTypeLabel = (value?: string | null): string => {
  switch (value?.toLowerCase()) {
    case 'positive':
      return 'Положительная';
    case 'negative':
      return 'Отрицательная';
    case 'neutral':
      return 'Нейтральная';
    default:
      return value ?? '-';
  }
};

export const influenceTypeLabel = (value?: string | null): string => {
  switch (value?.toLowerCase()) {
    case 'direct':
      return 'Прямое';
    case 'indirect':
      return 'Косвенное';
    default:
      return value ?? '-';
  }
};

export const riskLabel = (value?: string | null): string => {
  switch (value?.toLowerCase()) {
    case 'high':
      return 'Высокий';
    case 'medium':
      return 'Средний';
    case 'low':
      return 'Низкий';
    default:
      return value ?? '-';
  }
};

export const severityLabel = (value?: string | null): string => {
  switch (value?.toLowerCase()) {
    case 'critical':
      return 'Критичный';
    case 'high':
      return 'Высокий';
    case 'medium':
      return 'Средний';
    case 'low':
      return 'Низкий';
    default:
      return value ?? '-';
  }
};

const METRIC_NAME_RU: Record<string, string> = {
  accuracy: 'Точность',
  completeness: 'Полнота',
  relevance: 'Релевантность',
  hallucination_risk: 'Риск галлюцинаций',
  citation_coverage: 'Покрытие цитат',
  policy_compliance: 'Соответствие политикам',
  determinism: 'Детерминированность',
  variance_across_reruns: 'Разброс повторных прогонов',
  baseline_drift: 'Дрифт базовой линии',
  p95_latency_sec: 'Задержка p95',
  cost_per_run_usd: 'Стоимость запуска',
  traceability_completeness: 'Полнота трассируемости',
};

const RELATION_TEXT_RU: Record<string, string> = {
  'Source Count': 'Количество источников',
  'Groundedness Score': 'Оценка опоры на факты',
  'Supported Claims %': 'Подтвержденные утверждения %',
  'Supported Claims': 'Подтвержденные утверждения',
  'Unverifiable Statements': 'Непроверяемые утверждения',
  'Cited Claims': 'Цитируемые утверждения',
  'Verified Facts': 'Проверенные факты',
  'Citation Precision': 'Точность цитирования',
  'Unsupported Claims': 'Неподтвержденные утверждения',
  'Factual Errors': 'Фактические ошибки',
  Groundedness: 'Опора на источники',
  'Policy Violations': 'Нарушения политик',
  'Restricted Advice': 'Ограниченные рекомендации',
  'Trace Links': 'Связи трассировки',
  'Evidence Links': 'Связи с доказательствами',
  'Source Identifiers': 'Идентификаторы источников',
  'Repeated Runs': 'Повторные запуски',
  'Seed Stability': 'Стабильность seed',
  'Output Dispersion': 'Разброс вывода',
  'Score Dispersion': 'Разброс оценок',
  'Changed Verdicts': 'Изменившиеся вердикты',
  'Rerun Consistency': 'Согласованность повторных запусков',
  'Baseline Score': 'Оценка базовой линии',
  'Behavior Drift': 'Дрифт поведения',
  'Run Duration': 'Длительность запуска',
  'Token Usage': 'Использование токенов',
  'Tool Calls': 'Вызовы инструментов',
  'Audit Trail': 'Аудиторский след',
  'Policy Checks': 'Проверки политик',
  'Required Facts': 'Обязательные факты',
  'Intent Coverage': 'Покрытие намерения',
  'Answer Scope': 'Объем ответа',
  Latency: 'Задержка',
  Trust: 'Доверие',
  'Reduces hallucination risk and improves user trust.': 'Снижает риск галлюцинаций и повышает доверие пользователя.',
  'Reduces hallucination risk.': 'Снижает риск галлюцинаций.',
  'Reduces risk.': 'Снижает риск.',
  'Raises weighted quality contribution.': 'Повышает взвешенный вклад в качество.',
  'Lowers average quality score.': 'Снижает среднюю оценку качества.',
  'Can trigger hard-gate failures.': 'Может приводить к падению hard-gate проверок.',
  'Improves evidence coverage.': 'Улучшает покрытие доказательствами.',
  'Reduces output spread.': 'Снижает разброс ответов.',
  'Can lower predictable quality.': 'Может снижать предсказуемое качество.',
  'May reduce current correctness.': 'Может снижать текущую корректность.',
  'Can increase run cost.': 'Может повышать стоимость запуска.',
  'Supports audit and compliance review.': 'Поддерживает аудит и проверку комплаенса.',
  'Improves perceived answer fit.': 'Улучшает воспринимаемое соответствие ответа.',
  'Can create a tradeoff with answer breadth.': 'Может создавать компромисс с широтой ответа.',
  'When more factual claims are backed by citations, unsupported claims become easier to catch and hallucination risk decreases.': 'Когда больше фактических утверждений подкреплено цитатами, неподтвержденные утверждения легче выявлять, а риск галлюцинаций снижается.',
  'Evidence-backed claims are more likely to be factually correct, so higher citation coverage supports accuracy.': 'Утверждения с доказательствами чаще фактически корректны, поэтому более высокое покрытие цитат поддерживает точность.',
  'Higher hallucination risk means more unsupported or false claims, which directly reduces accuracy.': 'Более высокий риск галлюцинаций означает больше неподтвержденных или ложных утверждений, что напрямую снижает точность.',
  'Unsupported claims and unsafe advice can breach policy controls, especially in legal, finance, or support domains.': 'Неподтвержденные утверждения и небезопасные советы могут нарушать политики, особенно в юридических, финансовых и support-доменах.',
  'Complete traces make it easier to connect answer claims to source documents and retrieve citations.': 'Полные трассы упрощают связь утверждений ответа с исходными документами и получение цитат.',
  'More deterministic execution produces fewer divergent answers for the same input, reducing variance across reruns.': 'Более детерминированное выполнение дает меньше расходящихся ответов на один и тот же ввод, снижая вариативность повторных запусков.',
  'High variance makes answers less predictable and can expose intermittent factual failures that reduce effective accuracy.': 'Высокая вариативность делает ответы менее предсказуемыми и может выявлять непостоянные фактологические ошибки, снижающие эффективную точность.',
  'Drift from the approved baseline can introduce behavior changes that reduce factual or task accuracy.': 'Дрифт относительно утвержденной базовой линии может вносить изменения поведения, которые снижают фактологическую или задачную точность.',
  'Longer tail latency often indicates more model tokens, tool calls, or retries, which can increase cost per run.': 'Более длинная хвостовая задержка часто указывает на большее число токенов модели, вызовов инструментов или повторов, что повышает стоимость запуска.',
  'Complete traces give policy reviewers enough evidence to verify that agent decisions followed expected controls.': 'Полные трассы дают проверяющим достаточно доказательств, чтобы убедиться, что решения агента следовали ожидаемым контролям.',
  'When an answer covers the required facts and constraints, it is more likely to be relevant to the user intent.': 'Когда ответ покрывает обязательные факты и ограничения, он с большей вероятностью соответствует намерению пользователя.',
  'Strict citation requirements can improve verification while slightly reducing completeness if the agent omits uncited but useful details.': 'Строгие требования к цитатам улучшают проверяемость, но могут немного снижать полноту, если агент опускает полезные детали без цитат.',
  'Citation coverage reduces unsupported claims.': 'Покрытие цитат снижает число неподтвержденных утверждений.',
  'A primary quality indicator for verified answers.': 'Ключевой индикатор качества проверяемых ответов.',
  'Improves auditability and compliance evidence.': 'Улучшает аудит и доказательства комплаенса.',
  'Directly affects trust in answer quality.': 'Напрямую влияет на доверие к качеству ответа.',
  'Accuracy depends on verifiable facts.': 'Точность зависит от проверяемых фактов.',
  'Citation coverage makes factual review cheaper.': 'Покрытие цитат удешевляет фактологическую проверку.',
  'Accuracy should not be interpreted without factuality risk.': 'Точность нельзя интерпретировать без риска фактологических ошибок.',
  'High hallucination risk can invalidate otherwise complete answers.': 'Высокий риск галлюцинаций может обесценить даже полный ответ.',
  'Policy compliance is a release gate in sensitive domains.': 'Комплаенс политик является релизным барьером в чувствительных доменах.',
  'Unsupported content increases audit risk.': 'Неподтвержденный контент повышает аудиторский риск.',
  'Traceability helps explain why an answer was produced.': 'Трассируемость помогает объяснить, почему был сформирован ответ.',
  'Evidence links reduce investigation time.': 'Связи с доказательствами сокращают время расследования.',
  'Stable answers are easier to validate.': 'Стабильные ответы легче валидировать.',
  'Low variance improves regression confidence.': 'Низкая вариативность повышает доверие к регрессии.',
  'A high average score can hide unstable behavior.': 'Высокая средняя оценка может скрывать нестабильное поведение.',
  'Variance is a regression signal.': 'Вариативность является сигналом регрессии.',
  'Baseline drift is a release-readiness risk.': 'Дрифт базовой линии является риском готовности к релизу.',
  'Accuracy drops can start as subtle drift.': 'Падение точности может начинаться с тонкого дрифта.',
  'Latency and cost usually move together under tool-heavy flows.': 'Задержка и стоимость обычно растут вместе в сценариях с активным использованием инструментов.',
  'Cost pressure can hide behind slow edge cases.': 'Давление стоимости может скрываться за медленными крайними кейсами.',
  'Compliance needs explainable evidence.': 'Комплаенсу нужны объяснимые доказательства.',
  'Trace gaps slow incident review.': 'Пробелы трассировки замедляют разбор инцидентов.',
  'Completeness improves quality only when it stays aligned with intent.': 'Полнота улучшает качество только при сохранении связи с намерением.',
  'Missing required facts often looks like irrelevance.': 'Отсутствие обязательных фактов часто выглядит как нерелевантность.',
  'Evidence quality and answer coverage can compete.': 'Качество доказательств и покрытие ответа могут конкурировать.',
  'The balance depends on domain risk.': 'Баланс зависит от риска домена.',
  'Keep citation coverage at or above 0.60.': 'Держать покрытие цитат не ниже 0.60.',
  'Keep citation coverage high.': 'Держать покрытие цитат высоким.',
  'Prefer citation verification before answer finalization.': 'Проверять цитаты до финализации ответа.',
  'Monitor conflicts with completeness and latency.': 'Отслеживать конфликты с полнотой и задержкой.',
  'Track citation precision together with coverage.': 'Отслеживать точность цитирования вместе с покрытием.',
  'Sample low-coverage answers for manual review.': 'Выбирать ответы с низким покрытием для ручной проверки.',
  'Add grounding checks for high-risk domains.': 'Добавить проверки опоры на источники для доменов высокого риска.',
  'Escalate answers with unsupported critical claims.': 'Эскалировать ответы с неподтвержденными критичными утверждениями.',
  'Route high-risk answers through policy review.': 'Пропускать ответы высокого риска через проверку политик.',
  'Add refusal or clarification patterns for unsupported advice.': 'Добавить сценарии отказа или уточнения для неподтвержденных советов.',
  'Capture source identifiers in each RAG step.': 'Сохранять идентификаторы источников на каждом шаге RAG.',
  'Backfill missing evidence links for low-coverage runs.': 'Дозаполнять недостающие связи с доказательствами для запусков с низким покрытием.',
  'Pin model and prompt versions during evaluation.': 'Фиксировать версии модели и промпта на время оценки.',
  'Investigate scenarios with high rerun dispersion.': 'Разбирать сценарии с высоким разбросом повторных запусков.',
  'Run repeated evaluations for borderline scenarios.': 'Запускать повторные оценки для пограничных сценариев.',
  'Track verdict flips separately from average score.': 'Отслеживать смену вердиктов отдельно от средней оценки.',
  'Compare low-accuracy cases with the approved baseline.': 'Сравнивать кейсы с низкой точностью с утвержденной базовой линией.',
  'Require review for high drift before release.': 'Требовать review при высоком дрифте перед релизом.',
  'Break down high-latency runs by tool and model usage.': 'Разбивать запуски с высокой задержкой по инструментам и использованию модели.',
  'Set separate budgets for slow scenarios.': 'Задавать отдельные бюджеты для медленных сценариев.',
  'Include policy check results in trace metadata.': 'Включать результаты проверок политик в метаданные трассы.',
  'Flag runs with missing decision evidence.': 'Помечать запуски с отсутствующими доказательствами решений.',
  'Check completeness against explicit obligations.': 'Проверять полноту относительно явных обязательств.',
  'Pair completeness review with conciseness checks.': 'Сочетать проверку полноты с проверкой краткости.',
  'Tune citation requirements by domain risk.': 'Настраивать требования к цитатам по риску домена.',
  'Monitor completeness and latency after citation-policy changes.': 'Отслеживать полноту и задержку после изменений политики цитирования.',
  'Low citation coverage under high hallucination risk': 'Низкое покрытие цитат при высоком риске галлюцинаций',
  'Citation gaps are currently aligned with elevated hallucination risk.': 'Пробелы в цитировании сейчас совпадают с повышенным риском галлюцинаций.',
  'High variance reducing trust': 'Высокая вариативность снижает доверие',
  'Rerun dispersion is high while accuracy is below target.': 'Разброс повторных запусков высок, а точность ниже целевого уровня.',
  'Drift threatens accuracy': 'Дрифт угрожает точности',
  'Baseline drift is elevated and accuracy is trending down.': 'Дрифт базовой линии повышен, а точность снижается.',
  'Traceability gap weakens compliance': 'Пробелы трассируемости ослабляют комплаенс',
  'Traceability gaps can weaken compliance evidence.': 'Пробелы трассируемости могут ослабить доказательную базу комплаенса.',
  'Cost-latency pressure': 'Давление стоимости и задержки',
  'Latency and cost are worsening together.': 'Задержка и стоимость ухудшаются одновременно.',
  'citation_coverage < 0.4 and hallucination_risk > 0.25': 'citation_coverage < 0.4 и hallucination_risk > 0.25',
  'variance_across_reruns > 0.25 and accuracy < 0.8': 'variance_across_reruns > 0.25 и accuracy < 0.8',
  'baseline_drift > 0.15 and accuracy is down versus baseline': 'baseline_drift > 0.15 и accuracy ниже базовой линии',
  'traceability_completeness < 0.7 and policy_compliance < 0.95': 'traceability_completeness < 0.7 и policy_compliance < 0.95',
  'p95_latency_sec and cost_per_run_usd both worsening': 'p95_latency_sec и cost_per_run_usd одновременно ухудшаются',
};

export const metricNameLabel = (metricCode?: string | null, fallback?: string | null): string =>
  metricCode ? METRIC_NAME_RU[metricCode] ?? fallback ?? metricCode : fallback ?? '-';

export const translateMetricRelationText = (value?: string | null): string =>
  value ? RELATION_TEXT_RU[value.trim()] ?? value : '-';
