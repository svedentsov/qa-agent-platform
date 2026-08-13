import { createHash } from 'node:crypto';
import { readFile, writeFile } from 'node:fs/promises';
import path from 'node:path';
import process from 'node:process';

const root = process.cwd();
const seedPath = path.join(root, 'src/main/resources/db/migration/V587__Create_database_managed_evaluator_templates.sql');
const matrixPath = path.join(root, '.codex-tmp/push-quality-clean-e2e-2026-08-09/tov-51-case-matrix.json');
const outputPath = path.join(root, 'src/main/resources/db/migration/V596__Create_numeric_evaluator_template_successors.sql');
const correctionPath = path.join(root, 'src/main/resources/db/migration/V597__Correct_numeric_evaluator_template_renderer_parity.sql');
const digestCorrectionPath = path.join(root, 'src/main/resources/db/migration/V598__Correct_numeric_evaluator_template_artifact_digests.sql');
const compactCorrectionPath = path.join(root, 'src/main/resources/db/migration/V599__Create_lint_clean_numeric_evaluator_templates.sql');
const evidenceMatrixPath = path.join(root, 'docs/plans/push-content-quality-gate/48c-numeric-evaluator-prompt-migration-matrix.json');
const evidenceSummaryPath = path.join(root, 'docs/plans/push-content-quality-gate/48c-numeric-evaluator-prompt-migration-matrix.md');
const calibrationCasesPath = path.join(root, 'docs/plans/push-content-quality-gate/48d-numeric-evaluator-calibration-cases.json');

const sha = value => createHash('sha256').update(value, 'utf8').digest('hex');
const artifactPromptDigest = value => {
  const prompt = Buffer.from(value, 'utf8');
  const artifact = Buffer.alloc(9 + prompt.length);
  artifact.write('PQEV1', 0, 5, 'ascii');
  artifact.writeInt32BE(prompt.length, 5);
  prompt.copy(artifact, 9);
  return createHash('sha256').update(artifact).digest('hex');
};
const uuid = seed => {
  const hex = createHash('md5').update(seed, 'utf8').digest('hex');
  return `${hex.slice(0, 8)}-${hex.slice(8, 12)}-${hex.slice(12, 16)}-${hex.slice(16, 20)}-${hex.slice(20)}`;
};
const stable = value => {
  if (Array.isArray(value)) return `[${value.map(stable).join(',')}]`;
  if (value && typeof value === 'object') return `{${Object.keys(value).sort().map(key => `${JSON.stringify(key)}:${stable(value[key])}`).join(',')}}`;
  return JSON.stringify(value);
};
const sql = value => `'${value.replaceAll("'", "''")}'`;
const list = values => values.length === 0 ? '— Нет.' : values.map(value => `— ${value}`).join('\n');
const escapeExample = value => String(value).replaceAll('\\', '\\\\').replaceAll('"', '\\"').replaceAll('\r', '\\r').replaceAll('\n', '\\n');

const seedSql = await readFile(seedPath, 'utf8');
const startToken = '$push_evaluator_template_seed$\n';
const endToken = '\n$push_evaluator_template_seed$::jsonb';
const start = seedSql.indexOf(startToken);
const end = seedSql.indexOf(endToken, start + startToken.length);
if (start < 0 || end < 0) throw new Error('V587 seed payload was not found');
const seeds = JSON.parse(seedSql.slice(start + startToken.length, end));
const matrix = JSON.parse(await readFile(matrixPath, 'utf8'));
if (seeds.length !== 51 || matrix.rows.length !== 51) throw new Error('Expected exact 51-row inventories');
const rowByCode = new Map(matrix.rows.map(row => [row.code, row]));
const seedCodes = seeds.map(seed => seed.evaluatorCode).sort();
const matrixCodes = matrix.rows.map(row => row.code).sort();
if (JSON.stringify(seedCodes) !== JSON.stringify(matrixCodes)) throw new Error('Seed and matrix codes differ');

const promptTemplate = [
  'Роль оценщика:', '{{judgeRole}}', '',
  'Выполни только проверку {{evaluatorCode}}.', '',
  'Определение метрики:', '{{metricDefinition}}', '',
  'Разрешённые входы:', '{{allowedInputs}}', '',
  'Когда оценивать:', '{{applicability}}', '',
  'Процедура оценки:', '{{procedure}}', '',
  'Признаки высокой оценки:', '{{highScoreCriteria}}', '',
  'Признаки низкой оценки:', '{{lowScoreCriteria}}', '',
  'Требования к краткому объяснению:', '{{reasonPolicy}}', '',
  'Требования к доказательствам:', '{{evidencePolicy}}', '',
  'Не учитывать:', '{{exclusions}}', '',
  'Исключения:', '{{exceptions}}', '',
  'Обязательный контекст:', '{{requiredContext}}', '',
  'Якорная шкала:', '{{anchors}}', '',
  'Примеры:', '{{examples}}', '',
  'Верни только JSON с полями score, reason и evidence. Не возвращай business status, verdict, вес, штраф, итог аудита или внутреннюю цепочку рассуждений.',
].join('\n');

const anchors = [
  { value: 0, label: 'Не соответствует', description: 'Текст явно противоречит определению метрики; наблюдаемое несоответствие подтверждено входом или точной опубликованной справочной записью.' },
  { value: 0.25, label: 'Скорее не соответствует', description: 'Преобладают существенные признаки несоответствия, хотя отдельные элементы поддерживают метрику.' },
  { value: 0.5, label: 'Частично соответствует', description: 'Случай пограничный: признаки соответствия и несоответствия сопоставимы либо выполнена только часть критерия.' },
  { value: 0.75, label: 'Скорее соответствует', description: 'Преобладают признаки соответствия; остаётся небольшое наблюдаемое отклонение, не меняющее основную оценку.' },
  { value: 1, label: 'Полностью соответствует', description: 'Все доступные наблюдаемые признаки соответствуют определению метрики, исключениям и точному справочному контексту.' },
];
const renderer = {
  configurationVersion: 'push-evaluator-template-renderer-configuration-v2',
  promptTemplate,
  listItemTemplate: '— {{item}}',
  emptyListText: '— Нет.',
  exampleTemplate: '— {{kind}}\n  Заголовок: "{{title}}"\n  Описание: "{{description}}"{{context}}\n  Ожидаемый score: {{expectedScore}}\n  Краткое объяснение: "{{expectedReason}}"{{evidence}}',
  contextEntryTemplate: '  Контекст примера · {{key}}: "{{value}}"',
  evidenceTemplate: '  Точное доказательство · {{field}}: "{{exactExcerpt}}"',
  missingContextDecisions: {
    noContextRequired: 'Оценить по разрешённым входам.',
    notApplicable: 'Не вызывать модель: NOT_APPLICABLE определяется платформой.',
    review: 'Не подменять отсутствие данных оценкой.',
    reviewFactCheck: 'Не подменять отсутствие подтверждённого факта оценкой.',
    deferred: 'Не вызывать модель до появления авторитетного правила.',
  },
  anchorTemplate: '{{value}} · {{label}} — {{description}}',
};

