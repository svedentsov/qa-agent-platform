export type PushDatasetSubjectFieldKind = 'TEXT' | 'TEXTAREA';

export type PushDatasetSchemaReference = {
  schemaId: string;
  version: number;
  fingerprint: string;
};

export type PushDatasetSubjectInputField = {
  key: string;
  kind: PushDatasetSubjectFieldKind;
  required: boolean;
  maxLength: number;
};

export type PushDatasetSubjectSchema = {
  subjectType: string;
  adapterVersion: number;
  inputSchema: PushDatasetSchemaReference;
  expectedOutputSchema: PushDatasetSchemaReference;
  oracleSchema: PushDatasetSchemaReference;
  metricSet: PushDatasetSchemaReference;
  inputFields: PushDatasetSubjectInputField[];
};

export type PushDatasetSubjectFieldDefinition = PushDatasetSubjectInputField & {
  label: string;
  hint?: string;
  placeholder?: string;
};

export type PushDatasetSubjectAdapter = {
  schema: PushDatasetSubjectSchema;
  inputFields: readonly PushDatasetSubjectFieldDefinition[];
};

export const PUSH_MESSAGE_EVALUATOR_SUBJECT_TYPE = 'PUSH_MESSAGE_EVALUATOR';
export const PUSH_MESSAGE_EVALUATOR_ADAPTER_VERSION = 1;

const reference = (
  schemaId: string,
  fingerprint: string,
): PushDatasetSchemaReference => ({ schemaId, version: 1, fingerprint });

export const pushMessageEvaluatorSubjectSchema = (): PushDatasetSubjectSchema => ({
  subjectType: PUSH_MESSAGE_EVALUATOR_SUBJECT_TYPE,
  adapterVersion: PUSH_MESSAGE_EVALUATOR_ADAPTER_VERSION,
  inputSchema: reference(
    'push-dataset-input-v1',
    '6cfa8bf79ada51cd1548924fddc5b695c41271c7b4d333f60ede915037732c40',
  ),
  expectedOutputSchema: reference(
    'push-message-expected-output',
    '82e741a0e1163dc5b744018c24e787e8f97caeddfe355073a9b5b23f957fc571',
  ),
  oracleSchema: reference(
    'push-dataset-oracle-v1',
    'f314743e797763e0888cdde2552f70d4e06379d2563a4fc375a988d0d70e4ecb',
  ),
  metricSet: reference(
    'push-message-metrics',
    '3f8cb4f77362b8a9b063e0795049342d534b43cdb70fc3f7d4519087bbde3c30',
  ),
  inputFields: [
    { key: 'title', kind: 'TEXT', required: true, maxLength: 32_768 },
    { key: 'body', kind: 'TEXTAREA', required: true, maxLength: 32_768 },
    { key: 'insightTitle', kind: 'TEXT', required: false, maxLength: 32_768 },
    { key: 'insightDescription', kind: 'TEXTAREA', required: false, maxLength: 32_768 },
  ],
});

export const pushMessageEvaluatorDatasetSubjectAdapter: PushDatasetSubjectAdapter = {
  schema: pushMessageEvaluatorSubjectSchema(),
  inputFields: [
    {
      key: 'title', kind: 'TEXT', required: true, maxLength: 32_768,
      label: 'Заголовок push-сообщения',
      hint: 'До 32 768 символов; допускаются граничные тестовые значения',
    },
    {
      key: 'body', kind: 'TEXTAREA', required: true, maxLength: 32_768,
      label: 'Текст push-сообщения',
    },
    {
      key: 'insightTitle', kind: 'TEXT', required: false, maxLength: 32_768,
      label: 'Название инсайта',
      hint: 'До 32 768 символов',
      placeholder: 'Например, Пользователь любит кофе',
    },
    {
      key: 'insightDescription', kind: 'TEXTAREA', required: false, maxLength: 32_768,
      label: 'Описание инсайта',
      placeholder: 'Факты, на которых должна основываться персонализация',
    },
  ],
};

const keyFor = (schema: Pick<PushDatasetSubjectSchema, 'subjectType' | 'adapterVersion'>): string => (
  `${schema.subjectType}@${schema.adapterVersion}`
);

const sameReference = (
  left: PushDatasetSchemaReference,
  right: PushDatasetSchemaReference,
): boolean => (
  left.schemaId === right.schemaId
  && left.version === right.version
  && left.fingerprint === right.fingerprint
);

const sameFields = (
  left: readonly PushDatasetSubjectInputField[],
  right: readonly PushDatasetSubjectInputField[],
): boolean => (
  left.length === right.length && left.every((field, index) => {
    const candidate = right[index];
    return candidate !== undefined
      && field.key === candidate.key
      && field.kind === candidate.kind
      && field.required === candidate.required
      && field.maxLength === candidate.maxLength;
  })
);

const schemaMatches = (
  expected: PushDatasetSubjectSchema,
  received: PushDatasetSubjectSchema,
): boolean => (
  expected.subjectType === received.subjectType
  && expected.adapterVersion === received.adapterVersion
  && sameReference(expected.inputSchema, received.inputSchema)
  && sameReference(expected.expectedOutputSchema, received.expectedOutputSchema)
  && sameReference(expected.oracleSchema, received.oracleSchema)
  && sameReference(expected.metricSet, received.metricSet)
  && sameFields(expected.inputFields, received.inputFields)
);

export type PushDatasetSubjectAdapterRegistry = {
  resolve: (schema: PushDatasetSubjectSchema) => PushDatasetSubjectAdapter | null;
};

/**
 * Creates a typed editor registry.  A schema must exactly match a registered
 * version; no generic JSON editor exists as a fallback.
 */
export const createPushDatasetSubjectAdapterRegistry = (
  adapters: readonly PushDatasetSubjectAdapter[],
): PushDatasetSubjectAdapterRegistry => {
  const registered = new Map<string, PushDatasetSubjectAdapter>();
  adapters.forEach((adapter) => {
    if (!sameFields(adapter.schema.inputFields, adapter.inputFields)) {
      throw new Error('PUSH_DATASET_SUBJECT_EDITOR_SCHEMA_MISMATCH');
    }
    const key = keyFor(adapter.schema);
    if (registered.has(key)) throw new Error('PUSH_DATASET_SUBJECT_ADAPTER_DUPLICATE');
    registered.set(key, adapter);
  });

  return {
    resolve: schema => {
      const adapter = registered.get(keyFor(schema));
      return adapter && schemaMatches(adapter.schema, schema) ? adapter : null;
    },
  };
};

export const pushDatasetSubjectAdapterRegistry = createPushDatasetSubjectAdapterRegistry([
  pushMessageEvaluatorDatasetSubjectAdapter,
]);
