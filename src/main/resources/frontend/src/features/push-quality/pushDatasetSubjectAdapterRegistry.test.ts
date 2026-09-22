import { describe, expect, it } from 'vitest';
import {
  createPushDatasetSubjectAdapterRegistry,
  pushMessageEvaluatorDatasetSubjectAdapter,
  type PushDatasetSubjectAdapter,
  type PushDatasetSubjectSchema,
} from './pushDatasetSubjectAdapterRegistry';

const fixtureSubjectSchema = (): PushDatasetSubjectSchema => ({
  subjectType: 'FIXTURE_AGENT_EVALUATOR',
  adapterVersion: 1,
  inputSchema: {
    schemaId: 'fixture-agent-input', version: 1, fingerprint: 'a'.repeat(64),
  },
  expectedOutputSchema: {
    schemaId: 'fixture-agent-expected-output', version: 1, fingerprint: 'b'.repeat(64),
  },
  oracleSchema: {
    schemaId: 'fixture-agent-oracle', version: 1, fingerprint: 'c'.repeat(64),
  },
  metricSet: {
    schemaId: 'fixture-agent-metrics', version: 1, fingerprint: 'd'.repeat(64),
  },
  inputFields: [
    { key: 'requestSummary', kind: 'TEXT', required: true, maxLength: 4_096 },
    { key: 'acceptanceRule', kind: 'TEXTAREA', required: true, maxLength: 8_192 },
  ],
});

const fixtureAdapter = (): PushDatasetSubjectAdapter => ({
  schema: fixtureSubjectSchema(),
  inputFields: [
    {
      key: 'requestSummary', kind: 'TEXT', required: true, maxLength: 4_096,
      label: 'Сводка запроса',
    },
    {
      key: 'acceptanceRule', kind: 'TEXTAREA', required: true, maxLength: 8_192,
      label: 'Правило приёмки',
    },
  ],
});

describe('push dataset subject adapter registry', () => {
  it('resolves a second typed subject through the shared registry without a catalog fork', () => {
    const secondAdapter = fixtureAdapter();
    const registry = createPushDatasetSubjectAdapterRegistry([
      pushMessageEvaluatorDatasetSubjectAdapter,
      secondAdapter,
    ]);

    expect(registry.resolve(pushMessageEvaluatorDatasetSubjectAdapter.schema))
      .toBe(pushMessageEvaluatorDatasetSubjectAdapter);
    expect(registry.resolve(fixtureSubjectSchema())).toBe(secondAdapter);
  });

  it('fails closed when an adapter version or schema fingerprint is unknown', () => {
    const registry = createPushDatasetSubjectAdapterRegistry([
      pushMessageEvaluatorDatasetSubjectAdapter,
      fixtureAdapter(),
    ]);
    const unknownVersion = {
      ...fixtureSubjectSchema(),
      adapterVersion: 2,
    };
    const mismatchedFingerprint = {
      ...fixtureSubjectSchema(),
      inputSchema: {
        ...fixtureSubjectSchema().inputSchema,
        fingerprint: 'e'.repeat(64),
      },
    };

    expect(registry.resolve(unknownVersion)).toBeNull();
    expect(registry.resolve(mismatchedFingerprint)).toBeNull();
  });

  it('rejects a locally registered editor that disagrees with its typed schema', () => {
    const adapter = fixtureAdapter();
    expect(() => createPushDatasetSubjectAdapterRegistry([{
      ...adapter,
      inputFields: [adapter.inputFields[0]!],
    }])).toThrow('PUSH_DATASET_SUBJECT_EDITOR_SCHEMA_MISMATCH');
  });
});