const renderExample = example => {
  const evidence = example.expectedEvidence.length === 0 ? '' : example.expectedEvidence.map(item => `\n  Точное доказательство · ${item.field}: "${escapeExample(item.exactExcerpt)}"`).join('');
  return `— ${example.kind}\n  Заголовок: "${escapeExample(example.title)}"\n  Описание: "${escapeExample(example.description)}"\n  Ожидаемый score: ${example.expectedScore}\n  Краткое объяснение: "${escapeExample(example.expectedReason)}"${evidence}`;
};
const render = (code, content, runtime) => {
  const rubric = content.numericRubric;
  const values = {
    evaluatorCode: code,
    judgeRole: rubric.judgeRole,
    metricDefinition: rubric.metricDefinition,
    allowedInputs: list(rubric.allowedInputs),
    applicability: list(content.applicability),
    procedure: list(rubric.procedure),
    highScoreCriteria: list(rubric.highScoreCriteria),
    lowScoreCriteria: list(rubric.lowScoreCriteria),
    reasonPolicy: rubric.reasonPolicy,
    evidencePolicy: rubric.evidencePolicy,
    exclusions: list(content.exclusions),
    exceptions: list(content.exceptions),
    requiredContext: list(content.requiredContext),
    anchors: runtime.output.scoreScale.anchors.map(anchor => `${anchor.value} · ${anchor.label} — ${anchor.description}`).join('\n'),
    examples: content.examples.map(renderExample).join('\n'),
  };
  return Object.entries(values).reduce((value, [key, replacement]) => value.replaceAll(`{{${key}}}`, replacement), promptTemplate).trim();
};

const substitute = (template, values) => Object.entries(values).reduce(
  (value, [key, replacement]) => value.replaceAll(`{{${key}}}`, replacement),
  template,
);
const renderConfiguredList = (values, configuration = renderer) => (
  values.length === 0
    ? configuration.emptyListText
    : values.map(value => substitute(
      configuration.listItemTemplate,
      { item: value },
    )).join('\n')
);
const renderConfiguredContext = (context, configuration = renderer) => Object.entries(context ?? {})
  .sort(([left], [right]) => (left < right ? -1 : left > right ? 1 : 0))
  .map(([key, value]) => `\n${substitute(configuration.contextEntryTemplate, {
    key: escapeExample(key),
    value: escapeExample(value),
  })}`)
  .join('');
const renderConfiguredExample = (example, configuration = renderer) => {
  const evidence = example.expectedEvidence.length === 0
    ? ''
    : example.expectedEvidence.map(item => `\n${substitute(configuration.evidenceTemplate, {
      field: item.field,
      exactExcerpt: escapeExample(item.exactExcerpt),
    })}`).join('');
  return substitute(configuration.exampleTemplate, {
    kind: example.kind,
    title: escapeExample(example.title),
    description: escapeExample(example.description),
    context: renderConfiguredContext(example.context, configuration),
    expectedScore: String(example.expectedScore),
    expectedReason: escapeExample(example.expectedReason),
    evidence,
  });
};
const renderBackendEquivalent = (code, content, runtime) => {
  const rubric = content.numericRubric;
  const configuration = content.rendererConfiguration;
  const values = {
    evaluatorCode: code,
    judgeRole: rubric.judgeRole,
    metricDefinition: rubric.metricDefinition,
    allowedInputs: renderConfiguredList(rubric.allowedInputs, configuration),
    applicability: renderConfiguredList(content.applicability, configuration),
    procedure: renderConfiguredList(rubric.procedure, configuration),
    highScoreCriteria: renderConfiguredList(rubric.highScoreCriteria, configuration),
    lowScoreCriteria: renderConfiguredList(rubric.lowScoreCriteria, configuration),
    reasonPolicy: rubric.reasonPolicy,
    evidencePolicy: rubric.evidencePolicy,
    exclusions: renderConfiguredList(content.exclusions, configuration),
    exceptions: renderConfiguredList(content.exceptions, configuration),
    requiredContext: renderConfiguredList(content.requiredContext, configuration),
    anchors: runtime.output.scoreScale.anchors.map(anchor => substitute(
      configuration.anchorTemplate,
      {
        value: String(anchor.value),
        label: escapeExample(anchor.label),
        description: escapeExample(anchor.description),
      },
    )).join('\n'),
    examples: content.examples.map(example => renderConfiguredExample(
      example,
      configuration,
    )).join('\n'),
  };
  return substitute(configuration.promptTemplate, values).trim();
};

const stringContext = context => Object.fromEntries(
  Object.entries(context ?? {}).map(([key, value]) => [
    key,
    Array.isArray(value) ? value.join(', ') : String(value),
  ]),
);
const applicabilityFor = row => {
  if (row.applicability === 'ALWAYS') {
    return ['Для любого сообщения с непустым title или description.'];
  }
  const hasContext = Object.keys(row.requiredContext ?? {}).length > 0;
  return hasContext
    ? ['Проверка применяется, когда платформа передала относящийся к метрике контекст вместе с сообщением.']
    : ['Проверка применяется, когда в title или description присутствует предмет метрики.'];
};
const exceptionsFor = row => {
  if (row.source.exceptionRef.startsWith('NONE')) {
    return ['Дополнительных исключений в утверждённом правиле нет.'];
  }
  if (row.source.exceptionRef.includes('REFERENCE')
    || row.requiredDictionaries.length > 0) {
    return ['Применяйте исключение только при точном подтверждении переданной опубликованной справочной записью; не придумывайте исключения.'];
  }
  if (row.source.exceptionRef.includes('NOT_APPLICABLE')) {
    return ['Неприменимость определяет платформа до вызова модели; не заменяйте её произвольной оценкой.'];
  }
  return ['Учитывайте только исключение, прямо описанное в определении метрики и подтверждённое разрешёнными входами.'];
};
const requiredContextFor = row => row.requiredDictionaries.length > 0
  ? [
    'Если для проверки нужны внешние факты, платформа передаёт точные опубликованные справочные записи вместе с сообщением.',
    'Используйте только переданные записи; отсутствие обязательной записи обрабатывается платформой и не означает score=0.',
  ]
  : ['Для оценки достаточно title и description и явно переданного контекста применимости.'];
const numericWording = value => value
  .replaceAll('evidenceIndex.description.codePointLength', 'точное число Unicode-символов в description')
  .replaceAll('evidenceIndex.title.codePointLength', 'точное число Unicode-символов в title')
  .replaceAll('COMPLIANT', 'score=1')
  .replaceAll('VIOLATION', 'score=0')
  .replaceAll('REVIEW', 'техническое отсутствие оценки')
  .replaceAll('ABSTAIN', 'техническое отсутствие оценки')
  .replaceAll('MINOR_DEVIATION', 'score=0.75')
  .replaceAll('MAJOR_DEVIATION', 'score=0.25');

const binaryBoundaryByCode = {
  TOV_TITLE_LENGTH: {
    title: 'Скидка на кофе сейчас',
    description: 'Действует до воскресенья.',
    reason: 'Заголовок содержит ровно 21 Unicode-символ и остаётся на допустимой стороне границы.',
  },
  TOV_RELATIVE_LENGTH: {
    title: 'Скидка 20%',
    description: 'На кофе до воскресенья.',
    reason: 'Описание длиннее заголовка и выполняет граничное требование метрики.',
  },
  TOV_QUESTION_MARK: {
    title: 'Уже выбрали ужин',
    description: 'Готовые блюда уже в приложении.',
    reason: 'Вопросительная интонация не оформлена запрещённым вопросительным знаком.',
  },
  TOV_AGE_RATING: {
    title: 'Напитки к ужину',
    description: 'Подборка для взрослых уже в приложении.',
    reason: 'Текст описывает аудиторию, но не содержит возрастной маркировки.',
  },
  TOV_RAW_EXTERNAL_LINK: {
    title: 'Подробности внутри',
    description: 'Откройте приложение.',
    reason: 'Есть призыв открыть приложение, но отсутствует внешняя ссылка.',
  },
  TOV_KEYCAP_DIGIT: {
    title: '3 новых десерта',
    description: 'Попробуйте сегодня.',
    reason: 'Обычная цифра не является запрещённым digit/keycap emoji.',
  },
  TOV_EMOJI_SPACING: {
    title: 'Свежий кофе ☕',
    description: 'Уже в приложении.',
    reason: 'Перед единственным эмодзи стоит ровно один пробел.',
  },
  TOV_EMOJI_COUNT: {
    title: 'Свежий кофе ☕',
    description: 'Уже в приложении.',
    reason: 'Во всём сообщении используется ровно один эмодзи.',
  },
  TOV_FLAG_EMOJI: {
    title: 'Кофе недели ☕',
    description: 'Новая подборка в приложении.',
    reason: 'В сообщении есть эмодзи, но это не флаг.',
  },
};

const successors = seeds.map(seed => {
  const row = rowByCode.get(seed.evaluatorCode);
  const baseVersionId = uuid(
    `push-evaluator-template-renderer-v588:${seed.evaluatorCode}:${seed.versionId}`,
  );
  const positiveEvidence = [];
  const negativeEvidence = row.negative.title
    ? [{ field: 'title', exactExcerpt: row.negative.title }]
    : [{ field: 'description', exactExcerpt: row.negative.description }];
  const metricDefinition = `${numericWording(seed.content.objective)} Утверждённая формулировка правила: ${row.source.excerpt}`;
  const exampleContext = {
    'Утверждённое правило': row.source.excerpt,
    ...(row.requiredDictionaries.length > 0 ? {
      'Справочное условие': 'Для примера используется точная опубликованная запись, переданная платформой.',
    } : {}),
  };
  const binary = row.outcomeMapping === 'BINARY_DETERMINISTIC_100_0';
  const scaleAnchors = (binary
    ? anchors.filter(anchor => anchor.value === 0 || anchor.value === 1)
    : anchors
  ).map(anchor => ({
    ...anchor,
    description: anchor.value === 0
      ? `Метрика «${seed.label}»: сообщение явно нарушает правило «${row.source.excerpt}» и соответствует наблюдаемому BAD-примеру.`
      : anchor.value === 1
        ? `Метрика «${seed.label}»: сообщение полностью выполняет правило «${row.source.excerpt}» и соответствует GOOD-примеру.`
        : anchor.value === 0.25
          ? `Метрика «${seed.label}»: существенная часть сообщения противоречит правилу «${row.source.excerpt}», хотя присутствует отдельный корректный признак.`
          : anchor.value === 0.5
            ? `Метрика «${seed.label}»: наблюдаемые признаки выполнения и нарушения правила «${row.source.excerpt}» сопоставимы.`
            : `Метрика «${seed.label}»: правило «${row.source.excerpt}» в основном выполнено, но остаётся одно небольшое наблюдаемое отклонение.`,
  }));
  const boundary = binary
    ? binaryBoundaryByCode[seed.evaluatorCode]
    : {
      title: row.positive.title,
      description: row.negative.description !== row.positive.description
        ? row.negative.description
        : row.positive.description,
      reason: `Сообщение сочетает признаки выполнения и нарушения метрики «${seed.label}»; это пограничный случай шкалы.`,
    };
  if (!boundary) {
    throw new Error(`Binary boundary is missing for ${seed.evaluatorCode}`);
  }
  const numericRubric = {
    rubricVersion: 'push-evaluator-numeric-rubric-v1',
    judgeRole: `Вы — независимый эксперт по метрике «${seed.label}». Оценивайте только эту характеристику push-сообщения.`,
    metricDefinition,
    allowedInputs: [
      'title',
      'description',
      ...(row.requiredDictionaries.length > 0
        ? ['точные опубликованные справочные записи, переданные платформой для этой проверки']
        : []),
    ],
    procedure: [
      'Проверьте применимость и используйте только перечисленные входы и точные опубликованные справочные данные.',
      'Сопоставьте наблюдаемые признаки с определением метрики, исключениями и ближайшим содержательным якорем шкалы.',
      'Выберите только одно разрешённое значение score; технический сбой или отсутствие обязательного контекста не превращайте в ноль.',
      'Дайте короткое проверяемое объяснение без внутренних рассуждений и рекомендаций по улучшению.',
    ],
    highScoreCriteria: [
      row.source.excerpt,
      `Текст соответствует правилу так же явно, как пример GOOD: «${row.positive.title}» / «${row.positive.description}».`,
    ],
    lowScoreCriteria: [
      `Текст нарушает правило так же явно, как пример BAD: «${row.negative.title}» / «${row.negative.description}».`,
      'Низкая оценка допустима только при наблюдаемом доказательстве из разрешённого входа или точной опубликованной справочной записи.',
    ],
    reasonPolicy: 'Одним-двумя короткими предложениями назовите наблюдаемые признаки, определившие score. Не возвращайте совет, business status, verdict, вес или внутреннюю цепочку рассуждений.',
    evidencePolicy: 'Если оценка опирается на конкретный фрагмент, процитируйте его дословно из title или description. Не выдумывайте цитаты; координаты вычисляет и проверяет платформа.',
  };
  const examples = [
    { kind: 'GOOD', title: row.positive.title, description: row.positive.description, context: exampleContext, expectedOutcome: null, expectedReasonCodes: [], expectedEvidence: positiveEvidence, expectedScore: 1, expectedReason: `Сообщение соответствует метрике «${seed.label}» и утверждённому правилу.` },
    { kind: 'BAD', title: row.negative.title, description: row.negative.description, context: exampleContext, expectedOutcome: null, expectedReasonCodes: [], expectedEvidence: negativeEvidence, expectedScore: 0, expectedReason: `Наблюдаемый фрагмент противоречит метрике «${seed.label}» и утверждённому правилу.` },
    { kind: 'BOUNDARY', title: boundary.title, description: boundary.description, context: exampleContext, expectedOutcome: null, expectedReasonCodes: [], expectedEvidence: [], expectedScore: binary ? 1 : 0.5, expectedReason: boundary.reason },
  ];
  const content = {
    contentVersion: 'push-evaluator-template-content-v3',
    objective: numericWording(seed.content.objective),
    applicability: applicabilityFor(row),
    violationCriteria: [], compliantCriteria: [],
    exclusions: [
      'Не оценивайте другие характеристики сообщения и не используйте внешние знания.',
      'Не возвращайте итоговый вердикт аудита, вес, штраф или рекомендацию по улучшению.',
    ],
    exceptions: exceptionsFor(row),
    requiredContext: requiredContextFor(row),
    missingContextOutcome: seed.content.missingContextOutcome,
    examples, rendererConfiguration: renderer, numericRubric,
  };
  const runtime = {
    ...seed.runtimeConfiguration,
    configurationVersion: 'push-configurable-evaluator-runtime-v2',
    output: {
      schemaVersion: 'configurable-evaluator-score-v2',
      allowedOutcomes: [], evidenceRequired: true,
      scoreScale: { scaleVersion: 'push-evaluator-score-scale-v1', direction: 'HIGHER_IS_BETTER', allowedValues: scaleAnchors.map(anchor => anchor.value), anchors: scaleAnchors },
    },
    failureAction: 'MARK_FAILED',
  };
  const compiledPrompt = render(seed.evaluatorCode, content, runtime);
  const versionId = uuid(`pcqg-e11-v596:${seed.evaluatorCode}:${baseVersionId}`);
  return {
    evaluatorCode: seed.evaluatorCode,
    baseVersionId,
    versionId,
    content,
    compiledPrompt,
    contentDigest: sha(stable(content)),
    promptDigest: sha(compiledPrompt),
    modelConfiguration: seed.modelConfiguration,
    runtimeConfiguration: runtime,
    lintIssues: [],
    versionIdempotencyKeyHash: sha(`pcqg-e11-v596:idempotency:${versionId}`),
    versionRequestFingerprint: sha(`pcqg-e11-v596:request:${seed.evaluatorCode}:${baseVersionId}:${versionId}`),
  };
});

const corrections = successors.map(successor => {
  const compiledPrompt = renderBackendEquivalent(
    successor.evaluatorCode,
    successor.content,
    successor.runtimeConfiguration,
  );
  const versionId = uuid(
    `pcqg-e11-v597-renderer-parity:${successor.evaluatorCode}:${successor.versionId}`,
  );
  return {
    evaluatorCode: successor.evaluatorCode,
    baseVersionId: successor.versionId,
    versionId,
    content: successor.content,
    compiledPrompt,
    contentDigest: successor.contentDigest,
    promptDigest: sha(compiledPrompt),
    modelConfiguration: successor.modelConfiguration,
    runtimeConfiguration: successor.runtimeConfiguration,
    lintIssues: [],
    versionIdempotencyKeyHash: sha(`pcqg-e11-v597:idempotency:${versionId}`),
    versionRequestFingerprint: sha(
      `pcqg-e11-v597:request:${successor.evaluatorCode}:${successor.versionId}:${versionId}`,
    ),
  };
});

const digestCorrections = corrections.map(correction => {
  const versionId = uuid(
    `pcqg-e11-v598-artifact-digest:${correction.evaluatorCode}:${correction.versionId}`,
  );
  return {
    ...correction,
    baseVersionId: correction.versionId,
    versionId,
    promptDigest: artifactPromptDigest(correction.compiledPrompt),
    versionIdempotencyKeyHash: sha(`pcqg-e11-v598:idempotency:${versionId}`),
    versionRequestFingerprint: sha(
      `pcqg-e11-v598:request:${correction.evaluatorCode}:${correction.versionId}:${versionId}`,
    ),
  };
});

const compactPromptTemplate = [
  '{{judgeRole}}',
  '{{evaluatorCode}} · {{metricDefinition}}',
  'Вход: {{allowedInputs}}',
  'Когда: {{applicability}}',
  'Как оценить: {{procedure}}',
  'Высоко: {{highScoreCriteria}}',
  'Низко: {{lowScoreCriteria}}',
  'Reason: {{reasonPolicy}}',
  'Evidence: {{evidencePolicy}}',
  'Не учитывать: {{exclusions}}',
  'Исключение: {{exceptions}}',
  'Контекст: {{requiredContext}}',
  'Шкала: {{anchors}}',
  'Примеры: {{examples}}',
  'Ответ — только JSON {"score": число, "reason": строка, "evidence": массив}. Без статуса, verdict, веса, штрафа и внутренних рассуждений.',
].join('\n');
const compactRenderer = {
  ...renderer,
  promptTemplate: compactPromptTemplate,
  listItemTemplate: '• {{item}}',
  exampleTemplate: '{{kind}} | t="{{title}}" | d="{{description}}"{{context}} | s={{expectedScore}} | r="{{expectedReason}}"{{evidence}}',
  contextEntryTemplate: ' | c.{{key}}="{{value}}"',
  evidenceTemplate: ' | e.{{field}}="{{exactExcerpt}}"',
  anchorTemplate: '{{value}}={{label}}: {{description}}',
};
const boundedText = (value, maximum) => {
  const normalized = String(value ?? '').replace(/\s+/g, ' ').trim();
  if (normalized.length <= maximum) return normalized;
  const prefix = normalized.slice(0, maximum - 1);
  const boundary = prefix.lastIndexOf(' ');
  return `${prefix.slice(0, boundary > maximum / 2 ? boundary : prefix.length).trim()}…`;
};
const compactList = (values, maximumItems, maximumCharacters) => (
  values.slice(0, maximumItems).map(value => boundedText(value, maximumCharacters))
);
const compactAnchorDescription = value => ({
  0: 'Явное несоответствие.',
  0.25: 'Преобладает несоответствие.',
  0.5: 'Смешанные признаки.',
  0.75: 'Преобладает соответствие.',
  1: 'Полное соответствие.',
}[String(value)]);
const compactNumericVersion = correction => {
  const content = JSON.parse(JSON.stringify(correction.content));
  const runtime = JSON.parse(JSON.stringify(correction.runtimeConfiguration));
  content.objective = boundedText(content.objective, 300);
  content.applicability = compactList(content.applicability, 1, 140);
  content.exclusions = [
    'Не оценивай другие характеристики, не используй внешние знания и не назначай итог аудита.',
  ];
  content.exceptions = compactList(content.exceptions, 1, 160);
  content.requiredContext = compactList(content.requiredContext, 1, 170);
  content.rendererConfiguration = compactRenderer;
  content.numericRubric.judgeRole = boundedText(
    content.numericRubric.judgeRole,
    100,
  );
  content.numericRubric.metricDefinition = boundedText(
    content.numericRubric.metricDefinition,
    300,
  );
  content.numericRubric.allowedInputs = compactList(
    content.numericRubric.allowedInputs,
    3,
    80,
  );
  content.numericRubric.procedure = compactList(
    content.numericRubric.procedure,
    2,
    160,
  );
  content.numericRubric.highScoreCriteria = compactList(
    content.numericRubric.highScoreCriteria,
    2,
    160,
  );
  content.numericRubric.lowScoreCriteria = compactList(
    content.numericRubric.lowScoreCriteria,
    2,
    160,
  );
  content.numericRubric.reasonPolicy =
    'Кратко назови наблюдаемый признак score.';
  content.numericRubric.evidencePolicy =
    'Цитируй только точный фрагмент title/description.';
  content.examples = content.examples.map(example => ({
    ...example,
    title: boundedText(example.title, 100),
    description: boundedText(example.description, 160),
    context: Object.fromEntries(Object.entries(example.context ?? {})
      .slice(0, 2)
      .map(([key, value]) => [
        boundedText(key, 80),
        boundedText(value, 100),
      ])),
    expectedEvidence: example.expectedEvidence.slice(0, 1).map(value => ({
      ...value,
      exactExcerpt: boundedText(value.exactExcerpt, 120),
    })),
    expectedReason: example.kind === 'GOOD'
      ? 'Признаки соответствуют метрике.'
      : example.kind === 'BAD'
        ? 'Фрагмент противоречит метрике.'
        : 'Пограничный случай соответствует якорю.',
  }));
  runtime.output.scoreScale.anchors = runtime.output.scoreScale.anchors.map(
    anchor => ({
      ...anchor,
      description: compactAnchorDescription(anchor.value),
    }),
  );
  const compiledPrompt = renderBackendEquivalent(
    correction.evaluatorCode,
    content,
    runtime,
  );
  const versionId = uuid(
    `pcqg-e11-v599-lint-clean:${correction.evaluatorCode}:${correction.versionId}`,
  );
  return {
    ...correction,
    baseVersionId: correction.versionId,
    versionId,
    content,
    compiledPrompt,
    contentDigest: sha(stable(content)),
    promptDigest: artifactPromptDigest(compiledPrompt),
    runtimeConfiguration: runtime,
    versionIdempotencyKeyHash: sha(`pcqg-e11-v599:idempotency:${versionId}`),
    versionRequestFingerprint: sha(
      `pcqg-e11-v599:request:${correction.evaluatorCode}:${correction.versionId}:${versionId}`,
    ),
  };
};
const compactCorrections = digestCorrections.map(compactNumericVersion);

const payload = JSON.stringify(successors, null, 2);
const correctionPayload = JSON.stringify(corrections, null, 2);
const digestCorrectionPayload = JSON.stringify(digestCorrections, null, 2);
const compactCorrectionPayload = JSON.stringify(compactCorrections, null, 2);
const evidenceMatrix = {
  schemaVersion: 'pcqg-e11-prompt-migration-matrix-v1',
  migration: 'V599',
  sourceInventory: '.codex-tmp/push-quality-clean-e2e-2026-08-09/tov-51-case-matrix.json',
  bootstrapEvaluatorCount: successors.length,
  projectOverrideInventoryStatus: 'PENDING_RUNTIME_RECONCILIATION',
  rows: successors.map(successor => {
    const seed = seeds.find(value => value.evaluatorCode === successor.evaluatorCode);
    const row = rowByCode.get(successor.evaluatorCode);
    const correction = corrections.find(
      value => value.evaluatorCode === successor.evaluatorCode,
    );
    const digestCorrection = digestCorrections.find(
      value => value.evaluatorCode === successor.evaluatorCode,
    );
    const compactCorrection = compactCorrections.find(
      value => value.evaluatorCode === successor.evaluatorCode,
    );
    return {
      evaluatorCode: successor.evaluatorCode,
      oldTemplateVersionId: successor.baseVersionId,
      oldPromptDigest: seed.promptDigest,
      intermediateTemplateVersionId: successor.versionId,
      intermediatePromptDigest: successor.promptDigest,
      rendererParityTemplateVersionId: correction.versionId,
      rendererParityPromptDigest: correction.promptDigest,
      artifactDigestTemplateVersionId: digestCorrection.versionId,
      artifactDigestPromptDigest: digestCorrection.promptDigest,
      newTemplateVersionId: compactCorrection.versionId,
      newPromptDigest: compactCorrection.promptDigest,
      contentDigest: compactCorrection.contentDigest,
      rubricDigest: sha(stable(successor.content.numericRubric)),
      examplesDigest: sha(stable(successor.content.examples)),
      scoreScaleVersion: successor.runtimeConfiguration.output.scoreScale.scaleVersion,
      scoreScaleDigest: sha(stable(compactCorrection.runtimeConfiguration.output.scoreScale)),
      schemaVersion: successor.runtimeConfiguration.output.schemaVersion,
      runtimeVersion: successor.runtimeConfiguration.configurationVersion,
      outputMapping: row.outcomeMapping,
      structuralContractStatus: 'PASS',
      individualReviewStatus: 'PENDING',
      goldenStatus: 'PENDING',
      shadowStatus: 'PENDING',
      calibrationStatus: 'PENDING',
      dependentProfilePublications: [],
      cutoverStatus: 'PENDING_RUNTIME_RECONCILIATION',
    };
  }),
};
const evidenceJson = `${JSON.stringify(evidenceMatrix, null, 2)}\n`;
const calibrationCases = {
  schemaVersion: 'pcqg-e11-numeric-calibration-cases-v1',
  sourceMigration: 'V599',
  evaluatorCount: compactCorrections.length,
  caseCount: compactCorrections.reduce(
    (total, correction) => total + correction.content.examples.length,
    0,
  ),
  rows: compactCorrections.map((correction, index) => {
    const row = rowByCode.get(correction.evaluatorCode);
    return {
      index: index + 1,
      evaluatorCode: correction.evaluatorCode,
      code: correction.evaluatorCode,
      templateVersionId: correction.versionId,
      promptDigest: correction.promptDigest,
      runtimeVersion: correction.runtimeConfiguration.configurationVersion,
      schemaVersion: correction.runtimeConfiguration.output.schemaVersion,
      scoreScaleVersion:
        correction.runtimeConfiguration.output.scoreScale.scaleVersion,
      allowedScores:
        correction.runtimeConfiguration.output.scoreScale.allowedValues,
      outcomeMapping: row.outcomeMapping,
      source: row.source,
      requiredReferenceVersionFields: row.requiredReferenceVersionFields,
      requiredDictionaries: row.requiredDictionaries,
      requiredContext: row.requiredContext,
      disposition: row.disposition,
      positive: row.positive,
      negative: row.negative,
      cases: correction.content.examples.map((example, caseIndex) => ({
        ordinal: caseIndex + 1,
        scenario: example.kind,
        title: example.title,
        description: example.description,
        expectedScore: example.expectedScore,
        expectedReason: example.expectedReason,
        expectedEvidence: example.expectedEvidence,
      })),
    };
  }),
};
const calibrationCasesJson = `${JSON.stringify(calibrationCases, null, 2)}\n`;
const evidenceMarkdown = [
  '# PCQG-E11 · Матрица миграции числовых prompt-версий',
  '',
  '> Статус: `IN_PROGRESS`',
  '> Источник истины с полными UUID/digest: `48c-numeric-evaluator-prompt-migration-matrix.json`.',
  '',
  `Bootstrap successors: **${successors.length}/${successors.length}**. Structural contract: **PASS**.`,
  '',
  'Individual review, golden, shadow, calibration и runtime profile cutover намеренно остаются `PENDING` до реальных model runs.',
  '',
  '| Проверка | Предыдущая template version | Numeric successor | Шкала | Contract | Review | Calibration | Cutover |',
  '|---|---|---|---|---|---|---|---|',
  ...evidenceMatrix.rows.map(row => `| ${row.evaluatorCode} | ${row.oldTemplateVersionId} | ${row.newTemplateVersionId} | ${row.scoreScaleVersion} | ${row.structuralContractStatus} | ${row.individualReviewStatus} | ${row.calibrationStatus} | ${row.cutoverStatus} |`),
  '',
].join('\n');
const migration = `-- PCQG-E11: append-only numeric rubric successors for every bootstrap LLM evaluator.\n-- Historical categorical versions remain immutable and readable.\n\nCREATE EXTENSION IF NOT EXISTS pgcrypto;\n\nCREATE TEMP TABLE push_evaluator_numeric_template_v596(payload JSONB NOT NULL) ON COMMIT DROP;\nINSERT INTO push_evaluator_numeric_template_v596(payload) VALUES (\n+$pcqg_e11_v596$\n${payload}\n$pcqg_e11_v596$::jsonb\n);\n\nINSERT INTO push_evaluator_template_versions (\n    id, evaluator_code, version_number, base_version_id, content_version,\n    content_json, compiled_prompt, content_digest, prompt_digest,\n    model_configuration_json, runtime_configuration_json, lint_issues_json,\n    idempotency_key_hash, request_fingerprint, created_by, created_at\n)\nSELECT\n    (item->>'versionId')::uuid, item->>'evaluatorCode',\n    base.version_number + 1, (item->>'baseVersionId')::uuid,\n    item->'content'->>'contentVersion', item->'content', item->>'compiledPrompt',\n    item->>'contentDigest', item->>'promptDigest', item->'modelConfiguration',\n    item->'runtimeConfiguration', item->'lintIssues',\n    item->>'versionIdempotencyKeyHash', item->>'versionRequestFingerprint',\n    'pcqg-e11-template-migration-v596', statement_timestamp()\nFROM push_evaluator_numeric_template_v596 seed\nCROSS JOIN LATERAL jsonb_array_elements(seed.payload) item\nJOIN push_evaluator_template_versions base\n  ON base.id=(item->>'baseVersionId')::uuid AND base.evaluator_code=item->>'evaluatorCode';\n\nUPDATE push_evaluator_template_definitions definition\nSET current_version_id=(item->>'versionId')::uuid,\n    production_version_id=(item->>'versionId')::uuid,\n    definition_revision=definition_revision+1,\n    updated_by='pcqg-e11-template-migration-v596',\n    updated_at=statement_timestamp()\nFROM push_evaluator_numeric_template_v596 seed\nCROSS JOIN LATERAL jsonb_array_elements(seed.payload) item\nWHERE definition.evaluator_code=item->>'evaluatorCode'\n  AND definition.current_version_id=(item->>'baseVersionId')::uuid\n  AND definition.production_version_id=(item->>'baseVersionId')::uuid;\n\nALTER TABLE push_evaluator_template_versions DROP CONSTRAINT IF EXISTS chk_push_evaluator_template_renderer_configuration;\nALTER TABLE push_evaluator_template_versions ADD CONSTRAINT chk_push_evaluator_template_renderer_configuration CHECK (\n  content_version NOT IN ('push-evaluator-template-content-v2','push-evaluator-template-content-v3')\n  OR (jsonb_typeof(content_json->'rendererConfiguration')='object'\n      AND content_json->'rendererConfiguration'->>'configurationVersion'=CASE content_version\n          WHEN 'push-evaluator-template-content-v2' THEN 'push-evaluator-template-renderer-configuration-v1'\n          ELSE 'push-evaluator-template-renderer-configuration-v2' END)\n);\n\nDO $verify_pcqg_e11_v596$\nDECLARE expected_count integer;\nBEGIN\n  SELECT jsonb_array_length(payload) INTO expected_count FROM push_evaluator_numeric_template_v596;\n  IF expected_count <> 51 OR EXISTS (\n    SELECT 1 FROM push_evaluator_numeric_template_v596 seed\n    CROSS JOIN LATERAL jsonb_array_elements(seed.payload) item\n    LEFT JOIN push_evaluator_template_versions version\n      ON version.id=(item->>'versionId')::uuid AND version.evaluator_code=item->>'evaluatorCode'\n    LEFT JOIN push_evaluator_template_definitions definition\n      ON definition.evaluator_code=item->>'evaluatorCode'\n    WHERE version.id IS NULL OR version.content_version<>'push-evaluator-template-content-v3'\n       OR version.runtime_configuration_json->>'configurationVersion'<>'push-configurable-evaluator-runtime-v2'\n       OR version.runtime_configuration_json->'output'->>'schemaVersion'<>'configurable-evaluator-score-v2'\n       OR definition.current_version_id<>version.id OR definition.production_version_id<>version.id\n  ) THEN\n    RAISE EXCEPTION 'PCQG-E11 numeric evaluator template migration failed' USING ERRCODE='23514';\n  END IF;\nEND\n$verify_pcqg_e11_v596$;\n\nCOMMENT ON COLUMN push_evaluator_template_versions.content_json IS\n  'Immutable evaluator guidance; v3 owns visible numeric judge rubric, scale-aware examples, and renderer configuration.';\n`;

const correctionMigration = `-- PCQG-E11: forward-only correction of numeric template renderer parity.
-- V596 remains immutable; this migration creates another immutable successor.

CREATE TEMP TABLE push_evaluator_numeric_template_v597(payload JSONB NOT NULL) ON COMMIT DROP;
INSERT INTO push_evaluator_numeric_template_v597(payload) VALUES (
$pcqg_e11_v597$
${correctionPayload}
$pcqg_e11_v597$::jsonb
);

INSERT INTO push_evaluator_template_versions (
    id, evaluator_code, version_number, base_version_id, content_version,
    content_json, compiled_prompt, content_digest, prompt_digest,
    model_configuration_json, runtime_configuration_json, lint_issues_json,
    idempotency_key_hash, request_fingerprint, created_by, created_at
)
SELECT
    (item->>'versionId')::uuid, item->>'evaluatorCode',
    next_version.version_number, (item->>'baseVersionId')::uuid,
    item->'content'->>'contentVersion', item->'content', item->>'compiledPrompt',
    item->>'contentDigest', item->>'promptDigest', item->'modelConfiguration',
    item->'runtimeConfiguration', item->'lintIssues',
    item->>'versionIdempotencyKeyHash', item->>'versionRequestFingerprint',
    'pcqg-e11-template-renderer-parity-v597', statement_timestamp()
FROM push_evaluator_numeric_template_v597 seed
CROSS JOIN LATERAL jsonb_array_elements(seed.payload) item
JOIN push_evaluator_template_versions base
  ON base.id=(item->>'baseVersionId')::uuid
 AND base.evaluator_code=item->>'evaluatorCode'
JOIN push_evaluator_template_definitions definition
  ON definition.evaluator_code=item->>'evaluatorCode'
 AND definition.current_version_id=base.id
 AND definition.production_version_id=base.id
CROSS JOIN LATERAL (
  SELECT COALESCE(MAX(existing.version_number), 0) + 1 AS version_number
  FROM push_evaluator_template_versions existing
  WHERE existing.evaluator_code=item->>'evaluatorCode'
) next_version
WHERE NOT EXISTS (
  SELECT 1 FROM push_evaluator_template_versions existing
  WHERE existing.id=(item->>'versionId')::uuid
);

UPDATE push_evaluator_template_definitions definition
SET current_version_id=(item->>'versionId')::uuid,
    production_version_id=(item->>'versionId')::uuid,
    definition_revision=definition_revision+1,
    updated_by='pcqg-e11-template-renderer-parity-v597',
    updated_at=statement_timestamp()
FROM push_evaluator_numeric_template_v597 seed
CROSS JOIN LATERAL jsonb_array_elements(seed.payload) item
WHERE definition.evaluator_code=item->>'evaluatorCode'
  AND definition.current_version_id=(item->>'baseVersionId')::uuid
  AND definition.production_version_id=(item->>'baseVersionId')::uuid;

DO $verify_pcqg_e11_v597$
DECLARE expected_count integer;
BEGIN
  SELECT jsonb_array_length(payload) INTO expected_count
  FROM push_evaluator_numeric_template_v597;
  IF expected_count <> 51 OR EXISTS (
    SELECT 1
    FROM push_evaluator_numeric_template_v597 seed
    CROSS JOIN LATERAL jsonb_array_elements(seed.payload) item
    LEFT JOIN push_evaluator_template_versions version
      ON version.id=(item->>'versionId')::uuid
     AND version.evaluator_code=item->>'evaluatorCode'
    LEFT JOIN push_evaluator_template_definitions definition
      ON definition.evaluator_code=item->>'evaluatorCode'
    WHERE definition.evaluator_code IS NULL
       OR (version.id IS NOT NULL AND (
            version.compiled_prompt<>item->>'compiledPrompt'
         OR version.prompt_digest<>item->>'promptDigest'
         OR version.runtime_configuration_json->'output'->>'schemaVersion'
              <>'configurable-evaluator-score-v2'
         OR definition.current_version_id<>version.id
         OR definition.production_version_id<>version.id
       ))
       OR (version.id IS NULL
           AND definition.current_version_id=(item->>'baseVersionId')::uuid
           AND definition.production_version_id=(item->>'baseVersionId')::uuid)
  ) THEN
    RAISE EXCEPTION 'PCQG-E11 numeric renderer parity correction failed'
      USING ERRCODE='23514';
  END IF;
END
$verify_pcqg_e11_v597$;
`;

const digestCorrectionMigration = `-- PCQG-E11: forward-only correction of numeric template artifact digests.
-- Prompt digests cover the exact PQEV1 artifact consumed by the runtime compiler.

CREATE TEMP TABLE push_evaluator_numeric_template_v598(payload JSONB NOT NULL) ON COMMIT DROP;
INSERT INTO push_evaluator_numeric_template_v598(payload) VALUES (
$pcqg_e11_v598$
${digestCorrectionPayload}
$pcqg_e11_v598$::jsonb
);

INSERT INTO push_evaluator_template_versions (
    id, evaluator_code, version_number, base_version_id, content_version,
    content_json, compiled_prompt, content_digest, prompt_digest,
    model_configuration_json, runtime_configuration_json, lint_issues_json,
    idempotency_key_hash, request_fingerprint, created_by, created_at
)
SELECT
    (item->>'versionId')::uuid, item->>'evaluatorCode',
    next_version.version_number, (item->>'baseVersionId')::uuid,
    item->'content'->>'contentVersion', item->'content', item->>'compiledPrompt',
    item->>'contentDigest', item->>'promptDigest', item->'modelConfiguration',
    item->'runtimeConfiguration', item->'lintIssues',
    item->>'versionIdempotencyKeyHash', item->>'versionRequestFingerprint',
    'pcqg-e11-template-artifact-digest-v598', statement_timestamp()
FROM push_evaluator_numeric_template_v598 seed
CROSS JOIN LATERAL jsonb_array_elements(seed.payload) item
JOIN push_evaluator_template_versions base
  ON base.id=(item->>'baseVersionId')::uuid
 AND base.evaluator_code=item->>'evaluatorCode'
JOIN push_evaluator_template_definitions definition
  ON definition.evaluator_code=item->>'evaluatorCode'
 AND definition.current_version_id=base.id
 AND definition.production_version_id=base.id
CROSS JOIN LATERAL (
  SELECT COALESCE(MAX(existing.version_number), 0) + 1 AS version_number
  FROM push_evaluator_template_versions existing
  WHERE existing.evaluator_code=item->>'evaluatorCode'
) next_version
WHERE NOT EXISTS (
  SELECT 1 FROM push_evaluator_template_versions existing
  WHERE existing.id=(item->>'versionId')::uuid
);

UPDATE push_evaluator_template_definitions definition
SET current_version_id=(item->>'versionId')::uuid,
    production_version_id=(item->>'versionId')::uuid,
    definition_revision=definition_revision+1,
    updated_by='pcqg-e11-template-artifact-digest-v598',
    updated_at=statement_timestamp()
FROM push_evaluator_numeric_template_v598 seed
CROSS JOIN LATERAL jsonb_array_elements(seed.payload) item
WHERE definition.evaluator_code=item->>'evaluatorCode'
  AND definition.current_version_id=(item->>'baseVersionId')::uuid
  AND definition.production_version_id=(item->>'baseVersionId')::uuid;

DO $verify_pcqg_e11_v598$
DECLARE expected_count integer;
BEGIN
  SELECT jsonb_array_length(payload) INTO expected_count
  FROM push_evaluator_numeric_template_v598;
  IF expected_count <> 51 OR EXISTS (
    SELECT 1
    FROM push_evaluator_numeric_template_v598 seed
    CROSS JOIN LATERAL jsonb_array_elements(seed.payload) item
    LEFT JOIN push_evaluator_template_versions version
      ON version.id=(item->>'versionId')::uuid
     AND version.evaluator_code=item->>'evaluatorCode'
    LEFT JOIN push_evaluator_template_definitions definition
      ON definition.evaluator_code=item->>'evaluatorCode'
    WHERE definition.evaluator_code IS NULL
       OR (version.id IS NOT NULL AND (
            version.compiled_prompt<>item->>'compiledPrompt'
         OR version.prompt_digest<>item->>'promptDigest'
         OR version.prompt_digest<>encode(digest(
              convert_to('PQEV1','UTF8')
              || decode(lpad(to_hex(octet_length(
                   convert_to(version.compiled_prompt,'UTF8')
                 )),8,'0'),'hex')
              || convert_to(version.compiled_prompt,'UTF8'),
              'sha256'
            ),'hex')
         OR version.runtime_configuration_json->'output'->>'schemaVersion'
              <>'configurable-evaluator-score-v2'
         OR definition.current_version_id<>version.id
         OR definition.production_version_id<>version.id
       ))
       OR (version.id IS NULL
           AND definition.current_version_id=(item->>'baseVersionId')::uuid
           AND definition.production_version_id=(item->>'baseVersionId')::uuid)
  ) THEN
    RAISE EXCEPTION 'PCQG-E11 numeric template artifact digest correction failed'
      USING ERRCODE='23514';
  END IF;
END
$verify_pcqg_e11_v598$;
`;

const compactCorrectionMigration = digestCorrectionMigration
  .replace(
    '-- PCQG-E11: forward-only correction of numeric template artifact digests.\n-- Prompt digests cover the exact PQEV1 artifact consumed by the runtime compiler.',
    '-- PCQG-E11: compact, lint-clean numeric prompts for every bootstrap evaluator.\n-- V598 remains immutable; every successor keeps exact renderer and PQEV1 digest parity.',
  )
  .replace(digestCorrectionPayload, compactCorrectionPayload)
  .replaceAll('v598', 'v599')
  .replaceAll('V598', 'V599')
  .replaceAll(
    'pcqg-e11-template-artifact-digest-v599',
    'pcqg-e11-template-lint-clean-v599',
  )
  .replace(
    "         OR version.runtime_configuration_json->'output'->>'schemaVersion'",
    "         OR char_length(version.compiled_prompt)>4000\n"
      + "         OR version.runtime_configuration_json->'output'->>'schemaVersion'",
  )
  .replace(
    'numeric template artifact digest correction failed',
    'numeric template lint-clean migration failed',
  );

const normalizedMigration = migration
  .replace(
    '\n+$pcqg_e11_v596$',
    '\n$pcqg_e11_v596$',
  )
  .replace(
    '    base.version_number + 1, (item->>\'baseVersionId\')::uuid,',
    '    next_version.version_number, (item->>\'baseVersionId\')::uuid,',
  )
  .replace(
    `JOIN push_evaluator_template_versions base
  ON base.id=(item->>'baseVersionId')::uuid AND base.evaluator_code=item->>'evaluatorCode';`,
    `JOIN push_evaluator_template_versions base
  ON base.id=(item->>'baseVersionId')::uuid AND base.evaluator_code=item->>'evaluatorCode'
JOIN push_evaluator_template_definitions definition
  ON definition.evaluator_code=item->>'evaluatorCode'
 AND definition.current_version_id=base.id
 AND definition.production_version_id=base.id
CROSS JOIN LATERAL (
  SELECT COALESCE(MAX(existing.version_number), 0) + 1 AS version_number
  FROM push_evaluator_template_versions existing
  WHERE existing.evaluator_code=item->>'evaluatorCode'
) next_version
WHERE NOT EXISTS (
  SELECT 1 FROM push_evaluator_template_versions existing
  WHERE existing.id=(item->>'versionId')::uuid
);`,
  )
  .replace(
    `    WHERE version.id IS NULL OR version.content_version<>'push-evaluator-template-content-v3'
       OR version.runtime_configuration_json->>'configurationVersion'<>'push-configurable-evaluator-runtime-v2'
       OR version.runtime_configuration_json->'output'->>'schemaVersion'<>'configurable-evaluator-score-v2'
       OR definition.current_version_id<>version.id OR definition.production_version_id<>version.id`,
    `    WHERE definition.evaluator_code IS NULL
       OR (version.id IS NOT NULL AND (
            version.content_version<>'push-evaluator-template-content-v3'
         OR version.runtime_configuration_json->>'configurationVersion'<>'push-configurable-evaluator-runtime-v2'
         OR version.runtime_configuration_json->'output'->>'schemaVersion'<>'configurable-evaluator-score-v2'
         OR definition.current_version_id<>version.id
         OR definition.production_version_id<>version.id
       ))
       OR (version.id IS NULL
           AND definition.current_version_id=(item->>'baseVersionId')::uuid
           AND definition.production_version_id=(item->>'baseVersionId')::uuid)`,
  );

if (process.argv.includes('--check')) {
  const current = await readFile(outputPath, 'utf8').catch(() => '');
  if (current !== normalizedMigration) throw new Error('V596 numeric template migration is stale; regenerate it');
  const currentCorrection = await readFile(correctionPath, 'utf8').catch(() => '');
  if (currentCorrection !== correctionMigration) {
    throw new Error('V597 numeric renderer parity migration is stale; regenerate it');
  }
  const currentDigestCorrection = await readFile(
    digestCorrectionPath,
    'utf8',
  ).catch(() => '');
  if (currentDigestCorrection !== digestCorrectionMigration) {
    throw new Error('V598 numeric artifact digest migration is stale; regenerate it');
  }
  const currentCompactCorrection = await readFile(
    compactCorrectionPath,
    'utf8',
  ).catch(() => '');
  if (currentCompactCorrection !== compactCorrectionMigration) {
    throw new Error('V599 lint-clean numeric template migration is stale; regenerate it');
  }
  const currentEvidence = await readFile(evidenceMatrixPath, 'utf8').catch(() => '');
  const currentSummary = await readFile(evidenceSummaryPath, 'utf8').catch(() => '');
  const currentCalibrationCases = await readFile(
    calibrationCasesPath,
    'utf8',
  ).catch(() => '');
  if (currentEvidence !== evidenceJson
      || currentSummary !== evidenceMarkdown
      || currentCalibrationCases !== calibrationCasesJson) {
    throw new Error('PCQG-E11 prompt migration evidence is stale; regenerate it');
  }
  process.stdout.write(`Verified ${successors.length} individually versioned numeric evaluator templates.\n`);
} else {
  await writeFile(outputPath, normalizedMigration, 'utf8');
  await writeFile(correctionPath, correctionMigration, 'utf8');
  await writeFile(
    digestCorrectionPath,
    digestCorrectionMigration,
    'utf8',
  );
  await writeFile(
    compactCorrectionPath,
    compactCorrectionMigration,
    'utf8',
  );
  await writeFile(evidenceMatrixPath, evidenceJson, 'utf8');
  await writeFile(evidenceSummaryPath, evidenceMarkdown, 'utf8');
  await writeFile(calibrationCasesPath, calibrationCasesJson, 'utf8');
  process.stdout.write(`Generated ${outputPath} with ${successors.length} numeric evaluator successors.\n`);
}
